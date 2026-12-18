package dev.deckpad.data.net

import android.util.Base64
import android.util.Log
import dev.deckpad.data.model.Ack
import dev.deckpad.data.model.DeckConfig
import dev.deckpad.data.model.DeckJson
import dev.deckpad.data.model.PairedPc
import dev.deckpad.data.model.PluginAction
import dev.deckpad.data.store.ConfigCache
import dev.deckpad.data.store.IconCache
import dev.deckpad.data.vitals.VitalsStore
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

sealed interface ConnState {
    data object Idle : ConnState
    data class Connecting(val host: String) : ConnState
    data class Connected(val host: String, val server: String) : ConnState
    data class Waiting(val reason: String, val retryInMs: Long) : ConnState
    /** The PC refused this phone (unpaired, or incompatible version). Needs the user. */
    data class Rejected(val reason: String) : ConnState
}

private sealed interface Outcome {
    data class Closed(val wasOpen: Boolean, val reason: String) : Outcome
    data class Rejected(val reason: String) : Outcome
}

private const val PROTOCOL_VERSION = 1
private const val TAG = "DeckConnection"

/**
 * One persistent WebSocket to the PC. Tries each known host in order (127.0.0.1 = USB tunnel
 * first), and reconnects with a short back-off (0.5 s doubling to 5 s) for as long as it runs.
 */
sealed interface SaveResult {
    data class Saved(val revision: Int) : SaveResult
    /** The PC's config changed while editing (someone edited config.json, or another phone). */
    data class Conflict(val message: String) : SaveResult
    data class Invalid(val message: String) : SaveResult
    data object Offline : SaveResult
}

data class AutoProfile(val id: String?, val app: String?)

class DeckConnection(
    private val scope: CoroutineScope,
    private val cache: ConfigCache,
    private val icons: IconCache,
    val vitals: VitalsStore = VitalsStore(),
) {
    private val _state = MutableStateFlow<ConnState>(ConnState.Idle)
    val state: StateFlow<ConnState> = _state

    private val _config = MutableStateFlow(cache.load())
    val config: StateFlow<DeckConfig?> = _config

    private val _acks = MutableSharedFlow<Ack>(extraBufferCapacity = 32)
    val acks: SharedFlow<Ack> = _acks

    /** On/off of toggle tiles, from the PC. */
    private val _tileStates = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val tileStates: StateFlow<Map<String, Boolean>> = _tileStates

    /** The profile that fits the app in front on the PC (id null = none fits). */
    private val _autoProfile = MutableStateFlow(AutoProfile(null, null))
    val autoProfile: StateFlow<AutoProfile> = _autoProfile

    /** Actions added by plugins on the PC, for the editor. */
    private val _pluginActions = MutableStateFlow<List<PluginAction>>(emptyList())
    val pluginActions: StateFlow<List<PluginAction>> = _pluginActions

    @Volatile private var socket: WebSocket? = null
    private var job: Job? = null
    private val nextId = AtomicInteger(1)
    @Volatile private var vitalsOn = false

    init {
        // Subscribe to vitals while some screen shows live tiles. Unsubscribing waits a moment so
        // swiping past a vitals page doesn't stop and restart sampling on the PC.
        scope.launch {
            vitals.wanted.collectLatest { want ->
                if (!want) delay(3_000)
                vitalsOn = want
                sendVitalsSub()
            }
        }
    }

    private fun sendVitalsSub() {
        val ws = socket ?: return
        ws.send(buildJsonObject { put("t", "vitals.sub"); put("on", vitalsOn) }.toString())
    }

    fun start(pc: PairedPc, deviceId: String) {
        job?.cancel()
        job = scope.launch { runLoop(pc, deviceId) }
    }

    fun stop() {
        job?.cancel()
        job = null
        socket?.close(1000, "bye")
        socket = null
        _state.value = ConnState.Idle
    }

    fun clearConfig() {
        cache.clear()
        _config.value = null
    }

    /** Sends a press. Returns the request id, or null when not connected. */
    fun press(tileId: String, trigger: String): Int? {
        val ws = socket ?: return null
        val id = nextId.getAndIncrement()
        val msg = buildJsonObject {
            put("t", "press")
            put("id", id)
            put("tile", tileId)
            put("trigger", trigger)
        }
        return if (ws.send(msg.toString())) id else null
    }

    // ---- request / response (editor saves, icon uploads) --------------------------------------
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<JsonObject>>()

    private suspend fun request(type: String, timeoutMs: Long = 15_000, fill: JsonObjectBuilder.() -> Unit): JsonObject? {
        val ws = socket ?: return null
        val id = nextId.getAndIncrement()
        val reply = CompletableDeferred<JsonObject>()
        waiting[id] = reply
        val msg = buildJsonObject {
            put("t", type)
            put("id", id)
            fill()
        }
        return try {
            if (!ws.send(msg.toString())) null else withTimeoutOrNull(timeoutMs) { reply.await() }
        } finally {
            waiting.remove(id)
        }
    }

    /** Sends an edited config to the PC. [base] is the revision the edit started from. */
    suspend fun putConfig(config: DeckConfig, base: Int, force: Boolean): SaveResult {
        val element = DeckJson.encodeToJsonElement(DeckConfig.serializer(), config)
        val reply = request("config.put") {
            put("base", base)
            put("force", force)
            put("config", element)
        } ?: return SaveResult.Offline
        val error = reply["error"]?.jsonPrimitive?.contentOrNull ?: "Save failed"
        return when {
            reply["ok"]?.jsonPrimitive?.booleanOrNull == true ->
                SaveResult.Saved(reply["revision"]?.jsonPrimitive?.intOrNull ?: 0)
            reply["code"]?.jsonPrimitive?.contentOrNull == "conflict" -> SaveResult.Conflict(error)
            else -> SaveResult.Invalid(error)
        }
    }

    /** Uploads an image; returns the "img:..." icon reference, or throws with a readable message. */
    suspend fun uploadIcon(bytes: ByteArray): String {
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val reply = request("icon.put", timeoutMs = 30_000) { put("data", b64) }
            ?: throw IllegalStateException("Not connected to the PC")
        if (reply["ok"]?.jsonPrimitive?.booleanOrNull != true) {
            throw IllegalStateException(reply["error"]?.jsonPrimitive?.contentOrNull ?: "Upload failed")
        }
        val icon = reply["icon"]?.jsonPrimitive?.contentOrNull ?: throw IllegalStateException("No icon name")
        // The PC re-encodes the image; fetch its version so the phone shows exactly what is stored.
        IconCache.imageName(icon)?.let { fetchIcon(it) }
        return icon
    }

    private suspend fun fetchIcon(name: String) {
        val reply = request("icon.get") { put("name", name) } ?: return
        if (reply["ok"]?.jsonPrimitive?.booleanOrNull != true) return
        val data = reply["data"]?.jsonPrimitive?.contentOrNull ?: return
        runCatching { Base64.decode(data, Base64.DEFAULT) }.onSuccess { icons.save(name, it) }
    }

    private fun fetchMissingIcons(cfg: DeckConfig) {
        val missing = cfg.profiles.asSequence()
            .flatMap { it.pages.asSequence() }
            .flatMap { it.tiles.asSequence() }
            .flatMap { sequenceOf(it.icon, it.onIcon) }
            .mapNotNull { IconCache.imageName(it) }
            .filterNot(icons::has)
            .toSet()
        if (missing.isEmpty()) return
        scope.launch { missing.forEach { fetchIcon(it) } }
    }

    private suspend fun runLoop(pc: PairedPc, deviceId: String) {
        val client = PinnedTls.client(pc.fingerprint).newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)   // long-lived socket; liveness via pings
            .pingInterval(15, TimeUnit.SECONDS)
            .build()
        var backoff = 500L
        try {
            while (currentCoroutineContext().isActive) {
                var lastReason = "PC not reachable"
                for (host in pc.hosts) {
                    _state.value = ConnState.Connecting(host)
                    when (val outcome = connectOnce(client, pc, host, deviceId)) {
                        is Outcome.Rejected -> {
                            _state.value = ConnState.Rejected(outcome.reason)
                            return
                        }
                        is Outcome.Closed -> {
                            lastReason = outcome.reason
                            if (outcome.wasOpen) {
                                backoff = 500L
                                break
                            }
                        }
                    }
                }
                _state.value = ConnState.Waiting(lastReason, backoff)
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(5_000L)
            }
        } finally {
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    private suspend fun connectOnce(
        client: OkHttpClient,
        pc: PairedPc,
        host: String,
        deviceId: String,
    ): Outcome = suspendCancellableCoroutine { cont ->
        val opened = AtomicBoolean(false)
        val done = AtomicBoolean(false)
        val rejected = AtomicBoolean(false)

        fun finish(ws: WebSocket, outcome: Outcome) {
            if (socket === ws) socket = null
            vitals.clearLive()
            if (done.compareAndSet(false, true)) cont.resume(outcome)
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                opened.set(true)
                val hello = buildJsonObject {
                    put("t", "hello")
                    put("v", PROTOCOL_VERSION)
                    put("device", deviceId)
                    put("token", pc.token)
                    put("have", _config.value?.revision ?: 0)
                }
                webSocket.send(hello.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val obj = runCatching { DeckJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                when (obj["t"]?.jsonPrimitive?.content) {
                    "welcome" -> {
                        socket = webSocket
                        val server = obj["server"]?.jsonPrimitive?.content ?: pc.name
                        _state.value = ConnState.Connected(host, server)
                        if (vitalsOn) sendVitalsSub()
                        webSocket.send(buildJsonObject { put("t", "actions.get") }.toString())
                        // Config unchanged since last time: still fetch images the cache lacks.
                        if (obj["configSame"]?.jsonPrimitive?.booleanOrNull == true) {
                            _config.value?.let(::fetchMissingIcons)
                        }
                    }
                    "config" -> onConfig(obj)
                    "state" -> (obj["tiles"] as? JsonObject)?.let { tiles ->
                        _tileStates.value = tiles.mapNotNull { (k, v) ->
                            (v as? JsonPrimitive)?.booleanOrNull?.let { k to it }
                        }.toMap()
                    }
                    "profile" -> _autoProfile.value = AutoProfile(
                        id = (obj["id"] as? JsonPrimitive)?.contentOrNull,
                        app = (obj["app"] as? JsonPrimitive)?.contentOrNull,
                    )
                    "actions" -> (obj["plugins"] as? JsonArray)?.let { list ->
                        // One at a time: an action this app version can't read is left out, not all of them.
                        _pluginActions.value = list.mapNotNull {
                            runCatching { DeckJson.decodeFromJsonElement(PluginAction.serializer(), it) }.getOrNull()
                        }
                    }
                    "vitals" -> (obj["m"] as? JsonObject)?.let(vitals::onSample)
                    "vitals.meta" -> (obj["metrics"] as? JsonArray)?.let(vitals::onMeta)
                    "ack" -> runCatching { DeckJson.decodeFromJsonElement(Ack.serializer(), obj) }
                        .onSuccess { _acks.tryEmit(it) }
                    "config.result", "icon.saved", "icon" -> {
                        val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return
                        waiting[id]?.complete(obj)
                    }
                    "error" -> {
                        val code = obj["code"]?.jsonPrimitive?.content
                        if (code == "unauthorized" || code == "protocol_version") rejected.set(true)
                        Log.w(TAG, "PC error: $text")
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                val outcome = when (code) {
                    4001, 4003 -> Outcome.Rejected("This phone is no longer paired with the PC. Pair it again.")
                    4002 -> Outcome.Rejected("The phone app and the PC app use different protocol versions. Update both.")
                    else -> if (rejected.get()) Outcome.Rejected("The PC refused this phone. Pair it again.")
                    else Outcome.Closed(opened.get(), "Connection closed ($code)")
                }
                finish(webSocket, outcome)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                finish(webSocket, Outcome.Closed(opened.get(), t.message ?: "connection failed"))
            }
        }

        val request = Request.Builder().url("wss://$host:${pc.port}/ws").build()
        val ws = client.newWebSocket(request, listener)
        cont.invokeOnCancellation { ws.cancel() }
    }

    private fun onConfig(obj: JsonObject) {
        val element = obj["config"] ?: return
        try {
            val revision = obj["revision"]?.jsonPrimitive?.intOrNull ?: 0
            val cfg = DeckJson.decodeFromJsonElement(DeckConfig.serializer(), element).copy(revision = revision)
            _config.value = cfg
            cache.save(cfg)
            fetchMissingIcons(cfg)
        } catch (e: Exception) {
            Log.e(TAG, "Could not read config from PC", e)
        }
    }
}
