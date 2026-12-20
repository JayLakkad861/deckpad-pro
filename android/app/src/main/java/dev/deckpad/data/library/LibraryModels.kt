package dev.deckpad.data.library

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** What the PC answers to picker questions. See "Picking apps, files and websites" in docs/protocol.md. */
@Serializable
data class AppEntry(
    val id: String,
    val name: String,
    val publisher: String = "",
    /** desktop | store | portable */
    val kind: String = "desktop",
    val game: Boolean = false,
    /** Last start on the PC in Unix seconds, 0 = unknown. */
    val used: Long = 0,
    val fav: Boolean = false,
)

@Serializable
data class AppList(val version: String = "", val scanned: Long = 0, val apps: List<AppEntry> = emptyList())

/** Something chosen in a picker, ready for a tile. */
@Serializable
data class Picked(val label: String, val icon: String = "", val action: JsonObject, val id: String = "")

@Serializable
data class Place(val name: String, val path: String)

@Serializable
data class FileEntry(
    val name: String,
    val path: String,
    val dir: Boolean = false,
    val size: Long = 0,
    /** Unix seconds */
    val modified: Long = 0,
)

/** Where browsing starts. */
@Serializable
data class FileStart(
    val places: List<Place> = emptyList(),
    val pinned: List<Place> = emptyList(),
    val recent: List<FileEntry> = emptyList(),
)

@Serializable
data class Folder(
    val path: String,
    val crumbs: List<Place> = emptyList(),
    val entries: List<FileEntry> = emptyList(),
    val more: Boolean = false,
    val pinned: Boolean = false,
)

@Serializable
data class SiteInfo(val url: String, val label: String = "", val icon: String = "", val reached: Boolean = false)

@Serializable
data class Bookmark(val title: String, val url: String, val folder: String = "", val browser: String = "")

@Serializable
data class SoundOutput(val id: String, val name: String, val default: Boolean = false)

@Serializable
data class OpenWindow(val app: String, val name: String = "", val title: String = "", val png: String? = null)

@Serializable
data class MediaApp(
    val app: String,
    val name: String,
    val title: String = "",
    val playing: Boolean = false,
    val png: String? = null,
)

/** An answer from the PC, or a message that can be shown to the user. */
sealed interface Answer<out T> {
    data class Ok<T>(val value: T) : Answer<T>
    data class Failed(val message: String, val offline: Boolean = false) : Answer<Nothing>
}

inline fun <T, R> Answer<T>.map(f: (T) -> R): Answer<R> = when (this) {
    is Answer.Ok -> Answer.Ok(f(value))
    is Answer.Failed -> this
}

/** A ready-made profile the PC offers. Its ids are replaced when it is added. */
@Serializable
data class Starter(
    val id: String,
    val name: String,
    /** A name from the built-in icon set. */
    val icon: String = "",
    val about: String = "",
    val note: String = "",
    val pages: List<dev.deckpad.data.model.Page> = emptyList(),
)

/** [changed] = the user has made the deck their own, so nothing in it may be replaced. */
@Serializable
data class Starters(val templates: List<Starter> = emptyList(), val changed: Boolean = true)
