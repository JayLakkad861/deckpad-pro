package dev.deckpad.data.store

import android.util.Log
import dev.deckpad.data.model.DeckConfig
import dev.deckpad.data.model.DeckJson
import java.io.File

/** Last config received from the PC, so the deck draws instantly on start-up, even offline. */
class ConfigCache(dir: File) {
    private val file = File(dir, "deck_config.json")

    fun load(): DeckConfig? = try {
        if (file.exists()) DeckJson.decodeFromString(DeckConfig.serializer(), file.readText()) else null
    } catch (e: Exception) {
        Log.w("ConfigCache", "Cached config unreadable, ignoring", e)
        null
    }

    fun save(config: DeckConfig) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(DeckJson.encodeToString(DeckConfig.serializer(), config))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    fun clear() {
        file.delete()
    }
}
