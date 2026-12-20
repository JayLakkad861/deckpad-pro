package dev.deckpad.domain

import java.util.Locale

/** Web addresses the way people type them. */
object Links {
    private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.\\-]*:(?!\\d)")
    private val HOST = Regex("^(localhost|\\[[0-9a-fA-F:]+]|[^\\s/?#:@.]+(\\.[^\\s/?#:@.]+)+)(:\\d{1,5})?([/?#]\\S*)?$")
    private val BLOCKED = setOf("file", "javascript", "data", "vbscript")

    /** "github.com" becomes "https://github.com"; null = not something that can be opened. */
    fun parse(text: String): String? {
        val t = text.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        val scheme = SCHEME.find(t)?.value?.dropLast(1)?.lowercase(Locale.ROOT)
        return when (scheme) {
            null -> "https://$t".takeIf { HOST.matches(t) }
            in BLOCKED -> null
            "http", "https" -> t.takeIf { HOST.matches(t.substringAfter("://", "")) }
            else -> t
        }
    }

    /** "https://www.github.com/x" -> "github.com" */
    fun shortName(url: String): String {
        if ("://" !in url) return url.substringBefore(':')
        return url.substringAfter("://").takeWhile { it !in "/?#" }.removePrefix("www.").ifEmpty { url.substringBefore(':') }
    }
}
