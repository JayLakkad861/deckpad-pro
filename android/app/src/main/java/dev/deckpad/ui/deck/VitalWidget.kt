package dev.deckpad.ui.deck

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import dev.deckpad.data.model.Tile
import dev.deckpad.data.model.WidgetSpec
import dev.deckpad.data.vitals.VitalsFormat
import dev.deckpad.data.vitals.VitalsFrame
import dev.deckpad.data.vitals.VitalsStore
import dev.deckpad.domain.DashboardCards
import dev.deckpad.ui.theme.LocalDeckColors
import dev.deckpad.ui.theme.Motion
import dev.deckpad.ui.theme.parseHexColor
import kotlinx.coroutines.flow.MutableStateFlow

val LocalVitals = staticCompositionLocalOf<VitalsStore?> { null }

private val WarnColor = Color(0xFFFFB74D)
private val CritColor = Color(0xFFEF5350)
private val EmptyFrame = MutableStateFlow(VitalsFrame(0, emptyMap()))
private val EmptyMeta = MutableStateFlow(emptyMap<String, dev.deckpad.data.vitals.MetricMeta>())

/** Live PC data drawn inside a tile: gauge, bar, graph or plain value. */
@Composable
fun VitalWidget(tile: Tile, spec: WidgetSpec, fg: Color, side: Dp, labelSize: TextUnit, showLabel: Boolean) {
    val store = LocalVitals.current
    val frame by (store?.frame ?: EmptyFrame).collectAsState()
    val metas by (store?.meta ?: EmptyMeta).collectAsState()
    val meta = metas[spec.metric]
    val value = frame.values[spec.metric]
    val unit = meta?.unit ?: ""
    val span = spec.span.coerceIn(10, VitalsStore.HISTORY)
    val history = if (spec.type == "graph") {
        remember(frame.seq, spec.metric, span) { store?.history(spec.metric, span) ?: FloatArray(0) }
    } else {
        null
    }
    val max = VitalsFormat.scaleMax(spec.max, meta?.max, value, history)
    val normal = parseHexColor(spec.color, LocalDeckColors.current.accent)
    val color = when (VitalsFormat.level(value, spec.warn, spec.crit)) {
        VitalsFormat.CRIT -> CritColor
        VitalsFormat.WARN -> WarnColor
        else -> normal
    }
    val text = value?.let { VitalsFormat.format(it, unit, spec.metric) } ?: "—"
    val label = if (showLabel) tile.label.ifEmpty { meta?.label ?: DashboardCards.name(spec.metric) } else ""
    // Read only while drawing, so a moving needle doesn't compose or lay out anything.
    val part = animateFloatAsState(if (value == null || value.isNaN()) 0f else (value / max).coerceIn(0f, 1f), tween(Motion.VALUE), label = "part")
    val density = LocalDensity.current
    val big = with(density) { (side * 0.22f).toSp() }
    val track = fg.copy(alpha = 0.15f)

    when (spec.type) {
        "bar" -> Column(
            Modifier.fillMaxSize().padding(horizontal = side * 0.1f),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                if (label.isNotEmpty()) {
                    Text(label, color = fg, fontSize = labelSize, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                }
                Text(text, color = fg, fontSize = labelSize, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Spacer(Modifier.height(side * 0.06f))
            Canvas(Modifier.fillMaxWidth().height(side * 0.14f)) {
                val r = CornerRadius(size.height / 2, size.height / 2)
                drawRoundRect(track, cornerRadius = r)
                val fraction = part.value
                if (fraction > 0f) {
                    drawRoundRect(color, size = Size(maxOf(size.width * fraction, size.height), size.height), cornerRadius = r)
                }
            }
        }

        "graph" -> Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize().padding(top = side * 0.32f, bottom = side * 0.06f)) {
                val h = history ?: return@Canvas
                if (h.size < 2) return@Canvas
                val step = size.width / (span - 1).coerceAtLeast(1)
                val x0 = size.width - step * (h.size - 1)   // newest sample at the right edge
                val line = Path()
                val fill = Path()
                var started = false
                var lastX = x0
                h.forEachIndexed { i, v ->
                    if (v.isNaN()) return@forEachIndexed
                    val x = x0 + step * i
                    val y = size.height * (1f - (v / max).coerceIn(0f, 1f))
                    if (!started) {
                        line.moveTo(x, y)
                        fill.moveTo(x, size.height)
                        fill.lineTo(x, y)
                        started = true
                    } else {
                        line.lineTo(x, y)
                        fill.lineTo(x, y)
                    }
                    lastX = x
                }
                if (!started) return@Canvas
                fill.lineTo(lastX, size.height)
                fill.close()
                drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.45f), color.copy(alpha = 0.02f))))
                drawPath(line, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = side * 0.08f, vertical = side * 0.06f),
                verticalAlignment = Alignment.Top,
            ) {
                Text(label, color = fg.copy(alpha = 0.8f), fontSize = labelSize, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(text, color = fg, fontSize = labelSize * 1.25f, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }

        "value" -> Column(
            Modifier.fillMaxSize().padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(text, color = if (color == normal) fg else color, fontSize = big * 1.1f,
                fontWeight = FontWeight.Bold, maxLines = 1)
            if (label.isNotEmpty()) {
                Text(label, color = fg.copy(alpha = 0.75f), fontSize = labelSize, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }

        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { // gauge
            Canvas(Modifier.fillMaxSize().padding(side * 0.1f)) {
                val stroke = side.toPx() * 0.085f
                val d = minOf(size.width, size.height) - stroke
                val topLeft = Offset((size.width - d) / 2, (size.height - d) / 2)
                val arc = Size(d, d)
                drawArc(track, 135f, 270f, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
                val fraction = part.value
                if (fraction > 0f) {
                    drawArc(color, 135f, 270f * fraction, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
            Text(text, color = fg, fontSize = big, fontWeight = FontWeight.Bold, maxLines = 1)
            if (label.isNotEmpty()) {
                Text(label, color = fg.copy(alpha = 0.75f), fontSize = labelSize * 0.9f, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = side * 0.05f))
            }
        }
    }
}
