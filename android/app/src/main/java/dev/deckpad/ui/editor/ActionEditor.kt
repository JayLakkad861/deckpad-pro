package dev.deckpad.ui.editor

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.deckpad.data.library.Picked
import dev.deckpad.data.model.DeckJson
import dev.deckpad.data.model.PluginAction
import dev.deckpad.domain.Keys
import dev.deckpad.domain.Links
import dev.deckpad.domain.PendingApps
import dev.deckpad.ui.picker.AppPicker
import dev.deckpad.ui.picker.FilePicker
import dev.deckpad.ui.picker.FileWanted
import dev.deckpad.ui.picker.KeyPicker
import dev.deckpad.ui.picker.LiveKind
import dev.deckpad.ui.picker.LivePicker
import dev.deckpad.ui.picker.WebsitePicker
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Pages and profiles an action can point at (folder / profile actions). id to name. */
data class ActionTargets(
    val folders: List<Pair<String, String>> = emptyList(),
    val profiles: List<Pair<String, String>> = emptyList(),
    val plugins: List<PluginAction> = emptyList(),
)

val LocalActionTargets = staticCompositionLocalOf { ActionTargets() }

private val TYPES = listOf(
    "none" to "Nothing",
    "open_url" to "Website / link",
    "open_path" to "File or folder",
    "launch" to "Launch app",
    "media" to "Media",
    "volume" to "Volume / mic",
    "audio_output" to "Sound output",
    "hotkey" to "Shortcut keys",
    "text" to "Type text",
    "multi" to "Multi-action",
    "toggle" to "Toggle (on/off)",
    "window" to "Window",
    "script" to "Script",
    "system" to "Power / lock",
    "folder" to "Open folder",
    "back" to "Close folder",
    "profile" to "Switch profile",
    "custom" to "Custom JSON",
)

/** Inside a multi-action or toggle: no nesting of those, no phone-side navigation; adds Delay. */
private val NESTED_TYPES = TYPES.filter { it.first !in setOf("none", "multi", "toggle", "folder", "back", "profile") }
    .let { it.take(8) + ("delay" to "Delay") + it.drop(8) }

/** Types that need something from the PC: their chip opens the picker, and nothing changes until something is chosen. */
private val PICKED_TYPES = setOf("launch", "open_path", "open_url", "audio_output", "hotkey")

private val KNOWN = TYPES.map { it.first }.toSet() + "delay" - setOf("none", "custom")

private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull ?: ""
private fun JsonObject.int(key: String, default: Int): Int = (this[key] as? JsonPrimitive)?.intOrNull ?: default
private fun JsonObject.bool(key: String, default: Boolean): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: default
private fun JsonObject.strList(key: String): List<String> =
    (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
private fun JsonObject.objList(key: String): List<JsonObject> = (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

private fun action(type: String, fill: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) =
    buildJsonObject { put("type", type); fill() }

/** A fresh action of [type] with sensible defaults. */
private fun template(type: String, targets: ActionTargets): JsonObject? = when (type) {
    "none" -> null
    "open_url" -> action(type) { put("url", "https://") }
    "open_path", "launch" -> action(type) { put("path", "") }
    "media" -> action(type) { put("op", "play_pause") }
    "volume" -> action(type) { put("op", "up"); put("step", 5) }
    "hotkey" -> action(type) { put("keys", JsonArray(listOf(JsonPrimitive("ctrl"), JsonPrimitive("c")))) }
    "text" -> action(type) { put("text", ""); put("enter", false) }
    "multi" -> action(type) {
        put("steps", JsonArray(listOf(action("hotkey") { put("keys", JsonArray(listOf(JsonPrimitive("ctrl"), JsonPrimitive("c")))) })))
    }
    "delay" -> action(type) { put("ms", 200) }
    "toggle" -> action(type) { put("sense", "mute") }
    "window" -> action(type) { put("op", "focus"); put("app", "") }
    "script" -> action(type) { put("shell", "powershell"); put("code", ""); put("wait", false) }
    "system" -> action(type) { put("op", "lock") }
    "folder" -> action(type) { put("page", targets.folders.firstOrNull()?.first ?: "") }
    "back" -> action(type)
    "profile" -> action(type) { put("profile", targets.profiles.firstOrNull()?.first ?: "") }
    else -> action("open_url") { put("url", "https://") }
}

/** Copy of [obj] with [key] set (or removed when [value] is null). */
private fun JsonObject.with(key: String, value: JsonElement?): JsonObject =
    JsonObject(if (value == null) this - key else this + (key to value))

private fun JsonObject.with(key: String, value: String) = with(key, JsonPrimitive(value))
private fun JsonObject.with(key: String, value: Int) = with(key, JsonPrimitive(value))
private fun JsonObject.with(key: String, value: Boolean) = with(key, JsonPrimitive(value))

/**
 * Edits one action. The phone only builds the JSON; the PC checks and runs it, so any action
 * type the PC knows can be entered as custom JSON. Plugin actions get the form their plugin describes.
 * [nested] = a step inside a multi-action or a toggle's on/off action.
 * [onPicked] = also use the name and icon of what was picked, and allow several apps; without it only the action changes.
 */
@Composable
fun ActionEditor(
    action: JsonObject?,
    nested: Boolean = false,
    onPicked: ((List<Picked>) -> Unit)? = null,
    onChange: (JsonObject?) -> Unit,
) {
    val targets = LocalActionTargets.current
    val type = action?.str("type") ?: ""
    var forceCustom by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<String?>(null) }
    var manual by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(action == null) }
    // Fields keep their own typed text, so they are made anew after something was picked.
    var round by remember { mutableIntStateOf(0) }
    val plugin = targets.plugins.firstOrNull { it.type == type }
    val types = (if (nested) NESTED_TYPES else TYPES)
        .let { it.dropLast(1) + targets.plugins.map { p -> p.type to p.label } + it.takeLast(1) }
    val mode = when {
        action == null -> "none"
        forceCustom || (type !in KNOWN && plugin == null) || types.none { it.first == type } -> "custom"
        else -> type
    }

    fun take(picked: List<Picked>) {
        picking = null
        choosing = false
        forceCustom = false
        manual = false
        round++
        if (onPicked != null) onPicked(picked) else picked.firstOrNull()?.let { onChange(it.action) }
    }

    picking?.let { what ->
        ActionPicker(
            what, action, many = onPicked != null, onPick = ::take,
            onManual = {
                picking = null
                choosing = false
                forceCustom = false
                manual = true
                round++
                if (type != what) onChange(template(what, targets))
            },
            onChange = {
                picking = null
                choosing = false
                round++
                onChange(it)
            },
            onDismiss = { picking = null },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Once chosen, the long list folds away and leaves the room to what the action needs.
        if (!choosing) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(types.firstOrNull { it.first == mode }?.second ?: "Custom JSON", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { choosing = true }) { Text("Other action…") }
            }
        } else ChoiceChips(types, selected = mode) { picked ->
            if (picked !in PICKED_TYPES && picked != "none") choosing = false
            if (picked in PICKED_TYPES) {
                if (picked != mode) picking = picked else choosing = false
                return@ChoiceChips
            }
            forceCustom = picked == "custom"
            manual = false
            if (picked == "custom") {
                if (action == null) onChange(template("custom", targets))
            } else if (picked != mode) {
                onChange(targets.plugins.firstOrNull { it.type == picked }?.template() ?: template(picked, targets))
            }
        }
        if (action == null) {
            Text("This tile does nothing here.", style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        key(mode, round) {
            when (mode) {
                "open_url" -> {
                    ChosenRow(Icons.Filled.Public, Links.shortName(action.str("url")).ifEmpty { "No website yet" }, action.str("url"), "Change") {
                        picking = mode
                    }
                    Manual(manual, "Edit address", { manual = !manual }) {
                        Field("Address (https://…, ms-settings:sound, spotify:)", action.str("url")) { onChange(action.with("url", it)) }
                    }
                }
                "open_path" -> {
                    val path = action.str("path")
                    ChosenRow(Icons.Filled.Folder, baseName(path).ifEmpty { "Nothing chosen yet" }, path, if (path.isEmpty()) "Choose" else "Change") {
                        picking = mode
                    }
                    Manual(manual, "Enter path manually", { manual = !manual }) {
                        Field("File or folder path (%USERPROFILE% etc. allowed)", path) { onChange(action.with("path", it)) }
                    }
                }
                "launch" -> {
                    val path = action.str("path")
                    val pending = PendingApps.isPending(action)
                    ChosenRow(
                        Icons.Filled.Apps, action.str("name").ifEmpty { baseName(path) }.ifEmpty { "No app chosen yet" },
                        if (pending) "Completed when you save" else path, if (path.isEmpty() && !pending) "Choose" else "Change",
                    ) { picking = mode }
                    Manual(manual, "Path and options", { manual = !manual }) {
                    Field("Program (notepad.exe, chrome, C:\\…\\app.exe, .lnk)", path) {
                        onChange(PendingApps.byHand(action, it))
                    }
                    Field("Arguments, one per line", action.strList("args").joinToString("\n"), singleLine = false) { text ->
                        val args = text.split('\n').filter { it.isNotBlank() }
                        onChange(action.with("args", if (args.isEmpty()) null else JsonArray(args.map(::JsonPrimitive))))
                    }
                    Field("Start in folder (optional)", action.str("cwd")) {
                        onChange(action.with("cwd", if (it.isBlank()) null else JsonPrimitive(it)))
                    }
                    }
                }
                "media" -> {
                    ChoiceChips(
                        listOf("play_pause" to "Play/Pause", "next" to "Next", "prev" to "Previous", "stop" to "Stop"),
                        selected = action.str("op"),
                    ) { onChange(action.with("op", it)) }
                    val app = action.str("app")
                    ChosenRow(Icons.Filled.MusicNote, action.str("name").ifEmpty { app }.ifEmpty { "Any media app" },
                        if (app.isEmpty()) "Whatever is playing on the PC" else "Only this app", "Choose app") { picking = mode }
                    if (app.isNotEmpty()) {
                        TextButton(onClick = { onChange(action.with("app", null).with("name", null)) }) { Text("Use any media app") }
                    }
                }
                "volume" -> VolumeEditor(action, onChange)
                "audio_output" -> {
                    ChosenRow(Icons.Filled.Headphones, action.str("name").ifEmpty { "Sound output" },
                        "Sends the PC's sound there", "Change") { picking = mode }
                }
                "hotkey" -> {
                    val chosen = action.strList("keys")
                    ChosenRow(Icons.Filled.Keyboard, Keys.describe(chosen).ifEmpty { "No keys yet" }, "Pressed together",
                        if (chosen.isEmpty()) "Choose" else "Change") { picking = mode }
                    Manual(manual, "Type key names", { manual = !manual }) {
                    Field("Keys joined with +, e.g. ctrl+shift+esc, win+d, alt+f4", action.strList("keys").joinToString("+")) { text ->
                        val keys = text.split('+').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                        onChange(action.with("keys", JsonArray(keys.map(::JsonPrimitive))))
                    }
                    Hint(
                        "Key names: ctrl, shift, alt, win, a–z, 0–9, f1–f24, esc, tab, enter, space, " +
                            "up/down/left/right, home, end, pgup, pgdn, delete, printscreen, media_play_pause…",
                    )
                    }
                }
                "text" -> {
                    Field("Text to type into the app in front", action.str("text"), singleLine = false) {
                        onChange(action.with("text", it))
                    }
                    SwitchRow("Press Enter afterwards", action.bool("enter", false)) { onChange(action.with("enter", it)) }
                    Hint("Any language and emoji work. New lines press Enter.")
                }
                "delay" -> SliderRow("Wait", action.int("ms", 200).toFloat(), 0f..5000f, { "${it.toInt()} ms" }) {
                    onChange(action.with("ms", (it / 50).toInt() * 50))
                }
                "multi" -> MultiEditor(action, onChange)
                "toggle" -> ToggleEditor(action, onChange)
                "window" -> WindowEditor(action, onPick = { picking = mode }, onChange)
                "script" -> ScriptEditor(action, onChange)
                "system" -> SystemEditor(action, onChange)
                "folder" -> if (targets.folders.isEmpty()) {
                    Hint("No folder pages yet. Open a page's settings (the page tab) and switch on \"Folder page\".")
                } else {
                    Text("Opens this page on top of the deck:", style = MaterialTheme.typography.bodySmall)
                    ChoiceChips(targets.folders, selected = action.str("page")) { onChange(action.with("page", it)) }
                }
                "back" -> Hint("Closes the open folder and returns to the deck. Folders also get a back arrow at the top.")
                "profile" -> {
                    Text("Shows this profile:", style = MaterialTheme.typography.bodySmall)
                    ChoiceChips(targets.profiles, selected = action.str("profile")) { onChange(action.with("profile", it)) }
                }
                "custom" -> {
                    if ('.' in type) Hint("\"$type\" comes from a plugin that is off or missing on the PC.")
                    CustomJson(action, onChange)
                }
                else -> if (plugin != null) PluginForm(plugin, action, onChange)
            }
        }
    }
}

/** The picker for an action of type [what]. [action] may still be of another type. */
@Composable
private fun ActionPicker(
    what: String,
    action: JsonObject?,
    many: Boolean,
    onPick: (List<Picked>) -> Unit,
    onManual: () -> Unit,
    onChange: (JsonObject) -> Unit,
    onDismiss: () -> Unit,
) {
    val own = action?.takeIf { it.str("type") == what } ?: JsonObject(emptyMap())
    when (what) {
        "launch" -> AppPicker(many = many, onManual = onManual, onPick = onPick, onDismiss = onDismiss)
        "open_path" -> FilePicker(FileWanted.ANY, onManual = onManual, onPick = { onPick(listOf(it)) }, onDismiss = onDismiss)
        "open_url" -> WebsitePicker(own.str("url"), onPick = { onPick(listOf(it)) }, onDismiss = onDismiss)
        "hotkey" -> KeyPicker(own.strList("keys"), onPick = { onChange(own.with("keys", JsonArray(it.map(::JsonPrimitive)))) }, onDismiss)
        "audio_output" -> LivePicker(LiveKind.SOUND, own.str("device"), onPick = {
            onPick(listOf(Picked(it.name, "mi:headphones", action(what) { put("device", it.id); put("name", it.name) })))
        }, onDismiss = onDismiss)
        "media" -> LivePicker(LiveKind.MEDIA, own.str("app"),
            onPick = { onChange(own.with("app", it.id).with("name", it.name)) }, onDismiss = onDismiss)
        "window" -> LivePicker(LiveKind.WINDOW, own.str("app"), onManual = onManual,
            onPick = { onChange(own.with("app", it.id).with("name", it.name)) }, onDismiss = onDismiss)
    }
}

/** A line that opens the typed form of an action, for people who know exactly what they want. */
@Composable
private fun Manual(open: Boolean, label: String, onToggle: () -> Unit, content: @Composable () -> Unit) {
    TextButton(onClick = onToggle) {
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.size(20.dp))
        Text(if (open) "Hide" else label, Modifier.padding(start = 6.dp))
    }
    if (open) content()
}

private fun baseName(path: String) = path.trimEnd('\\', '/').substringAfterLast('\\').substringAfterLast('/')

/** The form a PC plugin describes for its action. */
@Composable
private fun PluginForm(plugin: PluginAction, action: JsonObject, onChange: (JsonObject?) -> Unit) {
    if (plugin.hint.isNotEmpty()) Hint(plugin.hint)
    plugin.fields.forEach { f ->
        val value = (action[f.key] ?: f.default) as? JsonPrimitive
        when (f.kind) {
            "switch" -> SwitchRow(f.label, value?.booleanOrNull ?: false) { onChange(action.with(f.key, it)) }
            "choice" -> {
                Text(f.label, style = MaterialTheme.typography.bodySmall)
                ChoiceChips(
                    f.options.filter { it.size >= 2 }.map { it[0] to it[1] },
                    selected = value?.contentOrNull ?: "",
                ) { onChange(action.with(f.key, it)) }
            }
            "number" -> {
                var bad by remember { mutableStateOf(false) }
                Field(f.label, value?.contentOrNull ?: "") { text ->
                    val n = text.trim().replace(',', '.').toDoubleOrNull()
                    bad = n == null || (f.min != null && n < f.min) || (f.max != null && n > f.max)
                    if (n != null && !bad) {
                        onChange(action.with(f.key, if (n % 1.0 == 0.0) JsonPrimitive(n.toLong()) else JsonPrimitive(n)))
                    }
                }
                if (bad) {
                    Text("Enter a number" + rangeText(f.min, f.max), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
            else -> Field(f.label, value?.contentOrNull ?: "", singleLine = f.kind != "multiline") {
                onChange(action.with(f.key, it))
            }
        }
        if (f.hint.isNotEmpty()) Hint(f.hint)
    }
    Hint("From the ${plugin.plugin} plugin on the PC.")
}

private fun rangeText(min: Double?, max: Double?): String {
    fun n(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
    return when {
        min != null && max != null -> " from ${n(min)} to ${n(max)}"
        min != null -> " of at least ${n(min)}"
        max != null -> " of at most ${n(max)}"
        else -> ""
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
}

@Composable
private fun VolumeEditor(action: JsonObject, onChange: (JsonObject?) -> Unit) {
    val op = action.str("op")
    ChoiceChips(
        listOf(
            "up" to "Up", "down" to "Down", "set" to "Set to…", "toggle_mute" to "Mute on/off",
            "mute" to "Mute", "unmute" to "Unmute", "mic_toggle_mute" to "Mic on/off",
            "mic_mute" to "Mic mute", "mic_unmute" to "Mic unmute",
        ),
        selected = op,
    ) { picked ->
        var next = action.with("op", picked)
        next = when (picked) {
            "up", "down" -> next.with("value", null).with("step", action.int("step", 5))
            "set" -> next.with("step", null).with("value", action.int("value", 50))
            else -> next.with("step", null).with("value", null)
        }
        onChange(next)
    }
    if (op == "up" || op == "down") {
        SliderRow("Step", action.int("step", 5).toFloat(), 1f..25f, { "${it.toInt()}%" }) {
            onChange(action.with("step", it.toInt()))
        }
    }
    if (op == "set") {
        SliderRow("Volume", action.int("value", 50).toFloat(), 0f..100f, { "${it.toInt()}%" }) {
            onChange(action.with("value", it.toInt()))
        }
    }
}

/** Steps run one after another on the PC. */
@Composable
private fun MultiEditor(action: JsonObject, onChange: (JsonObject?) -> Unit) {
    val steps = action.objList("steps")
    // Stable keys so a step's text fields stay with it when steps move.
    var keys by remember { mutableStateOf(List(steps.size) { it }) }
    var nextKey by remember { mutableStateOf(steps.size) }
    if (keys.size != steps.size) keys = List(steps.size) { it }.also { nextKey = steps.size }

    fun update(newSteps: List<JsonObject>, newKeys: List<Int>) {
        keys = newKeys
        onChange(action.with("steps", JsonArray(newSteps)))
    }

    Hint("Runs each step in order. Add a Delay between steps if an app needs a moment.")
    steps.forEachIndexed { i, step ->
        key(keys.getOrElse(i) { -i - 1 }) {
            Column(
                Modifier.fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Step ${i + 1}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    IconButton(enabled = i > 0, onClick = {
                        update(steps.toMutableList().apply { add(i - 1, removeAt(i)) },
                            keys.toMutableList().apply { add(i - 1, removeAt(i)) })
                    }) { Icon(Icons.Filled.ArrowUpward, "Move up", Modifier.size(18.dp)) }
                    IconButton(enabled = i < steps.size - 1, onClick = {
                        update(steps.toMutableList().apply { add(i + 1, removeAt(i)) },
                            keys.toMutableList().apply { add(i + 1, removeAt(i)) })
                    }) { Icon(Icons.Filled.ArrowDownward, "Move down", Modifier.size(18.dp)) }
                    IconButton(enabled = steps.size > 1, onClick = {
                        update(steps.toMutableList().apply { removeAt(i) }, keys.toMutableList().apply { removeAt(i) })
                    }) { Icon(Icons.Filled.Close, "Remove step", Modifier.size(18.dp)) }
                }
                ActionEditor(step, nested = true) { changed ->
                    val s = changed ?: return@ActionEditor
                    update(steps.toMutableList().also { it[i] = s }, keys)
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = steps.size < 50, onClick = {
            update(steps + action("hotkey") { put("keys", JsonArray(emptyList())) }, keys + nextKey)
            nextKey++
        }) { Text("+ Step") }
        OutlinedButton(enabled = steps.size < 50, onClick = {
            update(steps + action("delay") { put("ms", 200) }, keys + nextKey)
            nextKey++
        }) { Text("+ Delay") }
    }
    SwitchRow("Stop at the first failing step", action.bool("stopOnError", true)) {
        onChange(action.with("stopOnError", if (it) null else JsonPrimitive(false)))
    }
}

/** On/off tile: the PC remembers the state and the tile shows it. */
@Composable
private fun ToggleEditor(action: JsonObject, onChange: (JsonObject?) -> Unit) {
    val sense = action.str("sense")
    Text("Follows", style = MaterialTheme.typography.bodySmall)
    ChoiceChips(
        listOf("mute" to "Speaker mute", "mic_mute" to "Mic mute", "" to "Its own state"),
        selected = sense,
    ) { picked ->
        var next = action.with("sense", if (picked.isEmpty()) null else JsonPrimitive(picked))
        if (picked.isEmpty()) {
            if (next.obj("on") == null) next = next.with("on", action("media") { put("op", "play_pause") })
            if (next.obj("off") == null) next = next.with("off", action("media") { put("op", "play_pause") })
        } else {
            next = next.with("on", null).with("off", null)
        }
        onChange(next)
    }
    if (sense.isNotEmpty()) {
        Hint(
            "The tile shows whether the PC is really muted, even when you mute with the keyboard. " +
                "Style its \"on\" look in the Look tab.",
        )
        return
    }
    Hint("Tapping switches between the two actions. Style the \"on\" look in the Look tab.")
    SectionTitle("When off, a tap does (and turns it on)")
    ActionEditor(action.obj("on"), nested = true) { onChange(action.with("on", it)) }
    SectionTitle("When on, a tap does (and turns it off)")
    ActionEditor(action.obj("off"), nested = true) { onChange(action.with("off", it)) }
}

@Composable
private fun WindowEditor(action: JsonObject, onPick: () -> Unit, onChange: (JsonObject?) -> Unit) {
    val op = action.str("op")
    ChoiceChips(
        listOf(
            "focus" to "Bring to front", "minimize" to "Minimize", "maximize" to "Maximize",
            "toggle_maximize" to "Maximize / restore", "restore" to "Restore", "close" to "Close",
        ),
        selected = op,
    ) { onChange(action.with("op", it)) }
    val app = action.str("app")
    ChosenRow(Icons.Filled.DesktopWindows, action.str("name").ifEmpty { app }.ifEmpty { "The window in front" }, app, "Choose app", onPick)
    Field("App, e.g. spotify.exe (empty = the window in front)", app) {
        onChange(action.with("app", if (it.isBlank()) null else JsonPrimitive(it.trim())).with("name", null))
    }
    if (op == "focus") {
        Field("If it isn't running, start (optional, e.g. spotify)", action.str("launch")) {
            onChange(action.with("launch", if (it.isBlank()) null else JsonPrimitive(it.trim())))
        }
    }
}

@Composable
private fun ScriptEditor(action: JsonObject, onChange: (JsonObject?) -> Unit) {
    val fromFile = action["path"] != null
    val shell = if (fromFile) "file" else action.str("shell").ifEmpty { "powershell" }
    ChoiceChips(
        listOf("powershell" to "PowerShell", "cmd" to "Command prompt", "python" to "Python", "file" to "Script file"),
        selected = shell,
    ) { picked ->
        onChange(
            if (picked == "file") action.with("shell", null).with("code", null).with("path", "")
            else action.with("path", null).with("shell", picked).with("code", action.str("code")),
        )
    }
    key(shell) {
        if (shell == "file") {
            Field("Path to a .ps1, .bat, .cmd or .py file", action.str("path")) { onChange(action.with("path", it)) }
        } else {
            Field(
                when (shell) {
                    "cmd" -> "Commands (each line runs if the one before worked)"
                    "python" -> "Python code"
                    else -> "PowerShell code"
                },
                action.str("code"), singleLine = false,
            ) { onChange(action.with("code", it)) }
        }
    }
    Field("Run in folder (optional)", action.str("cwd")) {
        onChange(action.with("cwd", if (it.isBlank()) null else JsonPrimitive(it)))
    }
    val wait = action.bool("wait", false)
    SwitchRow("Wait for it to finish", wait, hint = "Then a failure shows on the phone with the script's output") {
        onChange(action.with("wait", it))
    }
    if (wait) {
        SliderRow("Give up after", action.int("timeout", 30).toFloat(), 1f..120f, { "${it.toInt()} s" }) {
            onChange(action.with("timeout", it.toInt()))
        }
    }
    Hint("Scripts run hidden, as you, on the PC. Only paired phones can run them.")
}

@Composable
private fun SystemEditor(action: JsonObject, onChange: (JsonObject?) -> Unit) {
    val op = action.str("op")
    ChoiceChips(
        listOf(
            "lock" to "Lock", "display_off" to "Screen off", "sleep" to "Sleep", "hibernate" to "Hibernate",
            "logoff" to "Sign out", "restart" to "Restart", "shutdown" to "Shut down",
            "cancel_shutdown" to "Cancel shutdown",
        ),
        selected = op,
    ) { picked ->
        onChange(action.with("op", picked).let { if (picked == "shutdown" || picked == "restart") it else it.with("delay", null) })
    }
    if (op == "shutdown" || op == "restart") {
        SliderRow("After", action.int("delay", 0).toFloat(), 0f..300f, { "${it.toInt()} s" }) {
            onChange(action.with("delay", (it / 5).toInt() * 5))
        }
        Hint("Windows shows a warning first; a \"Cancel shutdown\" tile stops it.")
    }
    if (op in setOf("shutdown", "restart", "logoff", "sleep", "hibernate")) {
        Hint("Tip: switch on \"Ask before running\" in the tile's Tap action tab.")
    }
}

/**
 * Text field for an action value. The typed text is kept locally, because fields such as
 * "ctrl+" or a half-typed argument list are parsed into a different value than the text;
 * re-deriving the text from the parsed value would delete what was just typed.
 */
@Composable
private fun Field(label: String, value: String, singleLine: Boolean = true, onChange: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onChange(it)
        },
        singleLine = singleLine,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth().then(if (singleLine) Modifier else Modifier.heightIn(min = 90.dp)),
    )
}

@Composable
private fun CustomJson(action: JsonObject, onChange: (JsonObject?) -> Unit) {
    var text by remember { mutableStateOf(DeckJson.encodeToString(JsonObject.serializer(), action)) }
    var error by remember { mutableStateOf<String?>(null) }
    OutlinedTextField(
        value = text,
        onValueChange = { s ->
            text = s
            val parsed = runCatching { DeckJson.parseToJsonElement(s).jsonObject }.getOrNull()
            error = when {
                parsed == null -> "Not valid JSON"
                parsed["type"]?.jsonPrimitive?.contentOrNull.isNullOrBlank() -> "Needs a \"type\""
                else -> null
            }
            if (error == null && parsed != null) onChange(parsed)
        },
        label = { Text("Action JSON") },
        isError = error != null,
        supportingText = { Text(error ?: "Checked by the PC when you save.") },
        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
    )
}

/** Provides folder / profile choices to every action editor below. */
@Composable
fun ProvideActionTargets(targets: ActionTargets, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalActionTargets provides targets, content = content)
}
