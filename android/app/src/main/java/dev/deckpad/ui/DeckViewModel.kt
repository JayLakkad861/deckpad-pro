package dev.deckpad.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import dev.deckpad.data.library.Answer
import dev.deckpad.data.library.Starters
import dev.deckpad.data.model.DeckConfig
import dev.deckpad.data.model.Page
import dev.deckpad.data.net.ConnState
import dev.deckpad.data.net.SaveResult
import dev.deckpad.domain.DeckEdit
import dev.deckpad.domain.DeckEdits
import dev.deckpad.domain.LayoutOps
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.deckpad.DeckPadApp
import dev.deckpad.data.model.DeckJson
import dev.deckpad.data.model.PairedPc
import dev.deckpad.data.model.PairingQr
import dev.deckpad.data.model.Tile
import dev.deckpad.data.net.PairResult
import dev.deckpad.data.net.prettyFingerprint
import dev.deckpad.domain.DeckNav
import dev.deckpad.domain.PhoneAction
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

sealed interface PairedLoad {
    data object Loading : PairedLoad
    data class Ready(val pc: PairedPc?) : PairedLoad
}

data class PairingUi(val busy: Boolean = false, val error: String? = null)

/** Something to tell the user; with [undo], a button that takes it back. */
data class DeckMessage(val text: String, val undo: (() -> Unit)? = null)

/** The connection in words. Short breaks count as reconnecting; only a longer one is called offline. */
enum class Link(val text: String) { USB("USB"), WIFI("Wi-Fi"), RECONNECTING("Reconnecting…"), OFFLINE("PC offline") }

data class UiPrefs(val haptics: Boolean = true, val keepScreenOn: Boolean = true, val immersive: Boolean = true)

class DeckViewModel(app: Application) : AndroidViewModel(app) {
    private val c = (app as DeckPadApp).container

    val paired: StateFlow<PairedLoad> = c.settings.pairedPc
        .map<PairedPc?, PairedLoad> { PairedLoad.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, PairedLoad.Loading)

    val connState = c.connection.state

    // Changes made outside the editor show at once and are sent shortly after. They are kept as steps, not as a finished
    // config, so they can be applied again when the deck was changed on the PC in the meantime.
    private val steps = MutableStateFlow<List<DeckEdit>>(emptyList())
    val config: StateFlow<DeckConfig?> = combine(c.connection.config, steps, ::withSteps)
        .stateIn(viewModelScope, SharingStarted.Eagerly, c.connection.config.value)

    val prefs: StateFlow<UiPrefs> = combine(config, c.settings.localPrefs) { cfg, local ->
        UiPrefs(
            haptics = local.haptics ?: cfg?.deck?.haptics ?: true,
            keepScreenOn = local.keepScreenOn ?: cfg?.deck?.keepScreenOn ?: true,
            immersive = local.immersive,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, UiPrefs())

    private val _pairingUi = MutableStateFlow(PairingUi())
    val pairingUi: StateFlow<PairingUi> = _pairingUi

    /** Tiles whose last press failed; drawn with a red outline for a moment. */
    private val _errorTiles = MutableStateFlow<Set<String>>(emptySet())
    val errorTiles: StateFlow<Set<String>> = _errorTiles

    private val _messages = Channel<DeckMessage>(Channel.BUFFERED)
    val messages: Flow<DeckMessage> = _messages.receiveAsFlow()

    fun say(text: String, undo: (() -> Unit)? = null) {
        _messages.trySend(DeckMessage(text, undo))
    }

    private val _link = MutableStateFlow(Link.RECONNECTING)
    val link: StateFlow<Link> = _link

    // M4 state. Declared before init: init starts collectors that use it straight away.
    val tileStates = c.connection.tileStates
    val autoProfile = c.connection.autoProfile

    /** The profile picked by hand (null = the config's default). */
    private var manualProfile: String? = null

    /** The profile on screen: follows the PC's foreground app, else the hand-picked one. */
    private val _shownProfileId = MutableStateFlow<String?>(null)
    val shownProfileId: StateFlow<String?> = _shownProfileId

    /** The folder page open on top of the deck, if any. */
    private val _openFolder = MutableStateFlow<String?>(null)
    val openFolder: StateFlow<String?> = _openFolder

    private val foreground = MutableStateFlow(false)
    private val pending = ConcurrentHashMap<Int, String>()

    init {
        // Connect only while paired AND the app is on screen (saves phone battery and PC CPU).
        viewModelScope.launch {
            combine(c.settings.pairedPc, foreground) { pc, fg -> if (fg) pc else null }
                .distinctUntilChanged()
                .collect { pc ->
                    if (pc != null) c.connection.start(pc, c.settings.deviceId()) else c.connection.stop()
                }
        }
        viewModelScope.launch {
            connState.map { (it as? ConnState.Connected)?.host }.distinctUntilChanged().collectLatest { host ->
                if (host == null) {
                    _link.value = Link.RECONNECTING
                    delay(8_000)
                    _link.value = Link.OFFLINE
                } else {
                    _link.value = if (host == "127.0.0.1") Link.USB else Link.WIFI
                }
            }
        }
        viewModelScope.launch {
            // Only a change of the PC's app moves the deck; picking by hand in between sticks
            // until the next change.
            c.connection.autoProfile.map { it.id }.distinctUntilChanged().collect { autoId ->
                showProfile(DeckNav.afterAutoChange(autoId, manualProfile, config.value))
            }
        }
        viewModelScope.launch {
            c.connection.showProfile.collect { id -> if (config.value?.profiles?.any { it.id == id } == true) pickProfile(id) }
        }
        viewModelScope.launch {
            combine(config, _shownProfileId) { cfg, id -> DeckNav.profile(cfg, id)?.id }.distinctUntilChanged().collect(c.connection::tellProfile)
        }
        viewModelScope.launch {
            // A folder that disappears from the config (edited on the PC) closes.
            config.collect { cfg ->
                val folder = _openFolder.value ?: return@collect
                if (DeckNav.profile(cfg, _shownProfileId.value)?.pages?.none { it.id == folder } != false) {
                    _openFolder.value = null
                }
            }
        }
        viewModelScope.launch {
            c.connection.acks.collect { ack ->
                val tileId = ack.id?.let { pending.remove(it) } ?: return@collect
                if (!ack.ok) {
                    flashError(tileId)
                    say(ack.error ?: "Action failed")
                } else {
                    ack.message?.let { say(it) }
                }
            }
        }
    }

    fun setForeground(fg: Boolean) {
        foreground.value = fg
        if (!fg) unlockedUntil = 0
    }

    // ---- changing the deck outside the editor --------------------------------------------------------
    private fun withSteps(cfg: DeckConfig?, list: List<DeckEdit>): DeckConfig? =
        if (cfg == null) null else list.fold(cfg) { c, step -> step(c) ?: c }

    private var saving: Job? = null

    /**
     * Shows [step] at once and sends it to the PC after a short pause, so dragging a slider makes one save.
     * False (with a message) when it isn't possible.
     */
    fun change(failed: String = "That isn't possible any more", step: DeckEdit): Boolean {
        val now = config()
        if (now == null || connState.value !is ConnState.Connected) {
            say("Connect to the PC to change the deck")
            return false
        }
        if (step(now) == null) {
            say(failed)
            return false
        }
        steps.update { it + step }
        if (saving?.isActive != true) saving = viewModelScope.launch { sendSteps() }
        return true
    }

    /** The deck as it is this moment (the flow follows a frame later). */
    private fun config(): DeckConfig? = withSteps(c.connection.config.value, steps.value)

    private suspend fun sendSteps() {
        var tries = 0
        while (steps.value.isNotEmpty()) {
            // Wait for a pause in the changes.
            do {
                val before = steps.value
                delay(500)
            } while (steps.value !== before)
            val sent = steps.value
            val base = c.connection.config.value ?: break
            val next = withSteps(base, sent) ?: break
            if (next == base) {
                steps.update { it.drop(sent.size) }
                continue
            }
            val problem = when (val r = c.connection.putConfig(next, base.revision, force = false)) {
                is SaveResult.Saved -> {
                    // The PC sends the new config to every phone, this one included.
                    withTimeoutOrNull(5_000) { c.connection.config.first { (it?.revision ?: 0) >= r.revision } }
                    steps.update { it.drop(sent.size) }
                    tries = 0
                    continue
                }
                is SaveResult.Conflict -> if (tries++ < 3) {
                    withTimeoutOrNull(2_000) { c.connection.config.first { it?.revision != base.revision } }
                    continue
                } else r.message
                is SaveResult.Invalid -> r.message
                SaveResult.Offline -> "the PC is not connected"
            }
            steps.value = emptyList()
            say("Your change was not saved: $problem")
        }
    }

    fun deleteTile(tile: Tile) {
        val page = config()?.profiles?.firstNotNullOfOrNull { p -> p.pages.firstOrNull { pg -> pg.tiles.any { it.id == tile.id } } } ?: return
        if (change(step = DeckEdits.delete(tile.id))) {
            say("${tile.label.ifEmpty { "Tile" }} deleted") { change("There is no free cell to put it back", DeckEdits.putBack(tile, page.id)) }
        }
    }

    fun duplicateTile(tile: Tile) {
        val cfg = config() ?: return
        change("This page is full", DeckEdits.duplicate(tile.id, LayoutOps.newId("t", LayoutOps.allTileIds(cfg))))
    }

    /** Adds a profile made from [pages] and shows it. With [replace] it becomes the whole deck. */
    fun addProfile(name: String, pages: List<Page>, replace: Boolean = false): Boolean {
        val cfg = config() ?: return false
        val profile = DeckEdits.newProfile(if (replace) cfg.copy(profiles = emptyList()) else cfg, name, pages)
        val done = change(step = if (replace) DeckEdits.replaceAll(profile) else { c ->
            DeckEdits.addProfile(profile)(c)
        })
        if (done) pickProfile(profile.id)
        return done
    }

    suspend fun starters(): Answer<Starters> = c.library.starters()

    val setupOpen: StateFlow<Boolean?> = c.settings.setupOpen.map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setSetupOpen(open: Boolean) {
        viewModelScope.launch { c.settings.setSetupOpen(open) }
    }

    /** Uploads a picture for the background; the message says what went wrong. */
    suspend fun uploadBackground(uri: Uri): Answer<String> = Pictures.upload(getApplication(), c.connection, uri, background = true)

    // ---- profiles, folders, toggles (M4) ----------------------------------------------------------
    private fun showProfile(id: String?) {
        if (id != _shownProfileId.value) {
            _shownProfileId.value = id
            _openFolder.value = null
        }
    }

    fun pickProfile(id: String) {
        manualProfile = id
        showProfile(id)
    }

    fun closeFolder() {
        _openFolder.value = null
    }

    /**
     * A tile gesture. Folder / back / profile actions happen here on the phone; everything
     * else goes to the PC.
     */
    fun trigger(tile: Tile, trigger: String) {
        when (val local = DeckNav.phoneAction(DeckNav.actionFor(tile, trigger))) {
            is PhoneAction.OpenFolder -> {
                val profile = DeckNav.profile(config.value, _shownProfileId.value)
                if (profile?.pages?.any { it.id == local.pageId } == true) _openFolder.value = local.pageId
                else {
                    flashError(tile.id)
                    say("That folder page no longer exists")
                }
            }
            PhoneAction.Back -> _openFolder.value = null
            is PhoneAction.SwitchProfile -> {
                if (config.value?.profiles?.any { it.id == local.profileId } == true) pickProfile(local.profileId)
                else {
                    flashError(tile.id)
                    say("That profile no longer exists")
                }
            }
            null -> press(tile, trigger)
        }
    }

    // ---- deck -------------------------------------------------------------------------------
    fun press(tile: Tile, trigger: String) {
        val id = c.connection.press(tile.id, trigger)
        if (id == null) {
            flashError(tile.id)
            say("Not connected to the PC")
            return
        }
        pending[id] = tile.id
        if (pending.size > 100) pending.keys.sorted().take(50).forEach { pending.remove(it) }
    }

    private fun flashError(tileId: String) {
        _errorTiles.update { it + tileId }
        viewModelScope.launch {
            delay(1200)
            _errorTiles.update { it - tileId }
        }
    }

    // ---- pairing ----------------------------------------------------------------------------
    fun onQrScanned(text: String) {
        val qr = runCatching { DeckJson.decodeFromString(PairingQr.serializer(), text) }.getOrNull()
        if (qr == null || qr.app != "deckpad") {
            _pairingUi.value = PairingUi(error = "That QR code is not a DeckPad pairing code.")
            return
        }
        if (qr.v != 1) {
            _pairingUi.value = PairingUi(error = "The PC app uses protocol v${qr.v}; this phone app needs v1. Update both.")
            return
        }
        pair(qr.hosts, qr.port, qr.code, qr.fp)
    }

    fun pairManually(host: String, port: String, code: String) {
        val p = port.trim().toIntOrNull()
        when {
            host.isBlank() -> _pairingUi.value = PairingUi(error = "Enter the PC address (127.0.0.1 for USB).")
            p == null || p !in 1..65535 -> _pairingUi.value = PairingUi(error = "Port must be a number like 8765.")
            code.trim().length != 6 -> _pairingUi.value = PairingUi(error = "The code has 6 digits.")
            else -> pair(listOf(host.trim()), p, code.trim(), null)
        }
    }

    private fun pair(hosts: List<String>, port: Int, code: String, fp: String?) {
        if (_pairingUi.value.busy) return
        _pairingUi.value = PairingUi(busy = true)
        viewModelScope.launch {
            val deviceName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
            when (val r = c.pairing.pair(hosts, port, code, fp, c.settings.deviceId(), deviceName)) {
                is PairResult.Success -> {
                    c.connection.clearConfig()
                    c.library.clear()
                    c.settings.setSetupOpen(true)
                    c.settings.savePairedPc(r.pc)
                    _pairingUi.value = PairingUi()
                    if (fp == null) {
                        say("Paired with ${r.pc.name}. Check that the fingerprint " +
                            "${prettyFingerprint(r.pc.fingerprint)} matches the PC's pairing page.")
                    } else {
                        say("Paired with ${r.pc.name}")
                    }
                }
                is PairResult.Failure -> _pairingUi.value = PairingUi(error = r.message)
            }
        }
    }

    fun unpair() {
        viewModelScope.launch {
            saving?.cancel()
            steps.value = emptyList()
            c.connection.stop()
            c.connection.clearConfig()
            c.library.clear()
            c.settings.savePairedPc(null)
        }
    }

    // ---- local settings -----------------------------------------------------------------------
    fun setHaptics(on: Boolean) {
        viewModelScope.launch { c.settings.setHaptics(on) }
    }

    fun setKeepScreenOn(on: Boolean) {
        viewModelScope.launch { c.settings.setKeepScreenOn(on) }
    }

    fun setImmersive(on: Boolean) {
        viewModelScope.launch { c.settings.setImmersive(on) }
    }

    // ---- editing PIN ------------------------------------------------------------------------------
    val hasEditPin: StateFlow<Boolean> = c.settings.hasEditPin
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setEditPin(pin: String?) {
        viewModelScope.launch {
            c.settings.setEditPin(pin)
            say(if (pin.isNullOrEmpty()) "Editing PIN removed" else "Editing PIN set")
        }
    }

    // Asked once, then free for a few minutes or until the app is left: changing a style takes many small edits.
    private var unlockedUntil = 0L

    val locked: Boolean get() = hasEditPin.value && SystemClock.elapsedRealtime() > unlockedUntil

    suspend fun checkEditPin(pin: String): Boolean = c.settings.checkEditPin(pin).also { ok ->
        if (ok) unlockedUntil = SystemClock.elapsedRealtime() + 5 * 60_000
    }

    /** Waits until changes made outside the editor have reached the PC. */
    suspend fun settled(): DeckConfig? {
        saving?.join()
        return config()
    }
}
