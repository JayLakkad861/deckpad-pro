package dev.deckpad.ui.editor

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import dev.deckpad.ui.deck.LocalVitals
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.Tile
import dev.deckpad.ui.deck.GridGeometry
import dev.deckpad.ui.deck.TileFace
import dev.deckpad.ui.theme.LocalDeckColors
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Layout editor. Tap a tile to edit it, tap + to add one, long-press and drag to move (drop
 * on another tile to swap), pinch to change the grid. Nothing is sent until Save.
 */
@Composable
fun EditorScreen(vm: EditorViewModel, connected: Boolean) {
    val s = vm.state ?: return
    val profile = s.draft.activeProfileOrFirst() ?: return
    val pages = profile.pages
    val page = pages.getOrNull(s.pageIndex) ?: return
    val deck = s.draft.deck
    val colors = LocalDeckColors.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showStyle by remember { mutableStateOf(false) }
    var showPage by remember { mutableStateOf(false) }
    var showProfiles by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    // Live data while editing: previews of vitals tiles, and the list of metrics the PC offers.
    val vitals = LocalVitals.current
    DisposableEffect(vitals) {
        vitals?.want("editor", true)
        onDispose { vitals?.want("editor", false) }
    }
    BackHandler { if (s.dirty) confirmDiscard = true else vm.exit() }

    Box(Modifier.fillMaxSize().background(colors.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            // ---- toolbar ----
            Row(
                Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { if (s.dirty) confirmDiscard = true else vm.exit() }) {
                    Icon(Icons.Filled.Close, "Cancel editing", tint = colors.text)
                }
                // The edited profile; tap to switch, add, rename or set the apps that bring it up.
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { showProfiles = true }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(profile.name.ifEmpty { profile.id }, color = colors.text, fontSize = 16.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Icon(Icons.Filled.ArrowDropDown, "Profiles", tint = colors.text)
                }
                IconButton(onClick = vm::undo, enabled = s.canUndo) {
                    Icon(Icons.AutoMirrored.Filled.Undo, "Undo", tint = colors.text.copy(alpha = if (s.canUndo) 1f else 0.3f))
                }
                IconButton(onClick = vm::redo, enabled = s.canRedo) {
                    Icon(Icons.AutoMirrored.Filled.Redo, "Redo", tint = colors.text.copy(alpha = if (s.canRedo) 1f else 0.3f))
                }
                IconButton(onClick = vm::paste, enabled = s.hasClipboard) {
                    Icon(Icons.Filled.ContentPaste, "Paste tile", tint = colors.text.copy(alpha = if (s.hasClipboard) 1f else 0.3f))
                }
                IconButton(onClick = { showPage = true }) { Icon(Icons.Filled.Tune, "Page settings", tint = colors.text) }
                IconButton(onClick = { showStyle = true }) { Icon(Icons.Filled.Palette, "Deck style", tint = colors.text) }
                Button(onClick = { vm.save() }, enabled = !s.saving && connected) {
                    if (s.saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(if (s.dirty) "Save" else "Done")
                }
            }
            if (!connected) {
                Text("Not connected to the PC: you can keep editing, and Save once it reconnects.",
                    color = Color(0xFFFFB74D), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp))
            }

            // ---- grid ----
            key(s.pageIndex) {
                EditorGrid(
                    page = page,
                    deck = deck,
                    selected = s.selected,
                    onTapTile = { vm.select(it) },
                    onTapEmpty = vm::addTileAt,
                    onDrop = vm::move,
                    onPinch = vm::pinch,
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(deck.pagePadding.dp),
                )
            }

            // ---- page tabs ----
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                pages.forEachIndexed { i, p ->
                    FilterChip(
                        selected = i == s.pageIndex,
                        onClick = { if (i == s.pageIndex) showPage = true else vm.setPage(i) },
                        label = {
                            Text((if (p.folder) "📁 " else "") + "${p.name.ifEmpty { "Page ${i + 1}" }}  ${p.cols}×${p.rows}")
                        },
                    )
                }
                TextButton(onClick = vm::addPage) { Text("+ Page") }
                TextButton(onClick = { vm.addVitalsPage(vitals?.meta?.value?.keys.orEmpty()) }) { Text("+ Vitals page") }
            }
            Text(
                "Tap a tile to edit · tap + to add · long-press and drag to move or swap · pinch to resize the grid",
                color = colors.text.copy(alpha = 0.55f), fontSize = 11.sp,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(12.dp))
    }

    val selectedTile = s.selected?.let { id -> page.tiles.firstOrNull { it.id == id } }
    if (selectedTile != null) TileInspector(vm, page, selectedTile, deck, s.uploading)
    if (showStyle) StyleSheet(vm, deck, onDismiss = { showStyle = false }) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
    if (showPage) PageDialog(vm, page, s.pageIndex, pages.size, onDismiss = { showPage = false })
    if (showProfiles) ProfileDialog(vm, s, onDismiss = { showProfiles = false })

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard changes?") },
            text = { Text("Your edits have not been saved to the PC.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    vm.exit()
                }) { Text("Discard", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
        )
    }

    s.conflict?.let { msg ->
        AlertDialog(
            onDismissRequest = vm::dismissConflict,
            title = { Text("The deck changed on the PC") },
            text = { Text("$msg.\n\nSomeone edited config.json or saved from another phone while you were editing.") },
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
private fun EditorGrid(
    page: Page,
    deck: DeckSettings,
    selected: String?,
    onTapTile: (String) -> Unit,
    onTapEmpty: (Int, Int) -> Unit,
    onDrop: (String, Int, Int) -> Unit,
    onPinch: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalDeckColors.current
    val density = LocalDensity.current
    val currentPinch by rememberUpdatedState(onPinch)

    BoxWithConstraints(
        modifier.pointerInput(Unit) {
            // Two-finger pinch: zoom in = fewer, bigger cells; zoom out = more cells.
            // Single-finger input is left alone for the tiles' tap and drag handling.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var zoom = 1f
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.count { it.pressed } >= 2) {
                        zoom *= event.calculateZoom()
                        if (zoom > 1.35f) {
                            currentPinch(-1)
                            zoom = 1f
                        } else if (zoom < 0.74f) {
                            currentPinch(1)
                            zoom = 1f
                        }
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        },
    ) {
        val g = with(density) {
            GridGeometry.of(maxWidth.toPx(), maxHeight.toPx(), page.rows, page.cols, deck.tileSpacing.dp.toPx(), deck.tileAspect)
        }
        val shape = RoundedCornerShape(deck.tileRadius.dp)
        fun Float.dp() = with(density) { this@dp.toDp() }

        // Empty cells with a "+".
        for (r in 0 until page.rows) for (c in 0 until page.cols) {
            val covered = page.tiles.any { r in it.row until it.row + it.rowSpan && c in it.col until it.col + it.colSpan }
            if (covered) continue
            Box(
                Modifier
                    .offset { IntOffset(g.x(c).roundToInt(), g.y(r).roundToInt()) }
                    .size(g.cellW.dp(), g.cellH.dp())
                    .clip(shape)
                    .border(1.dp, colors.text.copy(alpha = 0.25f), shape)
                    .clickable { onTapEmpty(r, c) },
                contentAlignment = Alignment.Center,
            ) { Text("+", color = colors.text.copy(alpha = 0.4f), fontSize = 22.sp) }
        }

        page.tiles.forEach { tile ->
            key(tile.id) {
                DraggableTile(tile, deck, g, selected == tile.id, onTapTile, onDrop)
            }
        }
    }
}

@Composable
private fun DraggableTile(
    tile: Tile,
    deck: DeckSettings,
    g: GridGeometry,
    isSelected: Boolean,
    onTap: (String) -> Unit,
    onDrop: (String, Int, Int) -> Unit,
) {
    val density = LocalDensity.current
    val view = LocalView.current
    var drag by remember { mutableStateOf(Offset.Zero) }
    var dragging by remember { mutableStateOf(false) }
    val currentTile by rememberUpdatedState(tile)
    val currentG by rememberUpdatedState(g)
    val currentDrop by rememberUpdatedState(onDrop)
    val x = g.x(tile.col)
    val y = g.y(tile.row)
    val w = with(density) { g.w(tile.colSpan).toDp() }
    val h = with(density) { g.h(tile.rowSpan).toDp() }

    Box(
        Modifier
            .offset { IntOffset((x + drag.x).roundToInt(), (y + drag.y).roundToInt()) }
            .size(w, h)
            .zIndex(if (dragging) 2f else if (isSelected) 1f else 0f)
            .graphicsLayer {
                val s = if (dragging) 1.06f else 1f
                scaleX = s
                scaleY = s
                alpha = if (dragging) 0.85f else 1f
            }
            .pointerInput(tile.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        dragging = true
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    },
                    onDragEnd = {
                        val t = currentTile
                        val geo = currentG
                        // Drop target = the cell under the centre of the tile's top-left cell.
                        val (row, col) = geo.cellAt(geo.x(t.col) + drag.x + geo.cellW / 2, geo.y(t.row) + drag.y + geo.cellH / 2)
                        drag = Offset.Zero
                        dragging = false
                        currentDrop(t.id, row, col)
                    },
                    onDragCancel = {
                        drag = Offset.Zero
                        dragging = false
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        drag += amount
                    },
                )
            }
            .pointerInput(tile.id) { detectTapGestures(onTap = { onTap(tile.id) }) },
    ) {
        TileFace(tile, deck, outline = if (isSelected) LocalDeckColors.current.accent else null)
    }
}
