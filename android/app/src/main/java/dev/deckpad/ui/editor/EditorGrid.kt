package dev.deckpad.ui.editor

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.Tile
import dev.deckpad.domain.LayoutOps
import dev.deckpad.ui.deck.Glide
import dev.deckpad.ui.deck.GridGeometry
import dev.deckpad.ui.deck.Release
import dev.deckpad.ui.deck.TileFace
import dev.deckpad.ui.deck.rememberGlide
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Motion
import kotlin.math.roundToInt

class GridEvents(
    val tapTile: (String) -> Unit,
    val tapEmpty: (row: Int, col: Int) -> Unit,
    val drop: (id: String, row: Int, col: Int) -> Unit,
    val resize: (id: String, rowSpan: Int, colSpan: Int) -> Unit,
    /** -1 = zoom in (fewer, bigger cells), +1 = zoom out. */
    val pinch: (Int) -> Unit,
)

/** Where a tile would end up if the finger was lifted now, and whether it fits there. */
private data class Landing(val row: Int, val col: Int, val rowSpan: Int, val colSpan: Int, val ok: Boolean)

/**
 * The page in edit mode. Tap selects; a selected tile can be dragged at once, any other after a long press. The round
 * handle at the corner of the selected tile resizes it. An outline shows where things land.
 */
@Composable
fun EditorGrid(page: Page, deck: DeckSettings, ink: Color, selected: String?, events: GridEvents, modifier: Modifier = Modifier) {
    val c = Deck.colors
    val density = LocalDensity.current
    val now by rememberUpdatedState(events)
    val currentPage by rememberUpdatedState(page)
    // The tile under the finger and how far it was moved; the handle works the same way.
    var dragged by remember { mutableStateOf<String?>(null) }
    var resizing by remember { mutableStateOf(false) }
    var by by remember { mutableStateOf(Offset.Zero) }
    var released by remember { mutableStateOf<Release?>(null) }
    LaunchedEffect(released) { released?.run() }

    BoxWithConstraints(
        modifier.pointerInput(Unit) {
            // Two fingers only; single-finger input is left alone for the tiles.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var zoom = 1f
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.count { it.pressed } >= 2) {
                        zoom *= event.calculateZoom()
                        if (zoom > 1.35f) {
                            now.pinch(-1)
                            zoom = 1f
                        } else if (zoom < 0.74f) {
                            now.pinch(1)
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
        val geo by rememberUpdatedState(g)
        val shape = RoundedCornerShape(deck.tileRadius.dp)
        fun Float.dp() = with(density) { this@dp.toDp() }

        val landing by remember {
            derivedStateOf {
                val p = currentPage
                val t = p.tiles.firstOrNull { it.id == dragged } ?: return@derivedStateOf null
                if (resizing) {
                    val cols = (t.colSpan + (by.x / (geo.cellW + geo.gap)).roundToInt()).coerceIn(1, p.cols - t.col)
                    val rows = (t.rowSpan + (by.y / (geo.cellH + geo.gap)).roundToInt()).coerceIn(1, p.rows - t.row)
                    Landing(t.row, t.col, rows, cols, LayoutOps.resize(p, t.id, rows, cols) != null)
                } else {
                    // The cell under the centre of the tile's top-left cell.
                    val (row, col) = geo.cellAt(geo.x(t.col) + by.x + geo.cellW / 2, geo.y(t.row) + by.y + geo.cellH / 2)
                    val next = LayoutOps.moveOrSwap(p, t.id, row, col)
                    val at = next?.tiles?.firstOrNull { it.id == t.id }
                    Landing(at?.row ?: row, at?.col ?: col, if (at == null) 1 else t.rowSpan, if (at == null) 1 else t.colSpan, next != null)
                }
            }
        }

        fun finish() {
            val l = landing
            val id = dragged
            if (id != null && !resizing) released = Release(id, by)
            if (l != null && id != null) {
                if (resizing) now.resize(id, l.rowSpan, l.colSpan) else now.drop(id, l.row, l.col)
            }
            dragged = null
            resizing = false
            by = Offset.Zero
        }

        fun cancel() {
            dragged?.let { if (!resizing) released = Release(it, by) }
            dragged = null
            resizing = false
            by = Offset.Zero
        }

        for (r in 0 until page.rows) for (col in 0 until page.cols) {
            if (LayoutOps.tileAt(page, r, col) != null) continue
            Box(
                Modifier.offset { IntOffset(g.x(col).roundToInt(), g.y(r).roundToInt()) }.size(g.cellW.dp(), g.cellH.dp())
                    .clip(shape).border(1.dp, ink.copy(alpha = 0.45f), shape)
                    .clickable(onClickLabel = "Add a tile here", role = Role.Button) { now.tapEmpty(r, col) }
                    .semantics { contentDescription = "Free cell, row ${r + 1}, column ${col + 1}" },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Add, null, tint = ink.copy(alpha = 0.7f)) }
        }

        landing?.let { l ->
            Box(
                Modifier.zIndex(3f).offset { IntOffset(g.x(l.col).roundToInt(), g.y(l.row).roundToInt()) }
                    .size(g.w(l.colSpan.coerceAtMost(page.cols)).dp(), g.h(l.rowSpan.coerceAtMost(page.rows)).dp())
                    .border(3.dp, if (l.ok) c.accent else c.error, shape),
            )
        }

        var held: Glide? = null      // the selected tile's, so that its handle goes along
        page.tiles.forEach { tile ->
            key(tile.id) {
                val view = LocalView.current
                val moving = dragged == tile.id && !resizing
                val isSelected = selected == tile.id
                val glide = rememberGlide(tile.row, tile.col)
                if (isSelected) held = glide
                val lift by animateFloatAsState(if (moving) 1f else 0f, Motion.small(), label = "lift")
                Box(
                    Modifier
                        .offset {
                            val d = if (moving) by else released?.takeIf { it.id == tile.id }?.by ?: Offset.Zero
                            IntOffset((g.x(glide) + d.x).roundToInt(), (g.y(glide) + d.y).roundToInt())
                        }
                        .size(g.w(tile.colSpan).dp(), g.h(tile.rowSpan).dp())
                        .zIndex(if (moving) 2f else if (isSelected) 1f else 0f)
                        .graphicsLayer {
                            scaleX = 1f + 0.06f * lift
                            scaleY = scaleX
                            alpha = 1f - 0.15f * lift
                        }
                        .pointerInput(tile.id, isSelected) {
                            val start = { _: Offset ->
                                by = Offset.Zero
                                resizing = false
                                dragged = tile.id
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                Unit
                            }
                            if (isSelected) {
                                detectDragGestures(start, ::finish, ::cancel) { change, amount ->
                                    change.consume()
                                    by += amount
                                }
                            } else {
                                detectDragGesturesAfterLongPress(start, ::finish, ::cancel) { change, amount ->
                                    change.consume()
                                    by += amount
                                }
                            }
                        }
                        .pointerInput(tile.id) { detectTapGestures(onTap = { now.tapTile(tile.id) }) }
                        .clearAndSetSemantics {
                            contentDescription = "${tile.label.ifEmpty { "Tile without a name" }}, row ${tile.row + 1}, column ${tile.col + 1}"
                            role = Role.Button
                            this.selected = isSelected
                            onClick(if (isSelected) "Edit" else "Select") { now.tapTile(tile.id); true }
                        },
                ) {
                    TileFace(tile, deck, outline = if (isSelected) c.accent else null)
                }
            }
        }

        // A 48 dp target around a smaller handle, over the bottom right corner.
        val tile = page.tiles.firstOrNull { it.id == selected }
        val at = held
        if (tile != null && at != null && (dragged == null || resizing)) {
            val half = with(density) { 24.dp.toPx() }
            val inset = with(density) { 10.dp.toPx() }
            Box(
                Modifier.zIndex(4f)
                    .offset {
                        val d = if (resizing) by else released?.takeIf { it.id == tile.id }?.by ?: Offset.Zero
                        IntOffset(
                            (g.x(at) + g.w(tile.colSpan) - inset - half + d.x).roundToInt(),
                            (g.y(at) + g.h(tile.rowSpan) - inset - half + d.y).roundToInt(),
                        )
                    }
                    .size(48.dp)
                    .pointerInput(tile.id) {
                        detectDragGestures(
                            onDragStart = {
                                by = Offset.Zero
                                resizing = true
                                dragged = tile.id
                            },
                            onDragEnd = ::finish, onDragCancel = ::cancel,
                        ) { change, amount ->
                            change.consume()
                            by += amount
                        }
                    }
                    .semantics { contentDescription = "Drag to resize. The size can also be set under Edit, More." },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(c.accent).border(2.dp, c.bg, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.OpenInFull, null, Modifier.size(16.dp).rotate(90f), tint = c.onAccent)
                }
            }
        }
    }
}
