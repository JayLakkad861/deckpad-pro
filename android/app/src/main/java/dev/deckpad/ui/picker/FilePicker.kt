package dev.deckpad.ui.picker

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.deckpad.data.library.Answer
import dev.deckpad.data.library.FileEntry
import dev.deckpad.data.library.FileStart
import dev.deckpad.data.library.Folder
import dev.deckpad.data.library.Picked
import dev.deckpad.ui.components.EmptyState
import dev.deckpad.ui.components.PickRow
import dev.deckpad.ui.components.SearchField
import dev.deckpad.ui.components.SelectChip
import dev.deckpad.ui.components.SkeletonRows
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Radius
import dev.deckpad.ui.theme.Space
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

enum class FileWanted(val title: String) {
    ANY("File or folder"), PROGRAM("Choose a program")
}

/** Looks through the PC's folders that its settings allow. */
@Composable
fun FilePicker(wanted: FileWanted, onManual: (() -> Unit)? = null, onPick: (Picked) -> Unit, onDismiss: () -> Unit) {
    val deps = LocalPickerDeps.current
    val library = deps.library
    val scope = rememberCoroutineScope()
    val programs = wanted == FileWanted.PROGRAM
    var start by remember { mutableStateOf<FileStart?>(null) }
    // The open folder; null = the list of recent files.
    var path by remember { mutableStateOf<String?>(null) }
    var folder by remember { mutableStateOf<Folder?>(null) }
    var chosen by remember { mutableStateOf<FileEntry?>(null) }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }

    fun open(to: String?) {
        if (to != path) folder = null
        path = to
        chosen = null
        query = ""
        error = null
    }

    LaunchedEffect(deps.connected, round) {
        if (!deps.connected) return@LaunchedEffect
        when (val a = library.fileStart(programs)) {
            is Answer.Ok -> {
                val first = start == null
                start = a.value
                // Programs are looked for in Program Files; anything else starts with the first place.
                val places = a.value.places
                if (first) path = (places.firstOrNull { programs && it.name.startsWith("Program Files") } ?: places.firstOrNull())?.path
            }
            is Answer.Failed -> error = a.message
        }
    }
    LaunchedEffect(path, deps.connected, round) {
        val p = path
        if (p == null || !deps.connected) return@LaunchedEffect
        when (val a = library.folder(p, programs)) {
            is Answer.Ok -> { folder = a.value; error = null }
            is Answer.Failed -> error = a.message
        }
    }

    fun use(target: String) {
        if (busy) return
        busy = true
        scope.launch {
            when (val a = library.pickFile(target)) {
                is Answer.Ok -> onPick(a.value)
                is Answer.Failed -> error = a.message
            }
            busy = false
        }
    }

    val up = folder?.crumbs?.dropLast(1)?.lastOrNull()?.path
    val failed = error != null && deps.connected && (start == null || (path != null && folder == null))
    PickerFrame(
        title = wanted.title,
        onBack = { if (up != null) open(up) else onDismiss() },
        notice = error?.takeUnless { failed },
        left = {
            start?.let { s ->
                s.places.forEach { PlaceButton(it.name, it.path == path) { open(it.path) } }
                if (s.recent.isNotEmpty()) {
                    SelectChip("Recent", path == null, Modifier.fillMaxWidth(), Icons.Filled.History) { open(null) }
                }
                if (s.pinned.isNotEmpty()) {
                    Text("Pinned", style = MaterialTheme.typography.labelMedium, color = Deck.colors.textMuted)
                    s.pinned.forEach { PlaceButton(it.name, it.path == path) { open(it.path) } }
                }
                Text("You choose which folders phones may open on the PC (browse_folders in config.json).",
                    style = MaterialTheme.typography.labelMedium, color = Deck.colors.textMuted)
            }
            if (onManual != null) LeftButton(Icons.Filled.Edit, "Enter path manually", onClick = onManual)
        },
        right = {
            val f = folder
            if (f != null) Breadcrumbs(f, onOpen = ::open) {
                scope.launch {
                    val problem = library.pin(f.path, !f.pinned)
                    if (problem != null) error = problem.message else round++
                }
            }
            val entries = (if (path == null) start?.recent else f?.entries).orEmpty().filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
            val list = rememberLazyListState()
            LaunchedEffect(path) { list.scrollToItem(0) }
            Box(Modifier.weight(1f)) {
                when {
                    !deps.connected -> EmptyState(Icons.Filled.CloudOff, "Not connected to the PC",
                        "The PC's folders can only be shown while it is connected.")
                    failed -> EmptyState(Icons.Filled.ErrorOutline, "Can't open this", error.orEmpty(), "Try again") { error = null; round++ }
                    start?.places?.isEmpty() == true -> EmptyState(Icons.Filled.FolderOpen, "No folders allowed",
                        "Phones may not open any folder on this PC. Allow one in DeckPad's settings there.")
                    start == null || (path != null && f == null) -> SkeletonRows()
                    else -> LazyColumn(state = list, contentPadding = PaddingValues(Space.sm)) {
                        if ((f?.entries?.size ?: 0) > 20) item(key = "search") {
                            SearchField(query, "Search in this folder", Modifier.padding(bottom = Space.sm)) { query = it }
                        }
                        items(entries, key = { it.path }) { e ->
                            FileRow(e, recent = path == null, selected = chosen?.path == e.path) {
                                if (e.dir) open(e.path) else chosen = if (chosen == e) null else e
                            }
                        }
                        val remark = when {
                            entries.isEmpty() && query.isNotBlank() -> "Nothing here matches \"${query.trim()}\"."
                            entries.isEmpty() && programs -> "No programs or folders in here."
                            entries.isEmpty() -> "This folder is empty."
                            f?.more == true -> "Only the first ${f.entries.size} are shown."
                            else -> null
                        }
                        if (remark != null) item(key = "remark") { Text(remark, Modifier.padding(Space.lg), color = Deck.colors.textMuted) }
                    }
                }
            }
            val target = chosen?.path ?: f?.path?.takeUnless { programs }
            if (target != null) {
                ConfirmBar(chosen?.name ?: f?.crumbs?.lastOrNull()?.name.orEmpty()) {
                    if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    Button(onClick = { use(target) }, enabled = !busy) {
                        Text(if (chosen == null) "Use this folder" else if (programs) "Use this program" else "Use this file")
                    }
                }
            }
        },
    )
}

@Composable
private fun PlaceButton(name: String, selected: Boolean, onClick: () -> Unit) {
    SelectChip(name, selected, Modifier.fillMaxWidth(), Icons.Filled.Folder, onClick)
}

@Composable
private fun Breadcrumbs(f: Folder, onOpen: (String) -> Unit, onPin: () -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(f.path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(scroll).padding(start = Space.sm),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            f.crumbs.forEachIndexed { i, c ->
                if (i > 0) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = Deck.colors.textMuted)
                val last = i == f.crumbs.lastIndex
                Box(
                    Modifier.clip(Radius.small).clickable(enabled = !last, onClickLabel = "Open") { onOpen(c.path) }
                        .heightIn(min = 48.dp).padding(horizontal = Space.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(c.name, style = MaterialTheme.typography.labelLarge, color = if (last) Deck.colors.text else Deck.colors.accent)
                }
            }
        }
        IconButton(onClick = onPin) {
            Icon(
                if (f.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                if (f.pinned) "Unpin this folder" else "Pin this folder",
                tint = if (f.pinned) Deck.colors.accent else Deck.colors.textMuted,
            )
        }
    }
}

@Composable
private fun FileRow(e: FileEntry, recent: Boolean, selected: Boolean, onClick: () -> Unit) {
    val detail = when {
        recent -> e.path.substringBeforeLast('\\')
        e.dir -> ""
        else -> sizeText(e.size) + " · " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(e.modified * 1000))
    }
    val icon = when {
        e.dir -> Icons.Filled.Folder
        e.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in PROGRAM_TYPES -> Icons.AutoMirrored.Filled.Launch
        else -> Icons.AutoMirrored.Filled.InsertDriveFile
    }
    PickRow(
        e.name, detail, selected, onClick,
        icon = { Icon(icon, null, Modifier.size(28.dp), tint = if (e.dir) Deck.colors.accent else Deck.colors.textMuted) },
        end = { if (e.dir) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Deck.colors.textMuted) },
    )
}

private val PROGRAM_TYPES = setOf("exe", "lnk", "bat", "cmd", "com", "msc")

fun sizeText(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
    else -> String.format(Locale.getDefault(), "%.1f GB", bytes / (1024.0 * 1024 * 1024))
}
