package dev.deckpad.data.library

import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.deckpad.data.model.DeckJson
import dev.deckpad.data.net.DeckConnection
import dev.deckpad.domain.PendingApps
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File

/**
 * Everything the pickers show, asked from the PC. The app list and its icons are also kept on the phone,
 * so the app picker opens at once and works while the PC is off.
 */
class LibraryRepository(
    private val scope: CoroutineScope,
    filesDir: File,
    cacheDir: File,
    private val conn: DeckConnection,
) {
    private val listFile = File(filesDir, "app_list.json")
    private val iconDir = File(cacheDir, "appicons").apply { mkdirs() }

    private val _apps = MutableStateFlow(AppList())
    val apps: StateFlow<AppList> = _apps

    init {
        scope.launch(Dispatchers.IO) {
            runCatching { DeckJson.decodeFromString(AppList.serializer(), listFile.readText()) }
                .onSuccess { saved -> _apps.update { if (it.version.isEmpty()) saved else it } }
        }
        scope.launch { conn.appsChanged.collect { loadApps() } }
    }

    private suspend fun <T> ask(
        type: String,
        reader: DeserializationStrategy<T>,
        timeoutMs: Long = 20_000,
        field: String? = null,
        fill: JsonObjectBuilder.() -> Unit = {},
    ): Answer<T> = when (val a = conn.ask(type, timeoutMs, fill)) {
        is Answer.Failed -> a
        is Answer.Ok -> runCatching {
            // The message's own "id" is not the id of what is inside.
            val element = if (field == null) JsonObject(a.value - setOf("t", "id", "ok")) else a.value.getValue(field)
            withContext(Dispatchers.Default) { DeckJson.decodeFromJsonElement(reader, element) }
        }.fold({ Answer.Ok(it) }, { Answer.Failed("The PC sent an answer this app can't read. Update both.") })
    }

    // ---- apps ---------------------------------------------------------------------------------------
    /** Brings the list up to date; [search] = have the PC look for new apps first. Null = fine, else why not. */
    suspend fun loadApps(search: Boolean = false): Answer.Failed? {
        val have = _apps.value.version
        val type = if (search) "apps.refresh" else "apps.get"
        return when (val a = conn.ask(type, 90_000) { if (have.isNotEmpty()) put("have", have) }) {
            is Answer.Failed -> a
            is Answer.Ok -> {
                if (search) noIcon.clear()
                val scanned = (a.value["scanned"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0
                val list = if ("apps" in a.value) {
                    runCatching { DeckJson.decodeFromJsonElement(AppList.serializer(), a.value) }.getOrNull()
                        ?: return Answer.Failed("The PC sent a list this app can't read. Update both.")
                } else {
                    _apps.value.copy(scanned = scanned)
                }
                _apps.value = list
                save(list)
                null
            }
        }
    }

    private suspend fun save(list: AppList) = withContext(Dispatchers.IO) {
        val tmp = File(listFile.path + ".tmp")
        runCatching {
            tmp.writeText(DeckJson.encodeToString(AppList.serializer(), list))
            if (!tmp.renameTo(listFile)) tmp.delete()
        }
    }

    /** Tiles for these apps. While the PC is away they are completed when the deck is saved (see [PendingApps]). */
    suspend fun pickApps(ids: List<String>): Answer<List<Picked>> {
        val a = askApps(ids)
        return when {
            a is Answer.Failed && a.offline -> {
                val known = _apps.value.apps.associateBy { it.id }
                Answer.Ok(ids.mapNotNull { known[it] }.map { PendingApps.tileFor(it.id, it.name) })
            }
            a is Answer.Ok && a.value.isEmpty() -> Answer.Failed("This app is no longer on the PC. Tap Refresh apps.")
            else -> a
        }
    }

    private suspend fun askApps(ids: List<String>): Answer<List<Picked>> {
        val a = ask("apps.pick", ListSerializer(Picked.serializer()), field = "items") {
            put("ids", JsonArray(ids.map(::JsonPrimitive)))
        }
        if (a is Answer.Ok) a.value.forEach { conn.ensureIcon(it.icon) }
        return a.map { list -> list.map { it.copy(action = PendingApps.named(it.action, it.label)) } }
    }

    /** The real tiles for apps that were chosen while the PC was away, by id. Apps that are gone are missing. */
    suspend fun resolveApps(ids: List<String>): Answer<Map<String, Picked>> {
        val found = HashMap<String, Picked>()
        for (part in ids.chunked(60)) {
            when (val a = askApps(part)) {
                is Answer.Ok -> a.value.associateByTo(found) { it.id }
                is Answer.Failed -> return a
            }
        }
        return Answer.Ok(found)
    }

    suspend fun setFavorite(id: String, on: Boolean): Answer.Failed? {
        fun apply(fav: Boolean) = _apps.update { l -> l.copy(apps = l.apps.map { if (it.id == id) it.copy(fav = fav) else it }) }
        apply(on)
        val a = conn.ask("apps.favorite", 10_000) { put("app", id); put("on", on) }
        return (a as? Answer.Failed)?.also { apply(!on) }
    }

    // ---- app icons ------------------------------------------------------------------------------------
    private val memory = LruCache<String, ImageBitmap>(200)
    private val noIcon: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val wanted = LinkedHashMap<String, CompletableDeferred<ImageBitmap?>>()

    fun cachedIcon(id: String): ImageBitmap? = memory.get(id)

    /** The app's icon, or null when it has none or the PC is away. Rows that show up together are asked together. */
    suspend fun icon(id: String): ImageBitmap? {
        memory.get(id)?.let { return it }
        if (!id.all { it in "0123456789abcdef" } || id in noIcon) return null
        withContext(Dispatchers.IO) { decode(File(iconDir, "$id.png").takeIf { it.isFile }?.readBytes()) }?.let {
            memory.put(id, it)
            return it
        }
        val mine = synchronized(wanted) {
            if (wanted.isEmpty()) scope.launch { delay(40); fetchWanted() }
            wanted.getOrPut(id) { CompletableDeferred() }
        }
        return mine.await()
    }

    private suspend fun fetchWanted() {
        val batch = synchronized(wanted) { LinkedHashMap(wanted).also { wanted.clear() } }
        for (part in batch.keys.chunked(30)) {
            val icons = (conn.ask("apps.icons", 30_000) { put("ids", JsonArray(part.map(::JsonPrimitive))) } as? Answer.Ok)
                ?.value?.get("icons") as? JsonObject
            for (id in part) {
                val bytes = bytesOf((icons?.get(id) as? JsonPrimitive)?.contentOrNull)
                val image = withContext(Dispatchers.IO) {
                    bytes?.let { runCatching { File(iconDir, "$id.png").writeBytes(it) } }
                    decode(bytes)
                }
                if (image != null) memory.put(id, image) else if (icons != null) noIcon += id
                batch[id]?.complete(image)
            }
        }
    }

    // ---- files -------------------------------------------------------------------------------------------
    suspend fun fileStart(programs: Boolean): Answer<FileStart> =
        ask("files.list", FileStart.serializer()) { put("path", ""); put("programs", programs) }

    suspend fun folder(path: String, programs: Boolean): Answer<Folder> =
        ask("files.list", Folder.serializer()) { put("path", path); put("programs", programs) }

    suspend fun pin(path: String, on: Boolean): Answer.Failed? =
        conn.ask("files.pin", 10_000) { put("path", path); put("on", on) } as? Answer.Failed

    suspend fun pickFile(path: String): Answer<Picked> = ask("files.pick", Picked.serializer()) { put("path", path) }
        .map { if ((it.action["type"] as? JsonPrimitive)?.contentOrNull == "launch") it.copy(action = PendingApps.named(it.action, it.label)) else it }
        .also { if (it is Answer.Ok) conn.ensureIcon(it.value.icon) }

    // ---- websites ------------------------------------------------------------------------------------------
    suspend fun site(url: String): Answer<SiteInfo> =
        ask("web.lookup", SiteInfo.serializer(), 40_000) { put("url", url) }
            .also { if (it is Answer.Ok) conn.ensureIcon(it.value.icon) }

    suspend fun bookmarks(): Answer<List<Bookmark>> =
        ask("web.bookmarks", ListSerializer(Bookmark.serializer()), field = "bookmarks")

    // ---- what is there right now -----------------------------------------------------------------------------
    suspend fun starters(): Answer<Starters> = ask("templates.list", Starters.serializer())
    suspend fun soundOutputs() = ask("audio.list", ListSerializer(SoundOutput.serializer()), field = "outputs")
    suspend fun openWindows() = ask("windows.list", ListSerializer(OpenWindow.serializer()), field = "windows")
    suspend fun mediaApps() = ask("media.list", ListSerializer(MediaApp.serializer()), field = "apps")

    /** Waits for a shortcut pressed on the PC's keyboard; empty = none was pressed in time. */
    suspend fun recordKeys(): Answer<List<String>> = conn.ask("keys.record", 15_000) {}.map { o ->
        (o["keys"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    }

    fun stopRecording() {
        scope.launch { conn.ask("keys.cancel", 5_000) {} }
    }

    /** Forgets everything; another PC has other apps. */
    fun clear() {
        _apps.value = AppList()
        memory.evictAll()
        noIcon.clear()
        scope.launch(Dispatchers.IO) {
            listFile.delete()
            iconDir.listFiles()?.forEach { it.delete() }
        }
    }

    companion object {
        fun bytesOf(base64: String?): ByteArray? =
            base64?.let { runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull() }

        fun decode(png: ByteArray?): ImageBitmap? =
            png?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }
}
