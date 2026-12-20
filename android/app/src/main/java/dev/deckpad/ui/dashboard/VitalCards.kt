package dev.deckpad.ui.dashboard

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.deckpad.data.model.DashCard
import dev.deckpad.data.vitals.MetricMeta
import dev.deckpad.data.vitals.VitalsFormat
import dev.deckpad.data.vitals.VitalsFrame
import dev.deckpad.data.vitals.VitalsStore
import dev.deckpad.domain.DashboardCards
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Motion
import dev.deckpad.ui.theme.Palette
import dev.deckpad.ui.theme.Radius
import dev.deckpad.ui.theme.Space
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

val CARD_HEIGHT = 136.dp

/** Digits of equal width, so that changing numbers don't wobble. */
private fun TextStyle.steady() = copy(fontFeatureSettings = "tnum")

private fun levelColor(level: Int, c: Palette) = when (level) {
    VitalsFormat.CRIT -> c.error
    VitalsFormat.WARN -> c.warn
    else -> c.accent
}

/** One value of the PC on a card. [live] = connected; without it the card says so by showing no number. */
@Composable
fun VitalCard(card: DashCard, frame: VitalsFrame, metas: Map<String, MetricMeta>, store: VitalsStore?, live: Boolean) {
    val c = Deck.colors
    val meta = metas[card.metric]
    val value = frame.values[card.metric]
    val label = meta?.label ?: DashboardCards.name(card.metric)
    val text = value?.let { VitalsFormat.format(it, meta?.unit ?: "", card.metric) } ?: "—"
    val level = VitalsFormat.level(value, card.warn, card.crit)
    val lowIsBad = card.warn != null && card.crit != null && card.crit < card.warn
    val warning = when (level) {
        VitalsFormat.CRIT -> if (lowIsBad) "Very low" else "Very high"
        VitalsFormat.WARN -> if (lowIsBad) "Low" else "High"
        else -> null
    }
    val missing = live && metas.isNotEmpty() && meta == null
    Box(
        Modifier.fillMaxWidth().height(CARD_HEIGHT).clip(Radius.card).background(c.surface1).padding(Space.md)
            .semantics(mergeDescendants = true) {
                contentDescription = listOfNotNull(label, if (missing) DashboardCards.whyEmpty(card.metric) else text, warning).joinToString(", ")
            },
    ) {
        when {
            missing -> Column(Modifier.clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Head(label, null, level)
                Text(DashboardCards.whyEmpty(card.metric), style = MaterialTheme.typography.bodyMedium, color = c.textMuted,
                    maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            card.type == "line" -> LineCard(card, label, text, warning, level, meta, value, frame.seq, store)
            card.type == "bar" -> Column(Modifier.fillMaxSize().clearAndSetSemantics { }, verticalArrangement = Arrangement.SpaceBetween) {
                Head(label, warning, level)
                Text(text, style = MaterialTheme.typography.titleLarge.steady(), color = c.text, maxLines = 1)
                val needle = fraction(value, meta)
                Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                    val part = needle.value
                    val r = CornerRadius(size.height / 2)
                    drawRoundRect(c.surface3, cornerRadius = r)
                    if (part > 0f) drawRoundRect(levelColor(level, c), size = Size(maxOf(size.width * part, size.height), size.height), cornerRadius = r)
                }
            }
            card.type == "value" -> Column(Modifier.fillMaxSize().clearAndSetSemantics { }, verticalArrangement = Arrangement.SpaceBetween) {
                Head(label, warning, level)
                Text(text, style = MaterialTheme.typography.displaySmall.steady(), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            else -> Column(
                Modifier.fillMaxSize().clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Dial(fraction(value, meta), levelColor(level, c), full = card.type == "ring")
                    Text(text, style = MaterialTheme.typography.titleMedium.steady(), color = c.text, maxLines = 1)
                }
                Head(label, warning, level, centered = true)
            }
        }
    }
}

/** Read it only while drawing: then a moving needle doesn't compose or lay out anything. */
@Composable
private fun fraction(value: Float?, meta: MetricMeta?): State<Float> {
    val max = VitalsFormat.scaleMax(null, meta?.max, value, null)
    val part = if (value == null || value.isNaN()) 0f else (value / max).coerceIn(0f, 1f)
    return animateFloatAsState(part, tween(Motion.VALUE), label = "part")
}

/** The card's name; a warning comes with a sign and a word, not only with a colour. */
@Composable
private fun Head(label: String, warning: String?, level: Int, centered: Boolean = false) {
    val c = Deck.colors
    Row(
        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (centered) Arrangement.spacedBy(Space.xs, Alignment.CenterHorizontally) else Arrangement.spacedBy(Space.xs),
    ) {
        Text(label, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge, color = c.textMuted, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = if (centered) TextAlign.Center else TextAlign.Start)
        if (warning != null) {
            val tint = levelColor(level, c)
            Icon(if (level == VitalsFormat.CRIT) Icons.Filled.Error else Icons.Filled.Warning, null, Modifier.size(16.dp), tint = tint)
            Text(warning, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1)
        }
    }
}

/** A closed ring, or a gauge that is open at the bottom. */
@Composable
private fun Dial(needle: State<Float>, color: Color, full: Boolean) {
    val track = Deck.colors.surface3
    Canvas(Modifier.fillMaxSize()) {
        val part = needle.value
        val stroke = 9.dp.toPx()
        val d = size.minDimension - stroke
        val at = Offset((size.width - d) / 2, (size.height - d) / 2)
        val start = if (full) -90f else 135f
        val sweep = if (full) 360f else 270f
        drawArc(track, start, sweep, false, at, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Round))
        if (part > 0f) drawArc(color, start, sweep * part, false, at, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** The last two minutes. Tap the line to read the value at that moment. */
@Composable
private fun LineCard(
    card: DashCard, label: String, text: String, warning: String?, level: Int, meta: MetricMeta?, value: Float?, seq: Long, store: VitalsStore?,
) {
    val c = Deck.colors
    val n = VitalsStore.HISTORY
    val points = remember(seq, card.metric) { store?.history(card.metric, n) ?: FloatArray(0) }
    val max = VitalsFormat.scaleMax(null, meta?.max, value, points)
    val unit = meta?.unit ?: ""
    var touched by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(touched) {
        if (touched != null) {
            delay(4_000)
            touched = null
        }
    }
    // Position 0..1 on the card -> the sample there. The newest is at the right edge.
    val index = touched?.let { (points.size - 1 - ((1f - it) * (n - 1)).roundToInt()).takeIf { i -> i in points.indices && !points[i].isNaN() } }
    val peak = points.filterNot { it.isNaN() }.maxOrNull()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Column(Modifier.weight(0.36f).fillMaxHeight().clearAndSetSemantics { }, verticalArrangement = Arrangement.SpaceBetween) {
            Head(label, warning, level)
            Text(text, style = MaterialTheme.typography.titleLarge.steady(), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    index != null -> "${points.size - 1 - index} s ago: ${VitalsFormat.format(points[index], unit, card.metric)}"
                    peak != null -> "Highest in 2 min: ${VitalsFormat.format(peak, unit, card.metric)}"
                    else -> "No values yet"
                },
                style = MaterialTheme.typography.labelMedium.steady(), color = c.textMuted, maxLines = 2,
            )
        }
        val color = levelColor(level, c)
        Canvas(
            Modifier.weight(0.64f).fillMaxHeight()
                .pointerInput(Unit) { detectTapGestures { touched = (it.x / size.width).coerceIn(0f, 1f) } },
        ) {
            drawLine(c.surface3, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            if (points.size < 2) return@Canvas
            val pad = 4.dp.toPx()
            val step = size.width / (n - 1)
            fun x(i: Int) = size.width - step * (points.size - 1 - i)
            fun y(v: Float) = pad + (size.height - pad) * (1f - (v / max).coerceIn(0f, 1f))
            val line = Path()
            val fill = Path()
            var from = -1
            var last = 0
            points.forEachIndexed { i, v ->
                if (v.isNaN()) return@forEachIndexed
                if (from < 0) {
                    from = i
                    line.moveTo(x(i), y(v))
                    fill.moveTo(x(i), size.height)
                } else {
                    line.lineTo(x(i), y(v))
                }
                fill.lineTo(x(i), y(v))
                last = i
            }
            if (from < 0) return@Canvas
            fill.lineTo(x(last), size.height)
            fill.close()
            drawPath(fill, color.copy(alpha = 0.14f))
            drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (index != null) {
                val at = Offset(x(index), y(points[index]))
                drawLine(c.line, Offset(at.x, 0f), Offset(at.x, size.height), 1.dp.toPx())
                drawCircle(c.surface1, 6.dp.toPx(), at)
                drawCircle(color, 4.dp.toPx(), at)
            }
        }
    }
}
