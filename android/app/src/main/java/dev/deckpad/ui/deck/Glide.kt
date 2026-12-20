package dev.deckpad.ui.deck

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import dev.deckpad.ui.theme.Motion

/**
 * Where a tile is drawn while it glides to a new cell, in rows and columns. Read [row] and [col] while placing, not
 * while composing: then a moving tile costs almost nothing.
 */
@Stable
class Glide(private val fromRow: Float, private val fromCol: Float, private val toRow: Int, private val toCol: Int, start: Float) {
    private val part = Animatable(start)
    val row: Float get() = fromRow + (toRow - fromRow) * part.value
    val col: Float get() = fromCol + (toCol - fromCol) * part.value

    suspend fun run() {
        if (part.value < 1f) part.animateTo(1f, Motion.drop())
    }

    /** On to another cell, from where the tile is now, also in the middle of a movement. */
    fun towards(row: Int, col: Int): Glide = Snapshot.withoutReadObservation { Glide(this.row, this.col, row, col, 0f) }
}

/** Call inside key(tile.id). The first time, the tile is simply there. */
@Composable
fun rememberGlide(row: Int, col: Int): Glide {
    val last = remember { arrayOfNulls<Glide>(1) }
    val glide = remember(row, col) { last[0]?.towards(row, col) ?: Glide(row.toFloat(), col.toFloat(), row, col, 1f) }
    SideEffect { last[0] = glide }
    LaunchedEffect(glide) { glide.run() }
    return glide
}

/** What the finger had moved a tile by; after letting go it settles to nothing. */
@Stable
class Release(val id: String, by: Offset) {
    private val rest = Animatable(by, Offset.VectorConverter)
    val by: Offset get() = rest.value
    suspend fun run() = rest.animateTo(Offset.Zero, Motion.drop())
}

/** Fades in and grows to its size. For what has just come on the screen. */
fun Modifier.arriving(from: Float = 0.97f): Modifier = composed {
    val part = remember { Animatable(0f) }
    LaunchedEffect(Unit) { part.animateTo(1f, Motion.sheetIn()) }
    graphicsLayer {
        alpha = part.value
        scaleX = from + (1f - from) * part.value
        scaleY = scaleX
    }
}
