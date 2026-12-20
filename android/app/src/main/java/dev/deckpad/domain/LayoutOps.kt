package dev.deckpad.domain

import dev.deckpad.data.model.DeckConfig
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.Tile
import kotlin.random.Random

/**
 * Pure layout rules for the editor. Every function returns a new Page (or null when the
 * change is not possible), so the editor can keep old versions for undo/redo.
 */
object LayoutOps {
    const val MAX_GRID = 12

    fun inBounds(page: Page, t: Tile): Boolean =
        t.row >= 0 && t.col >= 0 && t.rowSpan >= 1 && t.colSpan >= 1 &&
            t.row + t.rowSpan <= page.rows && t.col + t.colSpan <= page.cols

    private fun cells(t: Tile): Sequence<Pair<Int, Int>> = sequence {
        for (r in t.row until t.row + t.rowSpan) for (c in t.col until t.col + t.colSpan) yield(r to c)
    }

    /** All tiles in bounds and no two tiles share a cell. */
    fun isValid(page: Page): Boolean {
        val used = HashSet<Pair<Int, Int>>()
        for (t in page.tiles) {
            if (!inBounds(page, t)) return false
            for (cell in cells(t)) if (!used.add(cell)) return false
        }
        return true
    }

    fun tileAt(page: Page, row: Int, col: Int): Tile? =
        page.tiles.firstOrNull { row in it.row until it.row + it.rowSpan && col in it.col until it.col + it.colSpan }

    private fun replace(page: Page, vararg updated: Tile): Page {
        val byId = updated.associateBy { it.id }
        return page.copy(tiles = page.tiles.map { byId[it.id] ?: it })
    }

    /**
     * Drag-and-drop: moves the tile so its top-left corner lands on (row, col). If another
     * tile is there, the two swap places when both still fit.
     */
    fun moveOrSwap(page: Page, tileId: String, row: Int, col: Int): Page? {
        val a = page.tiles.firstOrNull { it.id == tileId } ?: return null
        if (a.row == row && a.col == col) return page
        val moved = replace(page, a.copy(row = row, col = col))
        if (isValid(moved)) return moved
        val b = tileAt(page, row, col)?.takeIf { it.id != a.id } ?: return null
        val swapped = replace(page, a.copy(row = b.row, col = b.col), b.copy(row = a.row, col = a.col))
        return swapped.takeIf(::isValid)
    }

    fun resize(page: Page, tileId: String, rowSpan: Int, colSpan: Int): Page? {
        val t = page.tiles.firstOrNull { it.id == tileId } ?: return null
        if (rowSpan < 1 || colSpan < 1) return null
        return replace(page, t.copy(rowSpan = rowSpan, colSpan = colSpan)).takeIf(::isValid)
    }

    /** First free spot (row by row) where a rowSpan x colSpan tile fits. */
    fun findFree(page: Page, rowSpan: Int = 1, colSpan: Int = 1): Pair<Int, Int>? {
        for (r in 0..page.rows - rowSpan) for (c in 0..page.cols - colSpan) {
            val probe = Tile(id = "\u0000probe", row = r, col = c, rowSpan = rowSpan, colSpan = colSpan)
            if (isValid(page.copy(tiles = page.tiles + probe))) return r to c
        }
        return null
    }

    fun add(page: Page, tile: Tile): Page? = page.copy(tiles = page.tiles + tile).takeIf(::isValid)

    /** Puts 1x1 tiles into the free cells, row by row. Returns the page and the tiles that found no room. */
    fun fill(page: Page, tiles: List<Tile>): Pair<Page, List<Tile>> {
        var p = page
        tiles.forEachIndexed { i, t ->
            val (row, col) = findFree(p) ?: return p to tiles.drop(i)
            p = p.copy(tiles = p.tiles + t.copy(row = row, col = col, rowSpan = 1, colSpan = 1))
        }
        return p to emptyList()
    }

    fun freeCells(page: Page): Int = page.rows * page.cols - page.tiles.sumOf { it.rowSpan * it.colSpan }

    fun remove(page: Page, tileId: String): Page = page.copy(tiles = page.tiles.filterNot { it.id == tileId })

    /** Changes the grid size. Refused (null) if a tile would end up outside the new grid. */
    fun setGrid(page: Page, rows: Int, cols: Int): Page? {
        if (rows !in 1..MAX_GRID || cols !in 1..MAX_GRID) return null
        return page.copy(rows = rows, cols = cols).takeIf(::isValid)
    }

    fun allTileIds(cfg: DeckConfig): Set<String> =
        cfg.profiles.flatMap { p -> p.pages.flatMap { pg -> pg.tiles.map { it.id } } }.toSet()

    fun allPageIds(cfg: DeckConfig): Set<String> = cfg.profiles.flatMap { p -> p.pages.map { it.id } }.toSet()

    fun newId(prefix: String, taken: Set<String>, random: Random = Random.Default): String {
        val alphabet = "abcdefghijkmnopqrstuvwxyz23456789"
        while (true) {
            val id = prefix + (1..6).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
            if (id !in taken) return id
        }
    }
}
