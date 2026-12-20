package dev.deckpad.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Radius
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.PaddingValues

/** A phone with a deck on it. [empty] = dashed cells and one with a plus; [toPc] = a cable to a PC next to it. */
@Composable
fun DeckDrawing(modifier: Modifier = Modifier, empty: Boolean = false, toPc: Boolean = false) {
    val c = Deck.colors
    Canvas(modifier) {
        val phoneW = if (toPc) size.width * 0.46f else size.width
        val phoneH = if (toPc) phoneW * 0.55f else size.height
        phone(Offset(0f, (size.height - phoneH) / 2), Size(phoneW, phoneH), c.surface2, c.line, c.surface3, c.accent, empty)
        if (toPc) {
            val mid = size.height / 2
            val w = size.width * 0.34f
            val left = size.width - w
            drawLine(c.accent, Offset(phoneW, mid), Offset(left, mid), 3.dp.toPx(), StrokeCap.Round,
                PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 7.dp.toPx())))
            val h = w * 0.66f
            val r = CornerRadius(6.dp.toPx())
            drawRoundRect(c.surface2, Offset(left, mid - h / 2), Size(w, h), r)
            drawRoundRect(c.line, Offset(left, mid - h / 2), Size(w, h), r, Stroke(2.dp.toPx()))
            drawLine(c.line, Offset(left + w * 0.3f, mid + h * 0.72f), Offset(left + w * 0.7f, mid + h * 0.72f), 4.dp.toPx(), StrokeCap.Round)
            drawLine(c.line, Offset(left + w / 2, mid + h / 2), Offset(left + w / 2, mid + h * 0.72f), 4.dp.toPx())
            drawCircle(c.accent, 5.dp.toPx(), Offset(left + w / 2, mid))
        }
    }
}

private fun DrawScope.phone(at: Offset, size: Size, body: Color, line: Color, cell: Color, accent: Color, empty: Boolean) {
    val r = CornerRadius(12.dp.toPx())
    drawRoundRect(body, at, size, r)
    drawRoundRect(line, at, size, r, Stroke(2.dp.toPx()))
    val pad = 10.dp.toPx()
    val gap = 6.dp.toPx()
    val cols = 4
    val rows = 2
    val w = (size.width - pad * 2 - gap * (cols - 1)) / cols
    val h = (size.height - pad * 2 - gap * (rows - 1)) / rows
    for (row in 0 until rows) for (col in 0 until cols) {
        val p = Offset(at.x + pad + col * (w + gap), at.y + pad + row * (h + gap))
        val first = row == 0 && col == 0
        val corner = CornerRadius(5.dp.toPx())
        if (empty) {
            drawRoundRect(if (first) accent else line, p, Size(w, h), corner,
                Stroke(1.5.dp.toPx(), pathEffect = if (first) null else PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
            if (first) {
                val m = Offset(p.x + w / 2, p.y + h / 2)
                val a = minOf(w, h) * 0.22f
                drawLine(accent, m - Offset(a, 0f), m + Offset(a, 0f), 2.dp.toPx(), StrokeCap.Round)
                drawLine(accent, m - Offset(0f, a), m + Offset(0f, a), 2.dp.toPx(), StrokeCap.Round)
            }
        } else {
            drawRoundRect(if ((row + col) % 3 == 0) accent else cell, p, Size(w, h), corner)
        }
    }
}

/** Outlines of tiles while the deck is on its way. */
@Composable
fun SkeletonTiles(text: String, rows: Int = 3, cols: Int = 5) {
    val c = Deck.colors
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(
        0.45f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "pulse",
    )
    Box(Modifier.fillMaxSize().semantics { liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(8.dp).graphicsLayer { alpha = pulse }) {
            val gap = 8.dp.toPx()
            val w = (size.width - gap * (cols - 1)) / cols
            val h = (size.height - gap * (rows - 1)) / rows
            for (r in 0 until rows) for (col in 0 until cols) {
                drawRoundRect(c.surface2, Offset(col * (w + gap), r * (h + gap)), Size(w, h), CornerRadius(16.dp.toPx()))
            }
        }
        Text(text, Modifier.clip(Radius.medium).background(c.surface3).padding(PaddingValues(16.dp, 10.dp)),
            style = MaterialTheme.typography.bodyLarge, color = c.text)
    }
}
