package dev.deckpad.domain

import dev.deckpad.data.model.DeckConfig
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.Profile
import dev.deckpad.data.model.Tile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A small change to the deck; null = it isn't possible (any more). Can be applied again to a newer config. */
typealias DeckEdit = (DeckConfig) -> DeckConfig?

/** Changes made outside the layout editor: the quick menu, profiles, starter decks. Pure, so unit-tested. */
object DeckEdits {
    private fun DeckConfig.pageOf(tileId: String): Page? =
        profiles.firstNotNullOfOrNull { p -> p.pages.firstOrNull { pg -> pg.tiles.any { it.id == tileId } } }

    private fun DeckConfig.withPage(pageId: String, f: (Page) -> Page?): DeckConfig? {
        var done = false
        val next = profiles.map { p ->
            if (done || p.pages.none { it.id == pageId }) return@map p
            p.copy(pages = p.pages.map { pg -> if (pg.id == pageId) f(pg)?.also { done = true } ?: return null else pg })
        }
        return if (done) copy(profiles = next) else null
    }

    fun delete(tileId: String): DeckEdit = { cfg ->
        cfg.pageOf(tileId)?.let { page -> cfg.withPage(page.id) { LayoutOps.remove(it, tileId) } }
    }

    /** Undo of a delete: the tile goes back to its place, or to a free one if something is there now. */
    fun putBack(tile: Tile, pageId: String): DeckEdit = edit@{ cfg ->
        if (cfg.pageOf(tile.id) != null) return@edit cfg
        cfg.withPage(pageId) { page ->
            LayoutOps.add(page, tile) ?: LayoutOps.findFree(page)?.let { (r, c) ->
                LayoutOps.add(page, tile.copy(row = r, col = c, rowSpan = 1, colSpan = 1))
            }
        }
    }

    fun duplicate(tileId: String, newId: String): DeckEdit = { cfg ->
        if (cfg.pageOf(newId) != null) cfg else cfg.pageOf(tileId)?.let { page -> cfg.withPage(page.id) { copyInto(it, tileId, newId) } }
    }

    private fun copyInto(page: Page, tileId: String, newId: String): Page? {
        val src = page.tiles.first { it.id == tileId }
        val same = LayoutOps.findFree(page, src.rowSpan, src.colSpan)
        val (r, c) = same ?: LayoutOps.findFree(page) ?: return null
        return LayoutOps.add(page, src.copy(
            id = newId, row = r, col = c, rowSpan = if (same != null) src.rowSpan else 1,
            colSpan = if (same != null) src.colSpan else 1, pcHotkey = null, // a shortcut can belong to one tile only
        ))
    }

    fun setGrid(pageId: String, rows: Int, cols: Int): DeckEdit = { cfg -> cfg.withPage(pageId) { LayoutOps.setGrid(it, rows, cols) } }

    fun editProfile(id: String, f: (Profile) -> Profile): DeckEdit = { cfg ->
        if (cfg.profiles.none { it.id == id }) null else cfg.copy(profiles = cfg.profiles.map { if (it.id == id) f(it) else it })
    }

    fun deleteProfile(id: String): DeckEdit = edit@{ cfg ->
        val rest = cfg.profiles.filterNot { it.id == id }
        if (rest.isEmpty()) return@edit null
        cfg.copy(profiles = rest, activeProfile = if (cfg.activeProfile == id) rest.first().id else cfg.activeProfile)
    }

    fun addProfile(profile: Profile): DeckEdit = { cfg -> cfg.copy(profiles = cfg.profiles.filterNot { it.id == profile.id } + profile) }

    fun makeHome(id: String): DeckEdit = { cfg -> if (cfg.profiles.any { it.id == id }) cfg.copy(activeProfile = id) else null }

    /** A starter deck instead of everything there is. Only for a deck that was never changed. */
    fun replaceAll(profile: Profile): DeckEdit = { cfg -> cfg.copy(profiles = listOf(profile), activeProfile = profile.id) }

    private val NESTED = listOf("on", "off")

    /** Points "Open folder" actions at the copies' ids, also inside macros and toggles. */
    private fun relink(action: JsonObject?, pages: Map<String, String>): JsonObject? {
        action ?: return null
        val out = action.toMutableMap<String, JsonElement>()
        if ((action["type"] as? JsonPrimitive)?.contentOrNull == "folder") {
            pages[(action["page"] as? JsonPrimitive)?.contentOrNull]?.let { out["page"] = JsonPrimitive(it) }
        }
        NESTED.forEach { k -> (action[k] as? JsonObject)?.let { out[k] = relink(it, pages)!! } }
        (action["steps"] as? JsonArray)?.let { steps -> out["steps"] = JsonArray(steps.map { s -> if (s is JsonObject) relink(s, pages)!! else s }) }
        return JsonObject(out)
    }

    /** A copy of [pages] as a new profile, with ids nobody else uses. Used for starter decks and for duplicating. */
    fun newProfile(cfg: DeckConfig, name: String, pages: List<Page>, apps: List<String> = emptyList()): Profile {
        val pageIds = LayoutOps.allPageIds(cfg).toMutableSet()
        val tileIds = LayoutOps.allTileIds(cfg).toMutableSet()
        val renamed = pages.associate { p -> p.id to LayoutOps.newId("p", pageIds).also { pageIds += it } }
        val names = cfg.profiles.map { it.name }.toSet()
        val base = name.trim().take(36).ifEmpty { "Profile ${cfg.profiles.size + 1}" }
        val free = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base $it" }.first { it !in names }
        return Profile(
            id = LayoutOps.newId("prof", cfg.profiles.map { it.id }.toSet()), name = free, apps = apps,
            pages = pages.map { p ->
                p.copy(id = renamed.getValue(p.id), tiles = p.tiles.map { t ->
                    t.copy(
                        id = LayoutOps.newId("t", tileIds).also { tileIds += it }, pcHotkey = null,
                        action = relink(t.action, renamed), holdAction = relink(t.holdAction, renamed),
                        doubleAction = relink(t.doubleAction, renamed),
                    )
                })
            },
        )
    }

    fun emptyPage() = Page(id = "p", name = "Main", rows = 3, cols = 5)
}
