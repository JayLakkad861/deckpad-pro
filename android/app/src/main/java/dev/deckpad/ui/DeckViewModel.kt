package dev.deckpad.ui

import android.app.Application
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

data class UiPrefs(val haptics: Boolean = true, val keepScreenOn: Boolean = true, val immersive: Boolean = true)

class DeckViewModel(app: Application) : AndroidViewModel(app) {
    private val c = (app as DeckPadApp).container

    val paired: StateFlow<PairedLoad> = c.settings.pairedPc
        .map<PairedPc?, PairedLoad> { PairedLoad.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, PairedLoad.Loading)

    val connState = c.connection.state
    val config = c.connection.config

    val prefs: StateFlow<UiPrefs> = combine(c.connection.config, c.settings.localPrefs) { cfg, local ->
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

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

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
            // Only a change of the PC's app moves the deck; picking by hand in between sticks
            // until the next change.
            c.connection.autoProfile.map { it.id }.distinctUntilChanged().collect { autoId ->
                showProfile(DeckNav.afterAutoChange(autoId, manualProfile, config.value))
            }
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
                    _messages.send(ack.error ?: "Action failed")
                } else {
                    ack.message?.let { _messages.send(it) }
                }
            }
        }
    }

    fun setForeground(fg: Boolean) {
        foreground.value = fg
    }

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
                    _messages.trySend("That folder page no longer exists")
                }
            }
            PhoneAction.Back -> _openFolder.value = null
            is PhoneAction.SwitchProfile -> {
                if (config.value?.profiles?.any { it.id == local.profileId } == true) pickProfile(local.profileId)
                else {
                    flashError(tile.id)
                    _messages.trySend("That profile no longer exists")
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
            _messages.trySend("Not connected to the PC")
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
                    c.settings.savePairedPc(r.pc)
                    _pairingUi.value = PairingUi()
                    if (fp == null) {
                        _messages.send("Paired with ${r.pc.name}. Check that the fingerprint " +
                            "${prettyFingerprint(r.pc.fingerprint)} matches the PC's pairing page.")
                    } else {
                        _messages.send("Paired with ${r.pc.name}")
                    }
                }
                is PairResult.Failure -> _pairingUi.value = PairingUi(error = r.message)
            }
        }
    }

    fun unpair() {
        viewModelScope.launch {
            c.connection.stop()
            c.connection.clearConfig()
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
            _messages.send(if (pin.isNullOrEmpty()) "Editing PIN removed" else "Editing PIN set")
        }
    }

    suspend fun checkEditPin(pin: String): Boolean = c.settings.checkEditPin(pin)
}
