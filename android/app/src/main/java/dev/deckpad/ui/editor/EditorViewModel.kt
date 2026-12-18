package dev.deckpad.ui.editor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.deckpad.DeckPadApp
import dev.deckpad.data.model.DeckConfig
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.Profile
import dev.deckpad.data.model.Tile
import dev.deckpad.data.net.SaveResult
import dev.deckpad.domain.LayoutOps
import dev.deckpad.domain.VitalsPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

data class EditorState(
    val draft: DeckConfig,
    /** The profile the deck opens with (config.activeProfile on the PC). */
    val homeProfile: String = "",
    /** The PC revision the edit started from; used to detect edits made elsewhere meanwhile. */
    val baseRevision: Int,
    val pageIndex: Int = 0,
    val selected: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val dirty: Boolean = false,
    val saving: Boolean = false,
    val uploading: Boolean = false,
    val conflict: String? = null,
    val hasClipboard: Boolean = false,
)

/**
 * The layout editor. Works on a draft copy of the config; nothing reaches the PC until Save.
 * State is Compose snapshot state (not a Flow) so text fields bound to it never lag a frame.
 */
class EditorViewModel(app: Application) : AndroidViewModel(app) {
    val pluginActions get() = c.connection.pluginActions
    private val c = (app as DeckPadApp).container

    var state by mutableStateOf<EditorState?>(null)
        private set

    private val undoStack = ArrayDeque<DeckConfig>()
    private val redoStack = ArrayDeque<DeckConfig>()
    private var clipboard: Tile? = null
    private var lastKey: String? = null
    private var lastTime = 0L

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private fun say(msg: String) {
        _messages.trySend(msg)
    }

    // ---- lifecycle --------------------------------------------------------------------------
    /**
     * Starts editing [profileId] (the profile the deck shows). Inside the editor the draft's
     * activeProfile means "the profile being edited"; the real default is kept in
     * [EditorState.homeProfile] and put back when saving.
     */
    fun begin(config: DeckConfig, profileId: String?, pageIndex: Int) {
        undoStack.clear()
        redoStack.clear()
        lastKey = null
        val edited = config.profiles.firstOrNull { it.id == profileId } ?: config.activeProfileOrFirst()
        val pages = edited?.pages?.size ?: 0
        if (edited == null || pages == 0) {
            say("The deck has no pages yet")
            return
        }
        state = EditorState(
            draft = config.copy(activeProfile = edited.id),
            homeProfile = config.activeProfileOrFirst()?.id ?: edited.id,
            baseRevision = config.revision,
            pageIndex = pageIndex.coerceIn(0, pages - 1),
            hasClipboard = clipboard != null,
        )
    }

    fun exit() {
        state = null
    }

    // ---- core edit/undo machinery -------------------------------------------------------------
    /**
     * Applies [transform] to the draft. Rapid edits with the same [key] (typing, dragging a
     * slider) are merged into one undo step. Returns false (and shows [failMsg]) if refused.
     */
    private fun edit(key: String?, failMsg: String? = null, transform: (DeckConfig) -> DeckConfig?): Boolean {
        val s = state ?: return false
        val next = transform(s.draft)
        if (next == null) {
            failMsg?.let(::say)
            return false
        }
        if (next == s.draft) return true
        val now = SystemClock.uptimeMillis()
        val merge = key != null && key == lastKey && now - lastTime < 1500
        if (!merge) {
            undoStack.addLast(s.draft)
            if (undoStack.size > 100) undoStack.removeFirst()
        }
        redoStack.clear()
        lastKey = key
        lastTime = now
        state = s.copy(draft = next, dirty = true, canUndo = undoStack.isNotEmpty(), canRedo = false)
        return true
    }

    private fun profileIndex(cfg: DeckConfig): Int =
        cfg.profiles.indexOfFirst { it.id == cfg.activeProfile }.takeIf { it >= 0 } ?: 0

    private fun withPages(cfg: DeckConfig, f: (List<Page>) -> List<Page>?): DeckConfig? {
        val pi = profileIndex(cfg)
        val profile = cfg.profiles.getOrNull(pi) ?: return null
        val pages = f(profile.pages) ?: return null
        val profiles = cfg.profiles.toMutableList().also { it[pi] = profile.copy(pages = pages) }
        return cfg.copy(profiles = profiles)
    }

    private fun editPage(key: String?, failMsg: String? = null, f: (Page) -> Page?): Boolean {
        val index = state?.pageIndex ?: return false
        return edit(key, failMsg) { cfg ->
            withPages(cfg) { pages ->
                val page = pages.getOrNull(index) ?: return@withPages null
                val updated = f(page) ?: return@withPages null
                pages.toMutableList().also { it[index] = updated }
            }
        }
    }

    fun currentPage(): Page? {
        val s = state ?: return null
        return s.draft.activeProfileOrFirst()?.pages?.getOrNull(s.pageIndex)
    }

    fun undo() {
        val s = state ?: return
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(s.draft)
        lastKey = null
        state = restore(s, prev)
    }

    fun redo() {
        val s = state ?: return
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(s.draft)
        lastKey = null
        state = restore(s, next)
    }

    private fun restore(s: EditorState, cfg: DeckConfig): EditorState {
        val pages = cfg.activeProfileOrFirst()?.pages.orEmpty()
        val pageIndex = s.pageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        val selected = s.selected?.takeIf { id -> pages.getOrNull(pageIndex)?.tiles?.any { it.id == id } == true }
        return s.copy(
            draft = cfg, pageIndex = pageIndex, selected = selected, dirty = true,
            canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty(),
        )
    }

    // ---- selection & pages ----------------------------------------------------------------------
    fun select(tileId: String?) {
        state = state?.copy(selected = tileId)
    }

    fun setPage(index: Int) {
        val s = state ?: return
        val count = s.draft.activeProfileOrFirst()?.pages?.size ?: return
        if (index in 0 until count) state = s.copy(pageIndex = index, selected = null)
    }

    fun addPage() {
        val s = state ?: return
        val current = currentPage() ?: return
        val id = LayoutOps.newId("p", LayoutOps.allPageIds(s.draft))
        val count = s.draft.activeProfileOrFirst()?.pages?.size ?: 0
        val page = Page(id = id, name = "Page ${count + 1}", rows = current.rows, cols = current.cols)
        val insertAt = s.pageIndex + 1
        if (edit(null) { cfg -> withPages(cfg) { it.toMutableList().apply { add(insertAt, page) } } }) {
            state = state?.copy(pageIndex = insertAt, selected = null)
        }
    }

    /** Adds the ready-made Vitals page after the current one, using the metrics the PC reports. */
    fun addVitalsPage(available: Set<String>) {
        val s = state ?: return
        val id = LayoutOps.newId("p", LayoutOps.allPageIds(s.draft))
        val page = VitalsPreset.page(id, available, LayoutOps.allTileIds(s.draft))
        val insertAt = s.pageIndex + 1
        if (edit(null) { cfg -> withPages(cfg) { it.toMutableList().apply { add(insertAt, page) } } }) {
            state = state?.copy(pageIndex = insertAt, selected = null)
            if (available.isEmpty()) say("Not connected: some vitals tiles may need changing once the PC is back")
        }
    }

    fun deletePage() {
        val s = state ?: return
        val count = s.draft.activeProfileOrFirst()?.pages?.size ?: 0
        if (count <= 1) {
            say("A profile needs at least one page")
            return
        }
        val index = s.pageIndex
        if (edit(null) { cfg -> withPages(cfg) { it.toMutableList().apply { removeAt(index) } } }) {
            state = state?.copy(pageIndex = (index - 1).coerceAtLeast(0), selected = null)
        }
    }

    fun movePage(delta: Int) {
        val s = state ?: return
        val from = s.pageIndex
        val to = from + delta
        val count = s.draft.activeProfileOrFirst()?.pages?.size ?: 0
        if (to !in 0 until count) return
        if (edit(null) { cfg ->
                withPages(cfg) { pages -> pages.toMutableList().apply { add(to, removeAt(from)) } }
            }
        ) {
            state = state?.copy(pageIndex = to)
        }
    }

    fun renamePage(name: String) {
        editPage("page-name:${state?.pageIndex}") { it.copy(name = name.take(40)) }
    }

    fun setGrid(rows: Int, cols: Int) {
        editPage(null, "Some tiles would not fit. Move or shrink them first.") { LayoutOps.setGrid(it, rows, cols) }
    }

    /** Pinch: -1 = zoom in (fewer, bigger cells), +1 = zoom out (more cells). */
    fun pinch(delta: Int) {
        val page = currentPage() ?: return
        val rows = (page.rows + delta).coerceIn(1, LayoutOps.MAX_GRID)
        val cols = (page.cols + delta).coerceIn(1, LayoutOps.MAX_GRID)
        if (rows != page.rows || cols != page.cols) setGrid(rows, cols)
    }

    // ---- tiles ------------------------------------------------------------------------------------
    fun addTileAt(row: Int, col: Int) {
        val s = state ?: return
        val id = LayoutOps.newId("t", LayoutOps.allTileIds(s.draft))
        val tile = Tile(id = id, row = row, col = col, label = "New", icon = "mi:add")
        if (editPage(null, "That cell is taken") { LayoutOps.add(it, tile) }) select(id)
    }

    fun updateTile(id: String, key: String? = null, f: (Tile) -> Tile) {
        editPage(key?.let { "$it:$id" }) { page ->
            page.copy(tiles = page.tiles.map { if (it.id == id) f(it).copy(id = it.id) else it })
        }
    }

    fun move(id: String, row: Int, col: Int) {
        editPage(null, "No room there") { LayoutOps.moveOrSwap(it, id, row, col) }
    }

    fun resize(id: String, rowSpan: Int, colSpan: Int) {
        editPage(null, "Not enough free space. Move other tiles out of the way first.") {
            LayoutOps.resize(it, id, rowSpan, colSpan)
        }
    }

    fun delete(id: String) {
        if (editPage(null) { LayoutOps.remove(it, id) }) select(null)
    }

    fun duplicate(id: String) {
        val s = state ?: return
        val page = currentPage() ?: return
        val src = page.tiles.firstOrNull { it.id == id } ?: return
        placeCopy(src, LayoutOps.allTileIds(s.draft))
    }

    fun copy(id: String) {
        clipboard = currentPage()?.tiles?.firstOrNull { it.id == id }
        state = state?.copy(hasClipboard = clipboard != null)
        say("Tile copied. Use Paste on any page.")
    }

    fun paste() {
        val s = state ?: return
        val src = clipboard ?: return
        placeCopy(src, LayoutOps.allTileIds(s.draft))
    }

    private fun placeCopy(src: Tile, taken: Set<String>) {
        val page = currentPage() ?: return
        val spot = LayoutOps.findFree(page, src.rowSpan, src.colSpan)
        val (rs, cs, pos) = when {
            spot != null -> Triple(src.rowSpan, src.colSpan, spot)
            else -> Triple(1, 1, LayoutOps.findFree(page) ?: run { say("This page is full"); return })
        }
        val id = LayoutOps.newId("t", taken)
        val copy = src.copy(id = id, row = pos.first, col = pos.second, rowSpan = rs, colSpan = cs,
            pcHotkey = null) // a shortcut can belong to one tile only
        if (editPage(null) { LayoutOps.add(it, copy) }) select(id)
    }

    fun updateDeck(key: String?, f: (DeckSettings) -> DeckSettings) {
        edit(key?.let { "deck:$it" }) { it.copy(deck = f(it.deck)) }
    }

    // ---- images ------------------------------------------------------------------------------------
    /** Uploads a picture as the tile's icon, or as its "on" icon for toggles. */
    fun uploadImage(uri: Uri, tileId: String, onIcon: Boolean = false) {
        val s = state ?: return
        if (s.uploading) return
        state = s.copy(uploading = true)
        viewModelScope.launch {
            try {
                val png = withContext(Dispatchers.IO) { loadScaledPng(uri) }
                val icon = c.connection.uploadIcon(png)
                updateTile(tileId) { if (onIcon) it.copy(onIcon = icon) else it.copy(icon = icon) }
            } catch (e: Exception) {
                say("Image upload failed: ${e.message}")
            } finally {
                state = state?.copy(uploading = false)
            }
        }
    }

    private fun loadScaledPng(uri: Uri): ByteArray {
        val resolver = getApplication<Application>().contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("not an image")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 512) sample *= 2
        val bmp = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("could not read the image")
        val scale = 256f / maxOf(bmp.width, bmp.height)
        val out = if (scale < 1f) {
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1),
                (bmp.height * scale).toInt().coerceAtLeast(1), true)
        } else bmp
        return ByteArrayOutputStream().use { stream ->
            out.compress(Bitmap.CompressFormat.PNG, 100, stream)
            stream.toByteArray()
        }
    }

    // ---- saving -------------------------------------------------------------------------------------
    fun save(force: Boolean = false) {
        val s = state ?: return
        if (s.saving) return
        if (!s.dirty) {
            exit()
            return
        }
        state = s.copy(saving = true, conflict = null)
        viewModelScope.launch {
            val home = s.homeProfile.takeIf { h -> s.draft.profiles.any { it.id == h } }
                ?: s.draft.profiles.first().id
            when (val r = c.connection.putConfig(s.draft.copy(activeProfile = home), s.baseRevision, force)) {
                is SaveResult.Saved -> {
                    say("Saved to the PC")
                    exit()
                }
                is SaveResult.Conflict -> state = state?.copy(saving = false, conflict = r.message)
                is SaveResult.Invalid -> {
                    state = state?.copy(saving = false)
                    say("The PC refused the layout: ${r.message}")
                }
                SaveResult.Offline -> {
                    state = state?.copy(saving = false)
                    say("Not connected to the PC. Your changes are kept; try Save again.")
                }
            }
        }
    }

    fun dismissConflict() {
        state = state?.copy(conflict = null)
    }

    /** Drops this edit and starts over from the PC's current config. */
    fun reloadFromPc() {
        val pc = c.connection.config.value ?: return exit()
        val page = state?.pageIndex ?: 0
        begin(pc, state?.draft?.activeProfile, page)
    }

    // ---- profiles ----------------------------------------------------------------------------------
    /** Shows another profile in the editor (not an edit: nothing to undo). */
    fun switchProfile(id: String) {
        val s = state ?: return
        if (s.draft.profiles.none { it.id == id } || id == s.draft.activeProfile) return
        state = s.copy(draft = s.draft.copy(activeProfile = id), pageIndex = 0, selected = null)
    }

    fun addProfile(name: String) {
        val s = state ?: return
        val taken = s.draft.profiles.map { it.id }.toSet()
        val pid = LayoutOps.newId("prof", taken)
        val pageId = LayoutOps.newId("p", LayoutOps.allPageIds(s.draft))
        val grid = currentPage()
        val profile = Profile(
            id = pid, name = name.trim().take(40).ifEmpty { "Profile ${s.draft.profiles.size + 1}" },
            pages = listOf(Page(id = pageId, name = "Main", rows = grid?.rows ?: 3, cols = grid?.cols ?: 5)),
        )
        if (edit(null) { it.copy(profiles = it.profiles + profile, activeProfile = pid) }) {
            state = state?.copy(pageIndex = 0, selected = null)
        }
    }

    private fun editProfile(key: String?, f: (Profile) -> Profile) {
        edit(key) { cfg ->
            val pi = profileIndex(cfg)
            val p = cfg.profiles.getOrNull(pi) ?: return@edit null
            cfg.copy(profiles = cfg.profiles.toMutableList().also { it[pi] = f(p) })
        }
    }

    fun renameProfile(name: String) = editProfile("profile-name") { it.copy(name = name.take(40)) }

    /** Apps that bring this profile up when they are in front on the PC, e.g. "obs64.exe". */
    fun setProfileApps(apps: List<String>) = editProfile("profile-apps") { p ->
        p.copy(apps = apps.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct())
    }

    fun deleteProfile() {
        val s = state ?: return
        if (s.draft.profiles.size <= 1) {
            say("The deck needs at least one profile")
            return
        }
        val gone = s.draft.activeProfile
        if (edit(null) { cfg ->
                val rest = cfg.profiles.filterNot { it.id == gone }
                cfg.copy(profiles = rest, activeProfile = rest.first().id)
            }
        ) {
            state = state?.copy(
                pageIndex = 0, selected = null,
                homeProfile = if (s.homeProfile == gone) state!!.draft.activeProfile else s.homeProfile,
            )
        }
    }

    /** Makes the edited profile the one the deck opens with. */
    fun makeHome() {
        val s = state ?: return
        if (s.homeProfile != s.draft.activeProfile) {
            state = s.copy(homeProfile = s.draft.activeProfile, dirty = true)
        }
    }

    fun setPageFolder(folder: Boolean) {
        editPage(null) { it.copy(folder = folder) }
    }
}
