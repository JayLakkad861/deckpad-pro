package dev.deckpad.domain

import dev.deckpad.data.library.AppEntry
import java.text.Normalizer
import java.util.Locale

enum class AppFilter(val label: String) {
    All("All"), Recent("Recent"), Favorites("Favorites"), Store("Store"), Desktop("Desktop"), Games("Games")
}

/** Fuzzy search that forgives accents, missing letters, initials ("vsc") and one typo. Runs on the phone. */
object AppSearch {
    private val MARKS = Regex("\\p{M}+")
    private val GAPS = Regex("[^\\p{L}\\p{N}]+")
    private const val MAX_RECENT = 40

    fun fold(s: String): String =
        MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

    /** 0 = no match; higher = better. [query] is already folded and trimmed. */
    fun score(name: String, query: String): Int {
        if (query.isEmpty()) return 1
        val text = fold(name)
        val words = text.split(GAPS).filter { it.isNotEmpty() }
        val squeezed = words.joinToString("")
        val q = query.split(GAPS).filter { it.isNotEmpty() }
        val joined = q.joinToString("")
        if (joined.isEmpty()) return 0
        return when {
            text == query -> 100
            text.startsWith(query) || squeezed.startsWith(joined) -> 90
            q.all { part -> words.any { it.startsWith(part) } } -> 80
            joined.length > 1 && words.joinToString("") { it.take(1) }.startsWith(joined) -> 70
            text.contains(query) || squeezed.contains(joined) -> 60
            joined.length >= 4 && words.any { oneTypo(it.take(joined.length), joined) || oneTypo(it.take(joined.length + 1), joined) } -> 40
            joined.length >= 3 && inOrder(squeezed, joined) -> 20
            else -> 0
        }
    }

    /** All letters of [q] in this order, starting with the first letter of the name and not too far apart. */
    private fun inOrder(text: String, q: String): Boolean {
        if (text.firstOrNull() != q[0]) return false
        var at = 0
        for (c in q) {
            at = text.indexOf(c, at) + 1
            if (at == 0) return false
        }
        return at <= q.length * 4
    }

    /** Equal after changing, adding, leaving out or swapping one letter. */
    private fun oneTypo(a: String, b: String): Boolean {
        val start = a.commonPrefixWith(b).length
        val ra = a.substring(start)
        val rb = b.substring(start)
        return when {
            ra.length == rb.length -> ra.drop(1) == rb.drop(1) ||
                (ra.length >= 2 && ra[0] == rb[1] && ra[1] == rb[0] && ra.drop(2) == rb.drop(2))
            ra.length == rb.length + 1 -> ra.drop(1) == rb
            rb.length == ra.length + 1 -> rb.drop(1) == ra
            else -> false
        }
    }

    fun find(apps: List<AppEntry>, query: String, filter: AppFilter): List<AppEntry> {
        val shown = when (filter) {
            AppFilter.All -> apps
            AppFilter.Recent -> apps.filter { it.used > 0 }.sortedByDescending { it.used }.take(MAX_RECENT)
            AppFilter.Favorites -> apps.filter { it.fav }
            AppFilter.Store -> apps.filter { it.kind == "store" }
            AppFilter.Desktop -> apps.filter { it.kind != "store" }
            AppFilter.Games -> apps.filter { it.game }
        }
        val q = fold(query).trim()
        if (q.isEmpty()) return if (filter == AppFilter.Recent) shown else shown.sortedWith(compareBy({ letter(it.name) == '#' }, { fold(it.name) }))
        return shown.map { it to maxOf(score(it.name, q), if (q.length > 2 && fold(it.publisher).startsWith(q)) 10 else 0) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<AppEntry, Int>> { it.second }.thenByDescending { it.first.fav }.thenBy { it.first.name.length })
            .map { it.first }
    }

    /** The section an app is listed under: 'A'..'Z', or '#' for anything else. */
    fun letter(name: String): Char = fold(name).firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#'
}
