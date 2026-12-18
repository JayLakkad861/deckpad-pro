package dev.deckpad.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.lightColorScheme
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
val DarkColors = DeckColors(Color(0xFF121212), Color(0xFF2A2A2E), Color(0xFFFFFFFF), Color(0xFF90CAF9))
val LightColors = DeckColors(Color(0xFFEEF0F3), Color(0xFFFFFFFF), Color(0xFF1B1B1F), Color(0xFF1565C0))

val LocalDeckColors = staticCompositionLocalOf { AmoledColors }

/** Material You colours come from the wallpaper and need Android 12 (API 31) or newer. */
fun dynamicColorAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
fun resolveDeckColors(theme: ThemeSpec): DeckColors = when (theme.mode) {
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
fun contentColorFor(c: Color): Color = if (c.luminance() > 0.5f) Color(0xFF111111) else Color.White

@Composable
fun DeckPadTheme(theme: ThemeSpec = ThemeSpec(), content: @Composable () -> Unit) {
    val deck = resolveDeckColors(theme)
    val onAccent = contentColorFor(deck.accent)
    val scheme = if (deck.isLight) {
        lightColorScheme(
            primary = deck.accent, onPrimary = onAccent, secondary = deck.accent,
            background = deck.background, surface = deck.tile, onSurface = deck.text, onBackground = deck.text,
            error = Color(0xFFC62828),
        )
    } else {
        darkColorScheme(
            primary = deck.accent, onPrimary = onAccent, secondary = deck.accent,
            background = deck.background, surface = Color(0xFF1C1C1E), onSurface = Color.White,
            surfaceVariant = Color(0xFF2A2A2E), onBackground = Color.White, error = Color(0xFFFF5252),
        )
    }
    CompositionLocalProvider(LocalDeckColors provides deck) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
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
