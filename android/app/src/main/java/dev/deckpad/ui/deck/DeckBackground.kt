package dev.deckpad.ui.deck

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import dev.deckpad.data.model.Backdrop
import dev.deckpad.data.store.IconCache
import dev.deckpad.ui.theme.LocalDeckColors
import dev.deckpad.ui.theme.parseHexColor
import dev.deckpad.ui.theme.reducedMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What is behind the tiles. [moving] = false shows one still picture of the animated background (previews). */
@Composable
fun DeckBackground(backdrop: Backdrop, modifier: Modifier = Modifier, moving: Boolean = true) {
    val colors = LocalDeckColors.current
    val first = parseHexColor(backdrop.color, lerp(colors.background, colors.accent, if (colors.isLight) 0.22f else 0.28f))
    val second = parseHexColor(backdrop.color2, colors.background)
    Box(modifier.fillMaxSize().background(colors.background)) {
        when (backdrop.type) {
            "solid" -> Box(Modifier.fillMaxSize().background(parseHexColor(backdrop.color, colors.background)))
            "gradient" -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(first, second))))
            "animated" -> Drifting(first, second, moving && !reducedMotion())
            "image" -> Picture(backdrop)
        }
    }
}

/** The colour labels are really read on, as far as it can be known: used to keep text readable. */
@Composable
fun backdropColor(backdrop: Backdrop): Color {
    val colors = LocalDeckColors.current
    return when (backdrop.type) {
        "solid" -> parseHexColor(backdrop.color, colors.background)
        "gradient", "animated" -> lerp(
            parseHexColor(backdrop.color, lerp(colors.background, colors.accent, 0.25f)), parseHexColor(backdrop.color2, colors.background), 0.5f,
        )
        "image" -> lerp(Color.Gray, Color.Black, backdrop.dim.coerceIn(0f, 0.9f))
        else -> colors.background
    }
}

/** Two soft lights that drift slowly. Only redraws; nothing is laid out or composed again. */
@Composable
private fun Drifting(first: Color, second: Color, moving: Boolean) {
    val phase = remember { mutableFloatStateOf(0.12f) }
    if (moving) {
        // So slow that 20 pictures a second look the same as 90, for a fraction of the work and the heat.
        LaunchedEffect(Unit) {
            var last = withFrameMillis { it }
            while (true) {
                delay(50)
                withFrameMillis { now ->      // waits while the app is not on the screen
                    phase.floatValue = (phase.floatValue + (now - last).coerceAtMost(200) / 40_000f) % 1f
                    last = now
                }
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val a = phase.floatValue * 2f * PI.toFloat()
        drawRect(second)
        val r = size.width * 0.55f
        val one = Offset(size.width * (0.3f + 0.18f * cos(a)), size.height * (0.35f + 0.3f * sin(a)))
        val two = Offset(size.width * (0.75f + 0.15f * cos(a + 2f)), size.height * (0.7f + 0.3f * sin(a + 2f)))
        drawRect(Brush.radialGradient(listOf(first.copy(alpha = 0.85f), first.copy(alpha = 0f)), one, r))
        drawRect(Brush.radialGradient(listOf(first.copy(alpha = 0.55f), first.copy(alpha = 0f)), two, r * 0.8f))
    }
}

@Composable
private fun Picture(backdrop: Backdrop) {
    val cache = LocalIconCache.current ?: return
    val name = IconCache.imageName(backdrop.image) ?: return
    val version by cache.version.collectAsState()
    // Read away from the main thread: a full-screen picture takes a moment to open.
    val image by produceState<ImageBitmap?>(null, name, version) { if (value == null) value = withContext(Dispatchers.IO) { cache.load(name) } }
    image?.let {
        Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = backdrop.dim.coerceIn(0f, 0.9f))))
    }
}
