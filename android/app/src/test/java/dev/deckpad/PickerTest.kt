package dev.deckpad

import dev.deckpad.data.library.AppEntry
import dev.deckpad.data.library.Picked
import dev.deckpad.data.model.DeckConfig
import dev.deckpad.data.model.DeckJson
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.Profile
import dev.deckpad.data.model.Tile
import dev.deckpad.domain.AppFilter
import dev.deckpad.domain.AppSearch
import dev.deckpad.domain.Keys
import dev.deckpad.domain.LayoutOps
import dev.deckpad.domain.Links
import dev.deckpad.domain.PendingApps
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PickerTest {
    private val apps = listOf(
        AppEntry("1", "Visual Studio Code", "Microsoft", used = 50, fav = true),
        AppEntry("2", "Spotify", "Spotify AB", kind = "store", used = 90),
        AppEntry("3", "Google Chrome", "Google LLC"),
        AppEntry("4", "Élan Notes"),
        AppEntry("5", "7-Zip File Manager"),
        AppEntry("6", "Counter-Strike 2", "Valve", game = true),
    )

    private fun find(q: String, f: AppFilter = AppFilter.All) = AppSearch.find(apps, q, f).map { it.name }

    @Test
    fun searchForgivesShortcutsAccentsAndTypos() {
        assertEquals("Visual Studio Code", find("vsc").first())
        assertEquals("Visual Studio Code", find("code").first())
        assertEquals("Google Chrome", find("chr").first())
        assertEquals("Google Chrome", find("chrmoe").first())
        assertEquals("Spotify", find("spotfy").first())
        assertEquals("Élan Notes", find("elan").first())
        assertEquals("Counter-Strike 2", find("counterstrike").first())
        assertEquals("Counter-Strike 2", find("valve").first())
        assertTrue(find("photoshop").isEmpty())
    }

    @Test
    fun filtersAndOrder() {
        assertEquals(listOf("Spotify", "Visual Studio Code"), find("", AppFilter.Recent))
        assertEquals(listOf("Spotify"), find("", AppFilter.Store))
        assertEquals(listOf("Visual Studio Code"), find("", AppFilter.Favorites))
        assertEquals(listOf("Counter-Strike 2"), find("", AppFilter.Games))
        val all = find("")
        assertEquals("Counter-Strike 2", all.first())
        assertEquals("7-Zip File Manager", all.last())
        // Each letter must be one block, or the A-Z headings would repeat (and crash the list).
        val letters = all.map(AppSearch::letter)
        assertEquals(letters.distinct().size, letters.zipWithNext().count { (a, b) -> a != b } + 1)
    }

    @Test
    fun links() {
        assertEquals("https://github.com", Links.parse(" github.com "))
        assertEquals("https://localhost:3000/x", Links.parse("localhost:3000/x"))
        assertEquals("http://192.168.1.5:8123", Links.parse("http://192.168.1.5:8123"))
        assertEquals("spotify:", Links.parse("spotify:"))
        assertNull(Links.parse("git"))
        assertNull(Links.parse("https://"))
        assertNull(Links.parse("javascript:alert(1)"))
        assertNull(Links.parse("two words.com"))
        assertEquals("github.com", Links.shortName("https://www.github.com/a?b"))
    }

    @Test
    fun keys() {
        assertEquals(listOf("ctrl", "shift", "m"), Keys.ordered(listOf("M", "lshift", "Control")))
        assertEquals("Ctrl + Page Up", Keys.describe(listOf("pgup", "ctrl")))
        assertEquals(listOf("ctrl", "b"), Keys.toggle(listOf("ctrl", "a"), "b"))
        assertEquals(listOf("a"), Keys.toggle(listOf("ctrl", "a"), "ctrl"))
    }

    @Test
    fun severalAppsFillFreeCells() {
        val page = Page(id = "p", rows = 2, cols = 2, tiles = listOf(Tile(id = "a", row = 0, col = 0, colSpan = 2)))
        assertEquals(2, LayoutOps.freeCells(page))
        val (filled, rest) = LayoutOps.fill(page, List(3) { Tile(id = "n$it", row = 0, col = 0) })
        assertTrue(LayoutOps.isValid(filled))
        assertEquals(3, filled.tiles.size)
        assertEquals(listOf("n2"), rest.map { it.id })
    }

    @Test
    fun appsChosenOfflineAreCompletedLater() {
        val away = PendingApps.tileFor("ab12", "Spotify")
        val multi = buildJsonObject { put("type", "multi"); put("steps", JsonArray(listOf(away.action))) }
        val cfg = DeckConfig(
            revision = 1, activeProfile = "d",
            profiles = listOf(Profile(id = "d", pages = listOf(Page(id = "p", rows = 1, cols = 2, tiles = listOf(
                Tile(id = "a", row = 0, col = 0, icon = away.icon, action = away.action),
                Tile(id = "b", row = 0, col = 1, icon = "mi:star", holdAction = multi),
            ))))),
        )
        assertEquals(listOf("ab12"), PendingApps.find(cfg))
        val real = DeckJson.parseToJsonElement("""{"type":"launch","path":"C:\\s.exe"}""") as JsonObject
        val tiles = PendingApps.resolve(cfg, mapOf("ab12" to Picked("Spotify", "img:x.png", real, "ab12"))).profiles[0].pages[0].tiles
        assertEquals(real, tiles[0].action)
        assertEquals("img:x.png", tiles[0].icon)
        assertEquals("mi:star", tiles[1].icon)
        assertEquals(real, (tiles[1].holdAction!!["steps"] as JsonArray)[0])
        val typed = PendingApps.byHand(away.action, "calc.exe")
        assertFalse(PendingApps.isPending(typed))
        assertEquals(JsonPrimitive("calc.exe"), typed["path"])
    }
}
