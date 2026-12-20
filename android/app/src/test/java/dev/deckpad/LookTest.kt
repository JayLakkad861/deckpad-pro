package dev.deckpad

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import dev.deckpad.domain.TileLooks
import dev.deckpad.ui.theme.Accent
import dev.deckpad.ui.theme.AmoledColors
import dev.deckpad.ui.theme.DarkColors
import dev.deckpad.ui.theme.LightColors
import dev.deckpad.ui.theme.contrast
import dev.deckpad.ui.theme.paletteFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Everything that is text must be readable: 4.5:1 in the app, 3:1 for the large labels on tiles. */
class LookTest {
    private val themes = listOf(AmoledColors, DarkColors, LightColors)

    @Test fun everyThemeWithEveryAccentIsReadable() {
        for (theme in themes) for (accent in Accent.entries) {
            val p = paletteFor(theme.copy(accent = if (theme.isLight) accent.light else accent.dark))
            val where = "${accent.label} on ${theme.background}"
            for (surface in listOf(p.bg, p.surface1, p.surface2)) {
                assertTrue("text, $where", contrast(p.text, surface) >= 4.5f)
                assertTrue("muted text, $where", contrast(p.textMuted, surface) >= 4.5f)
                assertTrue("accent, $where", contrast(p.accent, surface) >= 4.5f)
                assertTrue("error, $where", contrast(p.error, surface) >= 4.5f)
                assertTrue("warning, $where", contrast(p.warn, surface) >= 4.5f)
            }
            assertTrue("on accent, $where", contrast(p.onAccent, p.accent) >= 4.5f)
        }
    }

    @Test fun theChosenAccentIsReallyUsed() {
        for (theme in themes) for (accent in Accent.entries) {
            val color = if (theme.isLight) accent.light else accent.dark
            assertEquals(accent.label, color, paletteFor(theme.copy(accent = color)).accent)
        }
    }

    private val fills = listOf(0xFF161616, 0xFFFFFFFF, 0xFF1E88E5, 0xFFFDD835, 0xFFB71C1C, 0xFF000000).map { Color(it) }

    @Test fun stylesThatChangeTheFillKeepLabelsReadable() {
        for (style in listOf("glass", "outlined")) for (bg in fills) for (behind in fills) for (pressed in listOf(false, true)) {
            for (text in listOf(Color.White, Color(0xFF1B1B1F))) {
                val look = TileLooks.of(style, bg, null, text, behind, Color(0xFF6CB6FF), own = true, pressed = pressed)
                val fill = lerp(look.top.compositeOver(behind), look.bottom.compositeOver(behind), 0.5f)
                assertTrue("$style $bg on $behind", contrast(look.text, fill) >= 3f)
                if (style == "outlined") assertTrue("line $bg on $behind", contrast(look.edgeTop, behind) >= 2.9f)
            }
        }
    }

    @Test fun flatKeepsTheChosenColours() {
        val look = TileLooks.of("flat", Color.Red, Color.Blue, Color.Yellow, Color.Black, Color.Green, own = true, pressed = false)
        assertEquals(listOf(Color.Red, Color.Blue, Color.Yellow), listOf(look.top, look.bottom, look.text))
        assertEquals(0f, look.edgeWidth, 0f)
    }

    @Test fun hardToReadLabelsAreNoticed() {
        assertTrue(TileLooks.hardToRead(Color.White, Color(0xFFFDD835), Color.Black))
        assertTrue(!TileLooks.hardToRead(Color.White, Color(0xFF161616), Color.Black))
    }
}
