package dev.deckpad.ui.editor

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.deckpad.DeckPadApp
import dev.deckpad.data.library.Answer
import dev.deckpad.data.library.Picked
import dev.deckpad.data.model.DeckConfig
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.Tile
import dev.deckpad.data.net.SaveResult
import dev.deckpad.domain.LayoutOps
import dev.deckpad.domain.PendingApps
import dev.deckpad.domain.VitalsPreset
import dev.deckpad.ui.Pictures
import dev.deckpad.ui.deck.EditRequest
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

data class EditorState(
    val draft: DeckConfig,
    /** The profile the deck opens with (config.activeProfile on the PC). */
    val homeProfile: String = "",
    /** The PC revision the edit started from; used to detect edits made elsewhere meanwhile. */
    val baseRevision: Int,
    val pageIndex: Int = 0,
    val selected: String? = null,
    /** The tile whose settings are open. */
    val editing: String? = null,
    /** The tile that goes to the next cell that is tapped. */
    val moving: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val dirty: Boolean = false,
    val saving: Boolean = false,
    val uploading: Boolean = false,
    val conflict: String? = null,
    val hasClipboard: Boolean = false,
    /** Chosen apps that don't all fit on the page; the user decides what happens. */
    val tooMany: AddApps? = null,
)

/** [tileId] = the tile that becomes the first of [apps]; null = all become new tiles. */
data class AddApps(val tileId: String?, val apps: List<Picked>, val room: Int)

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

    fun say(msg: String) {
        _messages.trySend(msg)
    }

    // ---- lifecycle --------------------------------------------------------------------------
    /**
     * Starts editing [profileId] (the profile the deck shows). Inside the editor the draft's
     * activeProfile means "the profile being edited"; the real default is kept in
     * [EditorState.homeProfile] and put back when saving.
     */
    fun begin(config: DeckConfig, profileId: String?, at: EditRequest) {
        undoStack.clear()
        redoStack.clear()
        lastKey = null
        val edited = config.profiles.firstOrNull { p -> at.pageId != null && p.pages.any { it.id == at.pageId } }
            ?: config.profiles.firstOrNull { it.id == profileId } ?: config.activeProfileOrFirst()
        val pages = edited?.pages?.size ?: 0
        if (edited == null || pages == 0) {
            say("The deck has no pages yet")
            return
        }
        state = EditorState(
            draft = config.copy(activeProfile = edited.id),
            homeProfile = config.activeProfileOrFirst()?.id ?: edited.id,
            baseRevision = config.revision,
            pageIndex = edited.pages.indexOfFirst { it.id == at.pageId }.coerceAtLeast(0),
            hasClipboard = clipboard != null,
            selected = at.tileId?.takeUnless { at.move },
            editing = at.tileId?.takeUnless { at.move },
            moving = at.tileId?.takeIf { at.move },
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
            draft = cfg, pageIndex = pageIndex, selected = selected, editing = s.editing?.takeIf { it == selected }, moving = null, dirty = true,
            canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty(),
        )
    }

    // ---- selection & pages ----------------------------------------------------------------------
    fun select(tileId: String?) {
        state = state?.copy(selected = tileId, editing = null, moving = null)
    }

    /** Opens the settings of a tile; null closes them, and the tile stays selected. */
    fun edit(tileId: String?) {
        state = state?.let { it.copy(selected = tileId ?: it.selected, editing = tileId, moving = null) }
    }

    /** The next cell that is tapped gets this tile; null = not any more. */
    fun pickUp(tileId: String?) {
        state = state?.copy(selected = null, editing = null, moving = tileId)
    }

    fun moveTo(row: Int, col: Int) {
        val id = state?.moving ?: return
        if (move(id, row, col)) select(id)
    }

    fun setPage(index: Int) {
        val s = state ?: return
        val count = s.draft.activeProfileOrFirst()?.pages?.size ?: return
        if (index in 0 until count) state = s.copy(pageIndex = index, selected = null, editing = null, moving = null)
    }

    fun addPage() {
        val s = state ?: return
        val current = currentPage() ?: return
        val id = LayoutOps.newId("p", LayoutOps.allPageIds(s.draft))
        val count = s.draft.activeProfileOrFirst()?.pages?.size ?: 0
        val page = Page(id = id, name = "Page ${count + 1}", rows = current.rows, cols = current.cols)
        val insertAt = s.pageIndex + 1
        if (edit(null) { cfg -> withPages(cfg) { it.toMutableList().apply { add(insertAt, page) } } }) {
            state = state?.copy(pageIndex = insertAt, selected = null, editing = null, moving = null)
        }
    }

    /** Adds the ready-made Vitals page after the current one, using the metrics the PC reports. */
    fun addVitalsPage(available: Set<String>) {
        val s = state ?: return
        val id = LayoutOps.newId("p", LayoutOps.allPageIds(s.draft))
        val page = VitalsPreset.page(id, available, LayoutOps.allTileIds(s.draft))
        val insertAt = s.pageIndex + 1
        if (edit(null) { cfg -> withPages(cfg) { it.toMutableList().apply { add(insertAt, page) } } }) {
            state = state?.copy(pageIndex = insertAt, selected = null, editing = null, moving = null)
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
            state = state?.copy(pageIndex = (index - 1).coerceAtLeast(0), selected = null, editing = null, moving = null)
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
        if (editPage(null, "That cell is taken") { LayoutOps.add(it, tile) }) edit(id)
    }

    /** A new tile in the first free cell. */
    fun addTile() {
        val (row, col) = currentPage()?.let { LayoutOps.findFree(it) } ?: return say("This page is full. Add a page or change the grid.")
        addTileAt(row, col)
    }

    /** Runs the tile's action on the PC as it is now, saved or not. */
    suspend fun test(tile: Tile): Answer<String> = tile.action?.let { c.connection.testAction(it, tile.id) } ?: Answer.Failed("This tile has no action yet")

    suspend fun uploadBackground(uri: Uri): Answer<String> = Pictures.upload(getApplication(), c.connection, uri, background = true)

    /** Makes the tile open what was picked: its name, icon and action. */
    private fun Tile.showing(p: Picked) = copy(label = p.label.take(40), icon = p.icon, action = p.action)

    /** One thing changes the tile [tileId]; several apps also get tiles of their own in the next free cells. */
    fun usePicked(tileId: String?, picked: List<Picked>) {
        val page = currentPage() ?: return
        val room = LayoutOps.freeCells(page) + if (tileId == null) 0 else 1
        if (picked.size > room) state = state?.copy(tooMany = AddApps(tileId, picked, room))
        else place(tileId, picked, newPage = false)
    }

    fun answerTooMany(newPage: Boolean) {
        val t = state?.tooMany ?: return
        state = state?.copy(tooMany = null)
        place(t.tileId, if (newPage) t.apps else t.apps.take(t.room), newPage)
    }

    fun cancelTooMany() {
        state = state?.copy(tooMany = null)
    }

    private fun place(tileId: String?, picked: List<Picked>, newPage: Boolean) {
        val s = state ?: return
        if (picked.isEmpty()) return
        val index = s.pageIndex
        val tileIds = LayoutOps.allTileIds(s.draft).toMutableSet()
        val pageIds = LayoutOps.allPageIds(s.draft).toMutableSet()
        val fresh = picked.drop(if (tileId == null) 0 else 1).map { p ->
            Tile(id = LayoutOps.newId("t", tileIds).also { tileIds += it }, row = 0, col = 0).showing(p)
        }
        var allOnNewPage = false
        val done = edit(null) { cfg ->
            withPages(cfg) { pages ->
                val page = pages.getOrNull(index) ?: return@withPages null
                val changed = page.copy(tiles = page.tiles.map { if (it.id == tileId) it.showing(picked.first()) else it })
                var (filled, rest) = LayoutOps.fill(changed, fresh)
                val result = pages.toMutableList().also { it[index] = filled }
                var at = index
                allOnNewPage = newPage && tileId == null && rest.size == fresh.size
                while (newPage && rest.isNotEmpty()) {
                    val id = LayoutOps.newId("p", pageIds).also { pageIds += it }
                    val next = LayoutOps.fill(Page(id = id, name = "Page ${result.size + 1}", rows = page.rows, cols = page.cols), rest)
                    result.add(++at, next.first)
                    rest = next.second
                }
                result
            }
        }
        if (done && picked.size > 1) {
            select(null)
            if (allOnNewPage) setPage(index + 1)
            say("${picked.size} tiles added")
        }
    }

    fun updateTile(id: String, key: String? = null, f: (Tile) -> Tile) {
        editPage(key?.let { "$it:$id" }) { page ->
            page.copy(tiles = page.tiles.map { if (it.id == id) f(it).copy(id = it.id) else it })
        }
    }

    fun move(id: String, row: Int, col: Int): Boolean =
        editPage(null, "No room there") { LayoutOps.moveOrSwap(it, id, row, col) }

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
                when (val a = Pictures.upload(getApplication(), c.connection, uri, background = false)) {
                    is Answer.Ok -> updateTile(tileId) { if (onIcon) it.copy(onIcon = a.value) else it.copy(icon = a.value) }
                    is Answer.Failed -> say(a.message)
                }
            } finally {
                state = state?.copy(uploading = false)
            }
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
            val draft = completed(s.draft)
            if (draft == null) {
                state = state?.copy(saving = false)
                return@launch
            }
            when (val r = c.connection.putConfig(draft.copy(activeProfile = home), s.baseRevision, force)) {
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

    /** Fills in the apps that were chosen while the PC was away. Null = not possible; the user was told why. */
    private suspend fun completed(draft: DeckConfig): DeckConfig? {
        val ids = PendingApps.find(draft)
        if (ids.isEmpty()) return draft
        return when (val a = c.library.resolveApps(ids)) {
            is Answer.Failed -> {
                say("The chosen apps could not be completed: ${a.message}")
                null
            }
            is Answer.Ok -> {
                val gone = (ids - a.value.keys).firstOrNull()
                if (gone == null) return PendingApps.resolve(draft, a.value)
                val name = c.library.apps.value.apps.firstOrNull { it.id == gone }?.name ?: "One of the chosen apps"
                say("$name is no longer on the PC. Choose another app for its tile.")
                null
            }
        }
    }

    fun dismissConflict() {
        state = state?.copy(conflict = null)
    }

    /** Drops this edit and starts over from the PC's current config. */
    fun reloadFromPc() {
        val pc = c.connection.config.value ?: return exit()
        begin(pc, state?.draft?.activeProfile, EditRequest(currentPage()?.id))
    }

    // ---- profiles ----------------------------------------------------------------------------------
    /** Shows another profile in the editor (not an edit: nothing to undo). */
    fun switchProfile(id: String) {
        val s = state ?: return
        if (s.draft.profiles.none { it.id == id } || id == s.draft.activeProfile) return
        state = s.copy(draft = s.draft.copy(activeProfile = id), pageIndex = 0, selected = null, editing = null, moving = null)
    }

    fun setPageFolder(folder: Boolean) {
        editPage(null) { it.copy(folder = folder) }
    }
}
