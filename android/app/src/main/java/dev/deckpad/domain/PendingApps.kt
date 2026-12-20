package dev.deckpad.domain

import dev.deckpad.data.library.Picked
import dev.deckpad.data.model.DeckConfig
import dev.deckpad.data.model.Tile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Apps chosen while the PC is away. Only the PC knows how to start an app, so the action holds the app's id until
 * the deck is saved, when the PC can be asked.
 */
object PendingApps {
    private const val KEY = "pendingApp"
    const val ICON = "mi:apps"

    fun tileFor(id: String, name: String) = Picked(
        label = name, icon = ICON, id = id,
        action = buildJsonObject { put("type", "launch"); put("path", ""); put("name", name); put(KEY, id) },
    )

    /** Keeps the app's name with the action, so the editor can show it instead of a path. */
    fun named(action: JsonObject, name: String) = JsonObject(action + ("name" to JsonPrimitive(name)))

    /** The path was typed: it is no longer the picked app. */
    fun byHand(action: JsonObject, path: String) = JsonObject(action - KEY - "name" + ("path" to JsonPrimitive(path)))

    fun isPending(action: JsonObject): Boolean = KEY in action

    private fun ids(e: JsonElement?): List<String> = when (e) {
        is JsonObject -> listOfNotNull((e[KEY] as? JsonPrimitive)?.contentOrNull) + e.values.flatMap(::ids)
        is JsonArray -> e.flatMap(::ids)
        else -> emptyList()
    }

    fun find(cfg: DeckConfig): List<String> = tiles(cfg)
        .flatMap { ids(it.action) + ids(it.holdAction) + ids(it.doubleAction) }.distinct()

    private fun tiles(cfg: DeckConfig): List<Tile> = cfg.profiles.flatMap { p -> p.pages.flatMap { it.tiles } }

    private fun fill(e: JsonElement, found: Map<String, Picked>): JsonElement = when (e) {
        is JsonObject -> found[(e[KEY] as? JsonPrimitive)?.contentOrNull]?.action
            ?: JsonObject(e.mapValues { fill(it.value, found) })
        is JsonArray -> JsonArray(e.map { fill(it, found) })
        else -> e
    }

    /** Replaces the ids by the real actions. Ids that aren't in [found] stay. */
    fun resolve(cfg: DeckConfig, found: Map<String, Picked>): DeckConfig {
        fun JsonObject?.filled() = this?.let { fill(it, found) as JsonObject }
        return cfg.copy(profiles = cfg.profiles.map { p ->
            p.copy(pages = p.pages.map { page ->
                page.copy(tiles = page.tiles.map { t ->
                    val own = found[(t.action?.get(KEY) as? JsonPrimitive)?.contentOrNull]
                    t.copy(
                        action = t.action.filled(), holdAction = t.holdAction.filled(), doubleAction = t.doubleAction.filled(),
                        icon = if (own != null && t.icon == ICON) own.icon else t.icon,
                    )
                })
            })
        })
    }
}
