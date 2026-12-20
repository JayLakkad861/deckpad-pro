package dev.deckpad.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Shared JSON settings: unknown fields are ignored so newer PC versions don't break old phones. */
val DeckJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

// ---- Deck config (mirror of the PC's config.json minus the "server" section) --------------

@Serializable
data class DeckConfig(
    val schema: Int = 1,
    val revision: Int = 0,
    val deck: DeckSettings = DeckSettings(),
    val activeProfile: String = "default",
    val profiles: List<Profile> = emptyList(),
) {
    fun activeProfileOrFirst(): Profile? =
        profiles.firstOrNull { it.id == activeProfile } ?: profiles.firstOrNull()
}

@Serializable
data class DeckSettings(
    val haptics: Boolean = true,
    val clickSound: Boolean = false,
    val keepScreenOn: Boolean = true,
    val fireOnDown: Boolean = false,
    val tileRadius: Int = 16,
    val tileSpacing: Int = 8,
    val pagePadding: Int = 8,
    val iconScale: Float = 0.40f,
    val labelScale: Float = 0.13f,
    /** 0 = tiles stretch to fill the screen; otherwise width / height, e.g. 1.0 = square. */
    val tileAspect: Float = 0f,
    val showLabels: Boolean = true,
    /** flat | glass | neumorphic | outlined */
    val tileStyle: String = "flat",
    /** A soft light around tiles that are switched on. */
    val glow: Boolean = false,
    /** A wave from the finger while pressing. */
    val ripple: Boolean = false,
    val backdrop: Backdrop = Backdrop(),
    /** The Dashboard's cards in order; empty = chosen automatically. */
    val dashboard: List<DashCard> = emptyList(),
    val theme: ThemeSpec = ThemeSpec(),
)

/** What is behind the tiles. */
@Serializable
data class Backdrop(
    /** theme | solid | gradient | image | animated */
    val type: String = "theme",
    /** "" = made from the theme's colours */
    val color: String = "",
    val color2: String = "",
    /** "img:<uploaded picture>" */
    val image: String = "",
    /** How much a picture is darkened (0..0.9), so labels stay readable. */
    val dim: Float = 0.35f,
)

@Serializable
data class DashCard(
    val metric: String,
    /** ring | gauge | line | bar | value */
    val type: String = "ring",
    val warn: Float? = null,
    val crit: Float? = null,
)

@Serializable
data class ThemeSpec(
    /** dark | amoled | light | dynamic (Material You, Android 12+) | custom */
    val mode: String = "amoled",
    /** "" = the theme's own | blue | mint | violet | coral | amber | "#RRGGBB" */
    val accent: String = "",
    val custom: ThemeColors = ThemeColors(),
)

@Serializable
data class ThemeColors(
    val background: String = "#0B1020",
    val tile: String = "#1C2541",
    val text: String = "#FFFFFF",
    val accent: String = "#5BC0BE",
)

@Serializable
data class Profile(
    val id: String,
    val name: String = "",
    val pages: List<Page> = emptyList(),
    /** Apps (exe names like "obs64.exe") that switch the deck to this profile when in front on the PC. */
    val apps: List<String> = emptyList(),
)

@Serializable
data class Page(
    val id: String,
    val name: String = "",
    val rows: Int = 3,
    val cols: Int = 5,
    val tiles: List<Tile> = emptyList(),
    /** A folder page isn't reachable by swiping; a "folder" tile opens it and a back tile returns. */
    val folder: Boolean = false,
)

@Serializable
data class Tile(
    val id: String,
    val row: Int,
    val col: Int,
    val rowSpan: Int = 1,
    val colSpan: Int = 1,
    val label: String = "",
    /** "" (none) | an emoji or short text | "mi:<material icon>" | "img:<uploaded image>" */
    val icon: String = "",
    /** Colours are "#RRGGBB" / "#AARRGGBB"; "" means "use the theme's colour". */
    val bg: String = "",
    /** Optional second colour: the background becomes a top-to-bottom gradient bg -> bg2. */
    val bg2: String = "",
    val fg: String = "",
    val pressedBg: String = "",
    val border: String = "",
    val borderWidth: Int = 0,
    /** Per-tile icon size; null = the deck's iconScale. */
    val iconScale: Float? = null,
    /** bottom | top | hidden | only (label only, no icon) */
    val labelPos: String = "bottom",
    val bold: Boolean = false,
    // The phone never runs actions; the PC does. Kept as raw JSON.
    val action: JsonObject? = null,
    val holdAction: JsonObject? = null,
    /** Runs on a quick double tap. When set, single taps wait ~300 ms to rule out a second tap. */
    val doubleAction: JsonObject? = null,
    /** Ask "Are you sure?" before running the tap action (for shutdown and the like). */
    val confirm: Boolean = false,
    /** Keyboard shortcut on the PC that also presses this tile. Set in the PC window; kept here when saving. */
    val pcHotkey: List<String>? = null,
    /** How a toggle tile looks while it is on; "" = same as off (the tile is then tinted). */
    val onLabel: String = "",
    val onIcon: String = "",
    val onBg: String = "",
    /** When set, the tile shows live PC data (a gauge, bar, graph or number) instead of its icon. */
    val widget: WidgetSpec? = null,
    /** Overrides the deck's tileStyle; "" = the deck's. */
    val style: String = "",
    /** Overrides the deck's corner radius; -1 = the deck's. */
    val radius: Int = -1,
) {
    val actionType: String? get() = action?.get("type")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
}

@Serializable
data class WidgetSpec(
    /** gauge | bar | graph | value */
    val type: String = "gauge",
    /** A metric key the PC reports, e.g. "cpu.usage", "gpu.temp", "net.down". */
    val metric: String = "cpu.usage",
    /** Full-scale value; null = the metric's natural maximum (100 for %), or auto-scale. */
    val max: Float? = null,
    /** At or above these values the widget turns amber / red. */
    val warn: Float? = null,
    val crit: Float? = null,
    /** Normal colour; "" = the theme's accent. */
    val color: String = "",
    /** Seconds of history a graph shows (10..120). */
    val span: Int = 60,
)

// ---- Pairing --------------------------------------------------------------------------------

/** What the PC's pairing QR code contains. */
@Serializable
data class PairingQr(
    val app: String,
    val v: Int,
    val name: String,
    val port: Int,
    val hosts: List<String>,
    val code: String,
    val fp: String,
)

/** A PC this phone is paired with (saved on the phone). */
@Serializable
data class PairedPc(
    val name: String,
    val hosts: List<String>,
    val port: Int,
    val fingerprint: String,
    val token: String,
)

// ---- Protocol messages the phone receives -------------------------------------------------

@Serializable
data class Ack(
    val id: Int? = null,
    val ok: Boolean = false,
    val ms: Double? = null,
    val error: String? = null,
    val value: JsonElement? = null,
) {
    /** Text an action wants shown (plugins return it); other results aren't meant for people. */
    val message: String? get() = (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
}

/** An action a PC plugin adds, with the form to fill in for it. */
@Serializable
data class PluginAction(
    val type: String,
    val label: String,
    val plugin: String = "",
    val hint: String = "",
    val fields: List<PluginField> = emptyList(),
) {
    /** A new action of this type with every field at its default. */
    fun template(): JsonObject = JsonObject(
        mapOf<String, JsonElement>("type" to JsonPrimitive(type)) +
            fields.mapNotNull { f -> f.default?.let { f.key to it } },
    )
}

@Serializable
data class PluginField(
    val key: String,
    val label: String,
    /** text | multiline | number | choice | switch */
    val kind: String = "text",
    val default: JsonElement? = null,
    val hint: String = "",
    val min: Double? = null,
    val max: Double? = null,
    /** For "choice": [value, shown text] pairs. */
    val options: List<List<String>> = emptyList(),
)
