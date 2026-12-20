package dev.deckpad

import dev.deckpad.ui.deck.Glide
import dev.deckpad.ui.deck.GridGeometry
import org.junit.Assert.assertEquals
import org.junit.Test

class GlideTest {
    private val grid = GridGeometry.of(530f, 320f, rows = 3, cols = 5, gap = 10f, aspect = 0f)

    @Test
    fun aTileThatHasNotMovedIsInItsCell() {
        val g = Glide(2f, 3f, 2, 3, 1f)
        assertEquals(grid.x(3), grid.x(g), 0.01f)
        assertEquals(grid.y(2), grid.y(g), 0.01f)
    }

    @Test
    fun aNewCellStartsFromWhereTheTileIsNow() {
        val halfway = Glide(0f, 0f, 0, 2, 0.5f)
        assertEquals(1f, halfway.col, 0.001f)
        val back = halfway.towards(1, 0)
        assertEquals(1f, back.col, 0.001f)
        assertEquals(0f, back.row, 0.001f)
    }
}
