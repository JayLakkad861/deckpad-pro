package dev.deckpad.domain

/** Key names as the PC knows them (pc/deckpad/platform/windows/keys.py), grouped for the key picker. */
object Keys {
    val MODIFIERS = listOf("ctrl", "shift", "alt", "win")

    val GROUPS: List<Pair<String, List<String>>> = listOf(
        "Hold" to MODIFIERS,
        "Letters" to ('a'..'z').map { it.toString() },
        "Numbers" to ('0'..'9').map { it.toString() },
        "Function keys" to (1..24).map { "f$it" },
        "Editing and moving" to listOf("enter", "esc", "tab", "space", "backspace", "delete", "insert", "up", "down", "left",
            "right", "home", "end", "pageup", "pagedown", "printscreen", "pause", "capslock", "menu"),
        "Symbols" to listOf(";", "=", ",", "-", ".", "/", "`", "[", "\\", "]", "'"),
        "Number pad" to (0..9).map { "num$it" } + listOf("add", "subtract", "multiply", "divide", "decimal", "numlock"),
        "Sound and media" to listOf("media_play_pause", "media_next", "media_prev", "media_stop", "volume_up", "volume_down",
            "volume_mute"),
    )

    /** Other spellings the PC accepts. */
    private val SAME = mapOf("control" to "ctrl", "lctrl" to "ctrl", "rctrl" to "ctrl", "lshift" to "shift", "rshift" to "shift",
        "lalt" to "alt", "ralt" to "alt", "lwin" to "win", "rwin" to "win", "return" to "enter", "escape" to "esc",
        "pgup" to "pageup", "pgdn" to "pagedown", "prtsc" to "printscreen", "del" to "delete", "apps" to "menu")

    private val NAMES = mapOf("pageup" to "Page Up", "pagedown" to "Page Down", "printscreen" to "Print Screen",
        "capslock" to "Caps Lock", "up" to "↑", "down" to "↓", "left" to "←", "right" to "→", "add" to "Num +",
        "subtract" to "Num −", "multiply" to "Num ×", "divide" to "Num ÷", "decimal" to "Num .", "numlock" to "Num Lock",
        "media_play_pause" to "Play / Pause", "media_next" to "Next track", "media_prev" to "Previous track",
        "media_stop" to "Stop", "volume_up" to "Volume up", "volume_down" to "Volume down", "volume_mute" to "Mute")

    fun label(key: String): String = NAMES[key]
        ?: if (key.startsWith("num") && key.length == 4) "Num ${key.last()}" else key.replaceFirstChar { it.uppercase() }

    fun describe(keys: List<String>): String = ordered(keys).joinToString(" + ", transform = ::label)

    fun ordered(keys: List<String>): List<String> {
        val k = keys.map { it.trim().lowercase() }.map { SAME[it] ?: it }.filter { it.isNotEmpty() }.distinct()
        return MODIFIERS.filter { it in k } + k.filterNot { it in MODIFIERS }
    }

    /** Held keys are added or removed; of the others one is enough, so a new one replaces the old one. */
    fun toggle(keys: List<String>, key: String): List<String> = ordered(
        when (key) {
            in keys -> keys - key
            in MODIFIERS -> keys + key
            else -> keys.filter { it in MODIFIERS } + key
        },
    )
}
