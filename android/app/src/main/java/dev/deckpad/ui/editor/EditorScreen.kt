package dev.deckpad.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.Tile
import dev.deckpad.ui.components.screenInsets
import dev.deckpad.ui.components.SelectChip
import dev.deckpad.ui.deck.DeckBackground
import dev.deckpad.ui.deck.LocalVitals
import dev.deckpad.ui.deck.inkOn
import dev.deckpad.ui.picker.AppPicker
import dev.deckpad.ui.picker.Notice
import dev.deckpad.ui.settings.LayoutPanel
import dev.deckpad.ui.settings.StyleEdits
import dev.deckpad.ui.settings.ThemePanel
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Motion
import dev.deckpad.ui.theme.Radius
import dev.deckpad.ui.theme.Space

/** The layout editor: bar above, deck in the middle, pages or the selected tile's buttons below. Nothing is sent until Save. */
@Composable
fun EditorScreen(vm: EditorViewModel, connected: Boolean) {
    val s = vm.state ?: return
    val profile = s.draft.activeProfileOrFirst() ?: return
    val pages = profile.pages
    val page = pages.getOrNull(s.pageIndex) ?: return
    val deck = s.draft.deck
    val c = Deck.colors
    var showStyle by rememberSaveable { mutableStateOf(false) }
    var showPage by rememberSaveable { mutableStateOf(false) }
    var addApps by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val tile = page.tiles.firstOrNull { it.id == s.selected }
    val edited = page.tiles.firstOrNull { it.id == s.editing }
    val moved = page.tiles.firstOrNull { it.id == s.moving }

    // Live data while editing: previews of vitals tiles, and the list of values the PC offers.
    val vitals = LocalVitals.current
    DisposableEffect(vitals) {
        vitals?.want("editor", true)
        onDispose { vitals?.want("editor", false) }
    }
    fun leave() {
        if (s.dirty) confirmDiscard = true else vm.exit()
    }
    BackHandler {
        when {
            moved != null -> vm.pickUp(null)
            showStyle -> showStyle = false
            tile != null -> vm.select(null)
            else -> leave()
        }
    }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(screenInsets)) {
            EditorBar(vm, s, profile.name.ifEmpty { profile.id }, connected, showStyle, ::leave, { showStyle = !showStyle }, { showPage = true })
            if (!connected) {
                Notice("Not connected to the PC. You can go on, and save once it is back.", Modifier.padding(horizontal = Space.sm).padding(bottom = Space.xs))
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    DeckBackground(deck.backdrop, Modifier.clip(Radius.medium))
                    key(s.pageIndex) {
                        EditorGrid(
                            page = page, deck = deck, ink = inkOn(deck), selected = s.selected ?: s.moving,
                            events = GridEvents(
                                tapTile = { id ->
                                    when {
                                        s.moving != null && s.moving != id -> page.tiles.first { it.id == id }.let { vm.moveTo(it.row, it.col) }
                                        s.moving != null -> vm.pickUp(null)
                                        s.selected == id -> vm.edit(id)
                                        else -> vm.select(id)
                                    }
                                },
                                tapEmpty = { r, col -> if (s.moving != null) vm.moveTo(r, col) else vm.addTileAt(r, col) },
                                drop = vm::move, resize = vm::resize, pinch = vm::pinch,
                            ),
                            modifier = Modifier.fillMaxSize().padding(deck.pagePadding.coerceAtLeast(8).dp),
                        )
                    }
                }
                if (showStyle) StyleSide(vm, deck, page) { showStyle = false }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = Space.sm, vertical = Space.xs),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                when {
                    moved != null -> {
                        Text("Tap the place for \"${moved.label.ifEmpty { "this tile" }}\"", Modifier.weight(1f).padding(start = Space.sm)
                            .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge, color = c.text)
                        TextButton(onClick = { vm.pickUp(null) }) { Text("Cancel") }
                    }
                    tile != null -> TileBar(vm, tile)
                    else -> {
                        PageTabs(vm, pages, s.pageIndex, { showPage = true }, vitals?.meta?.value?.keys.orEmpty())
                        AddButton(vm, s.hasClipboard) { addApps = true }
                    }
                }
            }
        }
        // The sheet keeps its tile while it slides out.
        var last by remember { mutableStateOf<Tile?>(null) }
        if (edited != null) last = edited
        AnimatedVisibility(
            edited != null, enter = slideInHorizontally(Motion.sheetIn()) { it }, exit = slideOutHorizontally(Motion.sheetOut()) { it },
        ) { last?.let { key(it.id) { TileSheet(vm, page, it, deck, s.uploading, connected) } } }
    }

    if (showPage) PageDialog(vm, page, s.pageIndex, pages.size, onDismiss = { showPage = false })
    if (addApps) {
        AppPicker(many = true, several = true, onManual = null, onPick = { addApps = false; vm.usePicked(null, it) }, onDismiss = { addApps = false })
    }
    s.tooMany?.let { TooMany(vm, it) }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false }, title = { Text("Leave without saving?") },
            text = { Text("Your changes have not been saved to the PC.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    vm.exit()
                }) { Text("Discard changes", color = c.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
        )
    }
    s.conflict?.let { msg ->
        AlertDialog(
            onDismissRequest = vm::dismissConflict, title = { Text("The deck changed on the PC") },
            text = { Text("$msg.\n\nIt was changed on the PC or from another phone while you were editing.") },
            confirmButton = { TextButton(onClick = { vm.save(force = true) }) { Text("Overwrite with mine") } },
            dismissButton = {
                Row {
                    TextButton(onClick = vm::reloadFromPc) { Text("Discard mine") }
                    TextButton(onClick = vm::dismissConflict) { Text("Cancel") }
                }
            },
        )
    }
}

@Composable
private fun EditorBar(
    vm: EditorViewModel, s: EditorState, profile: String, connected: Boolean, styleOpen: Boolean, onLeave: () -> Unit, onStyle: () -> Unit, onPage: () -> Unit,
) {
    val c = Deck.colors
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onLeave) { Icon(Icons.Filled.Close, "Leave the editor", tint = c.text) }
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.clip(Radius.medium).clickable(enabled = s.draft.profiles.size > 1, onClickLabel = "Edit another profile", role = Role.DropdownList) { open = true }
                    .heightIn(min = 48.dp).padding(horizontal = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(profile, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.draft.profiles.size > 1) Icon(Icons.Filled.ArrowDropDown, null, tint = c.text)
            }
            DropdownMenu(open, onDismissRequest = { open = false }) {
                s.draft.profiles.forEach { p ->
                    DropdownMenuItem(
                        text = { Text(p.name.ifEmpty { p.id }) },
                        trailingIcon = if (p.id == s.draft.activeProfile) ({ Icon(Icons.Filled.Check, "Edited now") }) else null,
                        onClick = {
                            open = false
                            vm.switchProfile(p.id)
                        },
                    )
                }
            }
        }
        IconButton(onClick = vm::undo, enabled = s.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
        IconButton(onClick = vm::redo, enabled = s.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
        BarButton(Icons.Filled.Palette, "Style", if (styleOpen) c.accent else c.text, onStyle)
        BarButton(Icons.Filled.Tune, "Page", c.text, onPage)
        Button(onClick = { vm.save() }, Modifier.padding(horizontal = Space.sm).height(48.dp), enabled = !s.saving && (connected || !s.dirty)) {
            if (s.saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(if (s.dirty) "Save" else "Done")
        }
    }
}

@Composable
private fun BarButton(icon: ImageVector, text: String, tint: Color, onClick: () -> Unit) {
    TextButton(onClick, Modifier.heightIn(min = 48.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
        Text(text, Modifier.padding(start = 6.dp), color = tint, maxLines = 1)
    }
}

/** What can be done with the selected tile. */
@Composable
private fun RowScope.TileBar(vm: EditorViewModel, tile: Tile) {
    val c = Deck.colors
    Text(tile.label.ifEmpty { "Tile" }, Modifier.weight(1f).padding(start = Space.sm), style = MaterialTheme.typography.bodyLarge, color = c.text, maxLines = 1,
        overflow = TextOverflow.Ellipsis)
    BarButton(Icons.Filled.Edit, "Edit", c.accent) { vm.edit(tile.id) }
    BarButton(Icons.Filled.LibraryAdd, "Duplicate", c.text) { vm.duplicate(tile.id) }
    BarButton(Icons.Filled.ContentCopy, "Copy", c.text) { vm.copy(tile.id) }
    BarButton(Icons.Filled.OpenWith, "Move", c.text) { vm.pickUp(tile.id) }
    BarButton(Icons.Filled.Delete, "Delete", c.error) { vm.delete(tile.id) }
}

@Composable
private fun RowScope.PageTabs(vm: EditorViewModel, pages: List<Page>, current: Int, onPage: () -> Unit, metrics: Set<String>) {
    Row(
        Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        pages.forEachIndexed { i, p ->
            SelectChip(p.name.ifEmpty { "Page ${i + 1}" }, i == current, icon = if (p.folder) Icons.Filled.Folder else null) {
                if (i == current) onPage() else vm.setPage(i)
            }
        }
        BarButton(Icons.Filled.Add, "Page", Deck.colors.text, vm::addPage)
        BarButton(Icons.Filled.Speed, "PC values page", Deck.colors.text) { vm.addVitalsPage(metrics) }
    }
}

@Composable
private fun AddButton(vm: EditorViewModel, canPaste: Boolean, onApps: () -> Unit) {
    val c = Deck.colors
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.size(width = 72.dp, height = 48.dp).clip(Radius.card).background(c.accent)
                .clickable(onClickLabel = "Add a tile", role = Role.Button) { open = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Add, "Add", tint = c.onAccent) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            @Composable
            fun item(icon: ImageVector, text: String, enabled: Boolean = true, run: () -> Unit) = DropdownMenuItem(
                text = { Text(text) }, leadingIcon = { Icon(icon, null) }, enabled = enabled, onClick = {
                    open = false
                    run()
                },
            )
            item(Icons.Filled.Apps, "Apps from the PC…", run = onApps)
            item(Icons.Filled.Add, "New tile", run = vm::addTile)
            item(Icons.Filled.ContentPaste, "Paste", canPaste, vm::paste)
        }
    }
}

/** The look of the whole deck, next to the deck itself, so every change is seen at once. */
@Composable
private fun StyleSide(vm: EditorViewModel, deck: DeckSettings, page: Page, onClose: () -> Unit) {
    val c = Deck.colors
    var layout by rememberSaveable { mutableStateOf(false) }
    val edits = remember(vm) { StyleEdits(vm::updateDeck, vm::setGrid, vm::uploadBackground, vm::say) }
    Column(Modifier.padding(start = Space.sm).width(336.dp).fillMaxHeight().clip(Radius.card).background(c.surface1).semantics { paneTitle = "Style" }) {
        Row(Modifier.fillMaxWidth().padding(start = Space.md, top = Space.xs, end = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { ChoiceChips(listOf(false to "Theme", true to "Layout"), layout) { layout = it } }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close style", tint = c.text) }
        }
        key(layout) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Space.lg).padding(bottom = Space.lg)) {
                if (layout) LayoutPanel(deck, page, edits) else ThemePanel(deck, edits)
            }
        }
    }
}

@Composable
private fun TooMany(vm: EditorViewModel, t: AddApps) {
    AlertDialog(
        onDismissRequest = vm::cancelTooMany, title = { Text("Not enough free cells") },
        text = {
            Text(if (t.room == 0) "This page is full. ${if (t.apps.size == 1) "The new tile" else "The ${t.apps.size} new tiles"} can go on a new page."
            else "${t.room} of the ${t.apps.size} tiles fit on this page. The rest can go on a new page.")
        },
        confirmButton = { Button(onClick = { vm.answerTooMany(newPage = true) }) { Text("Add a page") } },
        dismissButton = {
            Row {
                if (t.room > 0) TextButton(onClick = { vm.answerTooMany(newPage = false) }) { Text("Only add ${t.room}") }
                TextButton(onClick = vm::cancelTooMany) { Text("Cancel") }
            }
        },
    )
}
