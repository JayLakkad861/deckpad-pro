package dev.deckpad.ui.theme

import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import dev.deckpad.data.model.ThemeColors
import dev.deckpad.data.model.ThemeSpec

/** The handful of colours the deck itself uses. Tiles fall back to these when they set no colour. */
data class DeckColors(
    val background: Color,
    val tile: Color,
    val text: Color,
    val accent: Color,
) {
    val isLight: Boolean get() = background.luminance() > 0.5f
}

val AmoledColors = DeckColors(Color(0xFF000000), Color(0xFF161616), Color(0xFFFFFFFF), Color(0xFF64B5F6))
val DarkColors = DeckColors(Color(0xFF0E1116), Color(0xFF1F2630), Color(0xFFF2F5F9), Color(0xFF6CB6FF))
val LightColors = DeckColors(Color(0xFFEEF0F3), Color(0xFFFFFFFF), Color(0xFF1B1B1F), Color(0xFF1565C0))

val LocalDeckColors = staticCompositionLocalOf { AmoledColors }

/** Material You colours come from the wallpaper and need Android 12 (API 31) or newer. */
fun dynamicColorAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** The accent presets: name, colour on dark themes, colour on light ones. Both can be read as text. */
enum class Accent(val key: String, val label: String, val dark: Color, val light: Color) {
    BLUE("blue", "Signal blue", Color(0xFF6CB6FF), Color(0xFF0B5CAD)),
    MINT("mint", "Mint", Color(0xFF4FD8B4), Color(0xFF00695A)),
    VIOLET("violet", "Violet", Color(0xFFB79CFF), Color(0xFF6240C4)),
    CORAL("coral", "Coral", Color(0xFFFF9478), Color(0xFFAD3517)),
    AMBER("amber", "Amber", Color(0xFFF5C04E), Color(0xFF7A5000)),
}

private fun accentColor(choice: String, light: Boolean, own: Color): Color {
    val preset = Accent.entries.firstOrNull { it.key == choice } ?: return parseHexColor(choice, own)
    return if (light) preset.light else preset.dark
}

@Composable
fun resolveDeckColors(theme: ThemeSpec): DeckColors {
    val base = baseColors(theme)
    return if (theme.accent.isEmpty()) base else base.copy(accent = accentColor(theme.accent, base.isLight, base.accent))
}

@Composable
private fun baseColors(theme: ThemeSpec): DeckColors = when (theme.mode) {
    "dark" -> DarkColors
    "light" -> LightColors
    "custom" -> customColors(theme.custom)
    "dynamic" -> if (dynamicColorAvailable()) {
        val s = dynamicDarkColorScheme(LocalContext.current)
        DeckColors(s.background, s.surfaceVariant, s.onSurfaceVariant, s.primary)
    } else {
        DarkColors
    }
    else -> AmoledColors
}

fun customColors(c: ThemeColors) = DeckColors(
    background = parseHexColor(c.background, AmoledColors.background),
    tile = parseHexColor(c.tile, AmoledColors.tile),
    text = parseHexColor(c.text, AmoledColors.text),
    accent = parseHexColor(c.accent, AmoledColors.accent),
)

/** Black or white, whichever reads better on [c]. */
fun contentColorFor(c: Color): Color =
    Color(0xFF111111).let { dark -> if (contrast(dark, c) >= contrast(Color.White, c)) dark else Color.White }

/** The whole app in the deck's theme. Changing the theme takes effect at once. */
@Composable
fun DeckPadTheme(theme: ThemeSpec = ThemeSpec(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDeckColors provides resolveDeckColors(theme)) { NewLook(content) }
}

fun parseHexColor(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank()) return fallback
    return try {
        Color(android.graphics.Color.parseColor(hex.trim()))
    } catch (e: IllegalArgumentException) {
        fallback
    }
}

/** "#RRGGBB" (or "#AARRGGBB" when not opaque) for storing in the config. */
fun Color.toHex(): String {
    val argb = android.graphics.Color.argb(
        (alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt(),
    )
    return if (alpha >= 0.999f) String.format("#%06X", argb and 0xFFFFFF) else String.format("#%08X", argb)
}
