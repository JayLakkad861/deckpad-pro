package dev.deckpad.domain

import dev.deckpad.data.model.DeckConfig
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.Profile
import dev.deckpad.data.model.Tile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Actions the phone carries out itself instead of sending them to the PC. */
sealed interface PhoneAction {
    data class OpenFolder(val pageId: String) : PhoneAction
    data object Back : PhoneAction
    data class SwitchProfile(val profileId: String) : PhoneAction
}

/** Pure navigation rules for the deck screen (unit-tested). */
object DeckNav {
    val PHONE_TYPES = setOf("folder", "back", "profile")

    /** The profile to show: [id] if it exists, else the config's active profile, else the first. */
    fun profile(cfg: DeckConfig?, id: String?): Profile? {
        cfg ?: return null
        return cfg.profiles.firstOrNull { it.id == id } ?: cfg.activeProfileOrFirst()
    }

    /** Pages you can swipe between: all except folders (or all, if every page is a folder). */
    fun swipePages(profile: Profile?): List<Page> {
        val pages = profile?.pages.orEmpty()
        return pages.filterNot { it.folder }.ifEmpty { pages }
    }

    /** The action a gesture runs: the hold / double-tap action when the tile has one, else the tap action. */
    fun actionFor(tile: Tile, trigger: String): JsonObject? = when (trigger) {
        "hold" -> tile.holdAction
        "double" -> tile.doubleAction
        else -> null
    } ?: tile.action

    fun phoneAction(action: JsonObject?): PhoneAction? {
        action ?: return null
        fun str(key: String) = (action[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        return when (str("type")) {
            "folder" -> str("page")?.let { PhoneAction.OpenFolder(it) }
            "back" -> PhoneAction.Back
            "profile" -> str("profile")?.let { PhoneAction.SwitchProfile(it) }
            else -> null
        }
    }

    fun isToggle(tile: Tile) = tile.actionType == "toggle"

    fun hasOnLook(tile: Tile) = tile.onLabel.isNotEmpty() || tile.onIcon.isNotEmpty() || tile.onBg.isNotEmpty()

    /** Whether a tile that is on is filled with the accent: when [face] has no colour and its style has a fill. */
    fun lightsUp(face: Tile, deck: DeckSettings) = face.bg.isBlank() && face.style.ifEmpty { deck.tileStyle } != "outlined"

    /** How a toggle tile looks while on. */
    fun onFace(tile: Tile): Tile = tile.copy(
        label = tile.onLabel.ifEmpty { tile.label },
        icon = tile.onIcon.ifEmpty { tile.icon },
        bg = tile.onBg.ifEmpty { tile.bg },
        bg2 = if (tile.onBg.isNotEmpty()) "" else tile.bg2,
    )

    /**
     * Which profile follows a change of the PC's foreground app: the app's profile when one
     * lists it, else the profile the user picked by hand.
     */
    fun afterAutoChange(autoId: String?, manualId: String?, cfg: DeckConfig?): String? =
        if (autoId != null && cfg?.profiles?.any { it.id == autoId } == true) autoId else manualId
}
