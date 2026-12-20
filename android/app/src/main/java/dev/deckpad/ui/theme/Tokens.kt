package dev.deckpad.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colours by role. The values are the approved ones in docs/design/proposal.md; every text pair is 4.5:1 or better. */
data class Palette(
    val bg: Color,
    val surface1: Color,
    val surface2: Color,
    val surface3: Color,
    val line: Color,
    val text: Color,
    val textMuted: Color,
    val ok: Color,
    val warn: Color,
    val error: Color,
    val accent: Color,
    val onAccent: Color,
)

val DarkPalette = Palette(
    bg = Color(0xFF0E1116), surface1 = Color(0xFF161B22), surface2 = Color(0xFF1F2630), surface3 = Color(0xFF2A323E),
    line = Color(0xFF677487), text = Color(0xFFF2F5F9), textMuted = Color(0xFFA3AEBD), ok = Color(0xFF4ADE80),
    warn = Color(0xFFFBBF24), error = Color(0xFFFF7B72), accent = Color(0xFF6CB6FF), onAccent = Color(0xFF0B0F14),
)
val AmoledPalette = DarkPalette.copy(
    bg = Color(0xFF000000), surface1 = Color(0xFF0C0E12), surface2 = Color(0xFF15191F), surface3 = Color(0xFF20262F),
    line = Color(0xFF5C6878),
)
val LightPalette = Palette(
    bg = Color(0xFFF3F5F8), surface1 = Color(0xFFFFFFFF), surface2 = Color(0xFFE9EDF2), surface3 = Color(0xFFDCE2EA),
    line = Color(0xFF76828F), text = Color(0xFF12161C), textMuted = Color(0xFF4B5666), ok = Color(0xFF116B33),
    warn = Color(0xFF8A4B00), error = Color(0xFFB3261E), accent = Color(0xFF0B5CAD), onAccent = Color(0xFFFFFFFF),
)

/** The 4 dp grid. */
object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
}

object Radius {
    val small = RoundedCornerShape(8.dp)
    val medium = RoundedCornerShape(12.dp)
    val card = RoundedCornerShape(20.dp)
}

private fun style(size: Int, line: Int, weight: FontWeight) =
    TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

val DeckTypography = Typography(
    displaySmall = style(32, 40, FontWeight.SemiBold),
    titleLarge = style(22, 28, FontWeight.SemiBold),
    titleMedium = style(18, 24, FontWeight.SemiBold),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 20, FontWeight.Normal),
    bodySmall = style(12, 16, FontWeight.Medium),
    labelLarge = style(14, 20, FontWeight.Medium),
    labelMedium = style(12, 16, FontWeight.Medium),
)

internal val LocalPalette = staticCompositionLocalOf { DarkPalette }

/** `Deck.colors.textMuted` and so on. */
object Deck {
    val colors: Palette
        @Composable @ReadOnlyComposable get() = LocalPalette.current
}

internal fun contrast(a: Color, b: Color): Float {
    val x = a.luminance()
    val y = b.luminance()
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

/** The palette that goes with the deck's theme. The deck's own accent is kept as long as it can be read. */
fun paletteFor(deck: DeckColors): Palette {
    val base = when {
        deck.isLight -> LightPalette
        deck.background.luminance() == 0f -> AmoledPalette
        else -> DarkPalette
    }
    val standard = deck.accent in setOf(AmoledColors.accent, DarkColors.accent, LightColors.accent)
    if (standard || contrast(deck.accent, base.surface3) < 4.5f) return base
    return base.copy(accent = deck.accent, onAccent = contentColorFor(deck.accent))
}

/** The new look, in the colours of the deck's theme. */
@Composable
fun NewLook(content: @Composable () -> Unit) {
    val deck = LocalDeckColors.current
    val p = paletteFor(deck)
    val scheme = (if (deck.isLight) lightColorScheme() else darkColorScheme()).copy(
        primary = p.accent, onPrimary = p.onAccent, primaryContainer = p.surface3, onPrimaryContainer = p.text,
        secondary = p.accent, onSecondary = p.onAccent, secondaryContainer = p.surface3, onSecondaryContainer = p.text,
        background = p.bg, onBackground = p.text, surface = p.surface1, onSurface = p.text,
        surfaceVariant = p.surface2, onSurfaceVariant = p.textMuted, surfaceContainer = p.surface1,
        surfaceContainerLow = p.surface1, surfaceContainerHigh = p.surface2, surfaceContainerHighest = p.surface2,
        surfaceTint = p.surface1, inverseSurface = p.surface3, inverseOnSurface = p.text, inversePrimary = p.accent, outline = p.line, outlineVariant = p.surface3, error = p.error, onError = p.onAccent,
    )
    CompositionLocalProvider(LocalPalette provides p, LocalContentColor provides p.text) {
        MaterialTheme(
            colorScheme = scheme, typography = DeckTypography,
            shapes = Shapes(small = Radius.small, medium = Radius.medium, large = Radius.card), content = content,
        )
    }
}
