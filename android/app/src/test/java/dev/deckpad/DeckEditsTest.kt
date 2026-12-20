package dev.deckpad

import dev.deckpad.data.model.Backdrop
import dev.deckpad.data.model.DashCard
import dev.deckpad.data.model.DeckConfig
import dev.deckpad.data.model.DeckJson
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.Profile
import dev.deckpad.data.model.Tile
import dev.deckpad.domain.DashboardCards
import dev.deckpad.domain.DeckEdits
import dev.deckpad.domain.LayoutOps
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckEditsTest {
    private val a = Tile("a", 0, 0, rowSpan = 1, colSpan = 2, label = "A", pcHotkey = listOf("ctrl", "1"))
    private val b = Tile("b", 1, 0, label = "B")
    private val cfg = DeckConfig(
        activeProfile = "one",
        profiles = listOf(
            Profile("one", "One", listOf(Page("p1", "Main", 2, 3, listOf(a, b)))),
            Profile("two", "Two", listOf(Page("p2", "Other", 1, 1, listOf(Tile("c", 0, 0))))),
        ),
    )

    private fun DeckConfig.tile(id: String) = profiles.flatMap { it.pages }.flatMap { it.tiles }.firstOrNull { it.id == id }

    @Test fun deletedTileComesBackToItsPlace() {
        val gone = DeckEdits.delete("a")(cfg)!!
        assertNull(gone.tile("a"))
        assertEquals(a, DeckEdits.putBack(a, "p1")(gone)!!.tile("a"))
        assertNull(DeckEdits.delete("nobody")(cfg))
    }

    @Test fun deletedTileTakesAFreeCellWhenItsPlaceIsTaken() {
        val gone = DeckEdits.delete("a")(cfg)!!
        val page = gone.profiles[0].pages[0]
        val taken = gone.copy(profiles = listOf(gone.profiles[0].copy(pages = listOf(page.copy(tiles = page.tiles + Tile("x", 0, 0))))))
        val back = DeckEdits.putBack(a, "p1")(taken)!!
        assertTrue(LayoutOps.isValid(back.profiles[0].pages[0]))
        assertEquals(1, back.tile("a")!!.colSpan)
    }

    @Test fun duplicateFindsRoomAndDropsTheShortcut() {
        val next = DeckEdits.duplicate("a", "new")(cfg)!!
        val copy = next.tile("new")!!
        assertEquals(1 to 1, copy.row to copy.col)
        assertEquals(2, copy.colSpan)
        assertNull(copy.pcHotkey)
        assertTrue(LayoutOps.isValid(next.profiles[0].pages[0]))
        assertNull("full page", DeckEdits.duplicate("c", "new")(cfg))
        // Applied again after the PC already has it: nothing doubles.
        assertEquals(next, DeckEdits.duplicate("a", "new")(next))
    }

    @Test fun profilesAreDeletedButNeverTheLast() {
        val next = DeckEdits.deleteProfile("one")(cfg)!!
        assertEquals("two", next.activeProfile)
        assertNull(DeckEdits.deleteProfile("two")(next))
        assertNull(DeckEdits.makeHome("one")(next))
    }

    @Test fun aCopiedProfileHasItsOwnIdsAndFolders() {
        val open = buildJsonObject { put("type", "folder"); put("page", "f") }
        val macro = buildJsonObject { put("type", "multi"); put("steps", JsonArray(listOf(open))) }
        val pages = listOf(Page("m", "Main", tiles = listOf(Tile("t1", 0, 0, action = open), Tile("t2", 0, 1, holdAction = macro))), Page("f", "Folder", folder = true))
        val p = DeckEdits.newProfile(cfg, "One", pages)
        assertEquals("One 2", p.name)
        val folder = p.pages[1].id
        assertNotEquals("f", folder)
        assertEquals(folder, p.pages[0].tiles[0].action!!["page"]!!.jsonPrimitive.content)
        assertEquals(folder, (p.pages[0].tiles[1].holdAction!!["steps"] as JsonArray)[0].jsonObject["page"]!!.jsonPrimitive.content)
        assertTrue(p.pages[0].tiles.none { it.id in setOf("t1", "t2") })
    }

    @Test fun dashboardShowsWhatThePcHas() {
        val have = setOf("cpu.usage", "net.down", "disk.D.usage", "cpu.core.0")
        val auto = DashboardCards.shown(DeckSettings(), have)
        assertEquals(listOf("cpu.usage", "net.down"), auto.map { it.metric })
        assertTrue(DashboardCards.wide(auto[1]))
        assertEquals(setOf("disk.D.usage", "cpu.temp"), DashboardCards.others(auto, have).map { it.metric }.toSet())
        val own = DeckSettings(dashboard = listOf(DashCard("cpu.temp", "gauge")))
        assertEquals(listOf("cpu.temp"), DashboardCards.shown(own, have).map { it.metric })
    }

    @Test fun orderOfCards() {
        assertEquals(listOf(2, 3, 1), DashboardCards.moved(listOf(1, 2, 3), 0, 2))
        assertEquals(listOf(1, 2), DashboardCards.moved(listOf(1, 2), 0, 5))
    }

    @Test fun newSettingsSurviveAndOldDecksLookTheSame() {
        val deck = DeckSettings(
            tileStyle = "glass", glow = true, ripple = true, backdrop = Backdrop("image", image = "img:x.jpg", dim = 0.5f),
            dashboard = listOf(DashCard("cpu.usage", "line", 70f, 90f)),
        )
        assertEquals(deck, DeckJson.decodeFromString(DeckSettings.serializer(), DeckJson.encodeToString(DeckSettings.serializer(), deck)))
        val old = DeckJson.decodeFromString(Tile.serializer(), """{"id":"a","row":0,"col":0}""")
        assertEquals("" to -1, old.style to old.radius)
        assertEquals(JsonPrimitive("flat"), JsonPrimitive(DeckJson.decodeFromString(DeckSettings.serializer(), "{}").tileStyle))
    }
}
