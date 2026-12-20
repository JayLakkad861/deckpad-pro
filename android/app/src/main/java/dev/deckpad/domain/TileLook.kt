package dev.deckpad.domain

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/** The colours of one tile: [top] to [bottom] fill it, [edgeTop] to [edgeBottom] draw its edge (no edge when 0 wide). */
data class TileLook(
    val top: Color, val bottom: Color, val text: Color,
    val edgeTop: Color = Color.Transparent, val edgeBottom: Color = Color.Transparent, val edgeWidth: Float = 0f,
)

/** Turns a tile's colours into the look of a style. Pure, so the contrast rules are unit-tested. */
object TileLooks {
    fun contrast(a: Color, b: Color): Float {
        val x = a.luminance()
        val y = b.luminance()
        return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }

    /** [text] if it can be read on [on], else black or white. */
    private fun readable(text: Color, on: Color, min: Float = 3f): Color = when {
        contrast(text, on) >= min -> text
        contrast(Color.White, on) >= contrast(Color.Black, on) -> Color.White
        else -> Color(0xFF111111)
    }

    /**
     * [own] = the tile has a colour of its own, [behind] = what can be seen through it. Flat keeps exactly the colours that
     * were chosen. The other styles change the fill, so they may also have to change the text.
     */
    fun of(style: String, bg: Color, bg2: Color?, text: Color, behind: Color, accent: Color, own: Boolean, pressed: Boolean): TileLook {
        val under = behind.copy(alpha = 1f)
        return when (style) {
            "glass" -> {
                val tint = bg.copy(alpha = if (own) 0.45f else 0.30f)
                val light = if (under.luminance() > 0.5f) 0.35f else 0.14f
                val shine = if (pressed) light + 0.14f else light
                val top = Color.White.copy(alpha = shine).compositeOver(tint)
                val bottom = (bg2?.copy(alpha = 0.45f) ?: tint).let { Color.White.copy(alpha = shine * 0.3f).compositeOver(it) }
                val middle = lerp(top.compositeOver(under), bottom.compositeOver(under), 0.5f)
                TileLook(top, bottom, readable(text, middle), Color.White.copy(alpha = 0.40f), Color.White.copy(alpha = 0.10f), 1f)
            }
            "neumorphic" -> {
                val high = lerp(bg, Color.White, 0.10f)
                val low = lerp(bg2 ?: bg, Color.Black, 0.16f)
                val light = lerp(bg, Color.White, 0.28f)
                val shade = lerp(bg2 ?: bg, Color.Black, 0.45f)
                // Pressed = pushed in: the light comes from the other side.
                if (pressed) TileLook(low, high, text, shade, light, 1.5f) else TileLook(high, low, text, light, shade, 1.5f)
            }
            "outlined" -> {
                val line = if (own) visible(bg, under) else accent.copy(alpha = 0.75f)
                val fill = line.copy(alpha = if (pressed) 0.35f else 0.10f)
                TileLook(fill, fill, readable(text, fill.compositeOver(under)), line, line, 2f)
            }
            else -> {
                val top = if (pressed) lerp(bg, Color.White, 0.18f).copy(alpha = bg.alpha) else bg
                TileLook(top, if (pressed) top else bg2 ?: bg, text)
            }
        }
    }

    /** [c] moved away from [on] until a line in it can be seen (3:1). */
    private fun visible(c: Color, on: Color): Color {
        val solid = c.copy(alpha = 1f)
        val goal = if (on.luminance() > 0.4f) Color.Black else Color.White
        var t = 0f
        while (t < 1f && contrast(lerp(solid, goal, t), on) < 3f) t += 0.1f
        return lerp(solid, goal, t.coerceAtMost(1f))
    }

    /** True when a label in [text] is hard to read on a fill of [bg] (below 3:1, the limit for large text). */
    fun hardToRead(text: Color, bg: Color, behind: Color): Boolean =
        contrast(text, bg.compositeOver(behind.copy(alpha = 1f))) < 3f
}
