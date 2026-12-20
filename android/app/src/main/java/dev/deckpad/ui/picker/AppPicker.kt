package dev.deckpad.ui.picker

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.deckpad.data.library.Answer
import dev.deckpad.data.library.AppEntry
import dev.deckpad.data.library.LibraryRepository
import dev.deckpad.data.library.Picked
import dev.deckpad.domain.AppFilter
import dev.deckpad.domain.AppSearch
import dev.deckpad.ui.components.EmptyState
import dev.deckpad.ui.components.IconOrLetter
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
import kotlin.math.ceil

/** What the grid shows: section headings and apps. */
private sealed interface Cell {
    data class Head(val letter: Char) : Cell
    data class App(val app: AppEntry) : Cell
}

private const val MAX_PICK = 60

/**
 * Chooses one app, or several if [many] allows it ([several] = switched on from the start).
 * [onManual] = "Enter path manually"; null hides it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppPicker(
    many: Boolean,
    several: Boolean = false,
    onManual: (() -> Unit)?,
    onPick: (List<Picked>) -> Unit,
    onDismiss: () -> Unit,
) {
    val deps = LocalPickerDeps.current
    val library = deps.library
    val scope = rememberCoroutineScope()
    val list by library.apps.collectAsState()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(AppFilter.All) }
    var asGrid by remember { mutableStateOf(false) }
    var collecting by remember { mutableStateOf(several) }
    val chosen = remember { mutableStateListOf<String>() }
    var loading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var browse by remember { mutableStateOf(false) }

    LaunchedEffect(deps.connected) {
        if (!deps.connected) return@LaunchedEffect
        loading = true
        error = library.loadApps()?.takeUnless { it.offline }?.message
        loading = false
    }

    fun take(ids: List<String>) {
        if (busy != null || ids.isEmpty()) return
        busy = ids.first()
        error = null
        scope.launch {
            when (val a = library.pickApps(ids)) {
                is Answer.Ok -> onPick(a.value)
                is Answer.Failed -> error = a.message
            }
            busy = null
        }
    }

    fun tap(app: AppEntry) {
        when {
            !collecting -> take(listOf(app.id))
            app.id in chosen -> chosen -= app.id
            chosen.size < MAX_PICK -> chosen += app.id
        }
    }

    if (browse) {
        FilePicker(FileWanted.PROGRAM, onPick = { onPick(listOf(it)) }, onDismiss = { browse = false })
        return
    }

    val shown = remember(list.apps, query, filter) { AppSearch.find(list.apps, query, filter) }
    val sections = query.isBlank() && filter != AppFilter.Recent
    val cells = remember<List<Cell>>(shown, sections) {
        if (!sections) shown.map { Cell.App(it) } else buildList {
            var last: Char? = null
            for (a in shown) {
                val l = AppSearch.letter(a.name)
                if (l != last) add(Cell.Head(l))
                last = l
                add(Cell.App(a))
            }
        }
    }
    val grid = rememberLazyGridState()
    LaunchedEffect(query, filter) { grid.scrollToItem(0) }

    val notice = when {
        error != null -> error
        !deps.connected && list.apps.isNotEmpty() -> "PC offline. Showing the list from ${timeOf(list.scanned)}. " +
            "You can still choose; the tile is completed when you save."
        else -> null
    }
    PickerFrame(
        title = if (collecting) "Choose apps" else "Choose an app", onBack = onDismiss, notice = notice,
        left = {
            SearchField(query, "Search apps") { query = it }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                AppFilter.entries.forEach { f -> SelectChip(f.label, f == filter) { filter = f } }
            }
            if (many) {
                LeftButton(Icons.Filled.Check, if (collecting) "Choose only one" else "Choose several") {
                    collecting = !collecting
                    chosen.clear()
                }
            }
            LeftButton(if (asGrid) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView, if (asGrid) "Show as list" else "Show as grid") { asGrid = !asGrid }
            LeftButton(Icons.Filled.Refresh, if (loading) "Looking for apps…" else "Refresh apps", deps.connected && !loading) {
                scope.launch {
                    loading = true
                    error = library.loadApps(search = true)?.message
                    loading = false
                }
            }
            Text("Can't find it?", style = MaterialTheme.typography.labelMedium, color = Deck.colors.textMuted,
                modifier = Modifier.padding(top = Space.sm))
            LeftButton(Icons.Filled.FolderOpen, "Browse for .exe", deps.connected) { browse = true }
            if (onManual != null) LeftButton(Icons.Filled.Edit, "Enter path manually", onClick = onManual)
        },
        right = {
            Row(Modifier.weight(1f)) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when {
                        list.apps.isEmpty() && loading -> SkeletonRows()
                        list.apps.isEmpty() && !deps.connected -> EmptyState(Icons.Filled.CloudOff, "Not connected to the PC",
                            "Connect once so the phone can get the list of apps. After that it also works offline.")
                        list.apps.isEmpty() -> EmptyState(Icons.Filled.Apps, "No apps yet",
                            "The PC sent no apps. Try Refresh apps, or browse for the program.")
                        shown.isEmpty() -> NothingFound(query, filter) { query = ""; filter = AppFilter.All }
                        else -> AppGrid(library, deps.connected, cells, grid, asGrid, collecting, chosen, busy, ::tap,
                            onLong = { if (many && !collecting) { collecting = true; tap(it) } },
                            onFavorite = { a -> scope.launch { error = library.setFavorite(a.id, !a.fav)?.message } })
                    }
                }
                if (sections && shown.size > 12) LetterRail(cells, grid)
            }
            if (collecting) {
                ConfirmBar(if (chosen.isEmpty()) "Tap the apps you want" else "${chosen.size} selected") {
                    if (chosen.isNotEmpty()) TextButton(onClick = { chosen.clear() }) { Text("Clear") }
                    Button(onClick = { take(chosen.toList()) }, enabled = chosen.isNotEmpty() && busy == null) {
                        Text(if (chosen.size <= 1) "Add tile" else "Add ${chosen.size} tiles")
                    }
                }
            }
        },
    )
}

private fun timeOf(seconds: Long): String {
    val date = Date(seconds * 1000)
    val today = System.currentTimeMillis() - date.time < 12 * 3_600_000L
    return (if (today) DateFormat.getTimeInstance(DateFormat.SHORT) else DateFormat.getDateInstance(DateFormat.MEDIUM)).format(date)
}

@Composable
private fun NothingFound(query: String, filter: AppFilter, onReset: () -> Unit) {
    val (title, text) = when {
        query.isNotBlank() -> "Nothing matches \"${query.trim()}\"" to
            if (filter == AppFilter.All) "Check the spelling, or browse for the program's .exe."
            else "You are only searching in ${filter.label}."
        filter == AppFilter.Favorites -> "No favorites yet" to "Tap the star next to an app to keep it here."
        filter == AppFilter.Games -> "No games found" to
            "Only games that Windows, Steam or Epic know about are listed here. The others are under All."
        else -> "Nothing here" to "No app fits this filter."
    }
    EmptyState(Icons.Filled.SearchOff, title, text, "Show all apps", onReset)
}

@Composable
private fun AppGrid(
    library: LibraryRepository,
    connected: Boolean,
    cells: List<Cell>,
    grid: LazyGridState,
    asGrid: Boolean,
    collecting: Boolean,
    chosen: List<String>,
    busy: String?,
    onTap: (AppEntry) -> Unit,
    onLong: (AppEntry) -> Unit,
    onFavorite: (AppEntry) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (asGrid) 104.dp else if (collecting) 200.dp else 250.dp), state = grid,
        contentPadding = PaddingValues(Space.sm), horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        items(
            cells,
            key = { c -> if (c is Cell.App) c.app.id else "head" + (c as Cell.Head).letter },
            span = { c -> GridItemSpan(if (c is Cell.Head) maxLineSpan else 1) },
            contentType = { c -> c is Cell.Head },
        ) { c ->
            when (c) {
                is Cell.Head -> Text(
                    c.letter.toString(), style = MaterialTheme.typography.titleMedium, color = Deck.colors.accent,
                    modifier = Modifier.padding(start = Space.sm, top = Space.sm).semantics { heading() },
                )
                is Cell.App -> {
                    val icon by produceState(library.cachedIcon(c.app.id), c.app.id, connected) {
                        if (value == null) value = library.icon(c.app.id)
                    }
                    val isChosen = collecting && c.app.id in chosen
                    if (asGrid) AppTile(c.app, icon, isChosen, busy == c.app.id, { onTap(c.app) }, { onLong(c.app) })
                    else AppRow(c.app, icon, isChosen, busy == c.app.id, star = !collecting, { onTap(c.app) }, { onFavorite(c.app) })
                }
            }
        }
    }
}

@Composable
private fun AppRow(
    app: AppEntry, icon: ImageBitmap?, chosen: Boolean, busy: Boolean, star: Boolean, onTap: () -> Unit, onFavorite: () -> Unit,
) {
    PickRow(
        app.name, app.publisher, chosen, onTap,
        icon = { IconOrLetter(icon, app.name, 40.dp, busy) },
        end = {
            if (star) IconButton(onClick = onFavorite) {
                Icon(
                    if (app.fav) Icons.Filled.Star else Icons.Filled.StarBorder,
                    if (app.fav) "Remove ${app.name} from favorites" else "Add ${app.name} to favorites",
                    tint = if (app.fav) Deck.colors.accent else Deck.colors.textMuted,
                )
            }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppTile(app: AppEntry, icon: ImageBitmap?, chosen: Boolean, busy: Boolean, onTap: () -> Unit, onLong: () -> Unit) {
    val c = Deck.colors
    Box(
        Modifier.clip(Radius.medium).background(if (chosen) c.surface3 else Color.Transparent)
            .combinedClickable(role = Role.Button, onClick = onTap, onLongClick = onLong, onLongClickLabel = "Choose several")
            .semantics { selected = chosen },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(Space.sm), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            IconOrLetter(icon, app.name, 48.dp, busy)
            Text(app.name, style = MaterialTheme.typography.labelMedium, color = c.text, maxLines = 2, minLines = 2,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
        if (chosen) Icon(Icons.Filled.Check, null, Modifier.align(Alignment.TopEnd).padding(Space.xs).size(20.dp), tint = c.accent)
    }
}

/** Drag or tap along the letters to jump. Screen readers use the headings in the list instead. */
@Composable
private fun LetterRail(cells: List<Cell>, grid: LazyGridState) {
    val scope = rememberCoroutineScope()
    val heads = remember(cells) { cells.mapIndexedNotNull { i, c -> (c as? Cell.Head)?.let { it.letter to i } } }
    if (heads.isEmpty()) return
    var height by remember { mutableIntStateOf(1) }
    var active by remember { mutableStateOf<Char?>(null) }
    val c = Deck.colors
    // With little height (keyboard open) only every second or third letter is written.
    val step = with(LocalDensity.current) { ceil(heads.size * 15.sp.toPx() / height).toInt().coerceAtLeast(1) }
    Column(
        Modifier.width(48.dp).fillMaxHeight().clearAndSetSemantics { }.onSizeChanged { height = it.height.coerceAtLeast(1) }
            .pointerInput(heads) {
                awaitEachGesture {
                    fun jump(y: Float) {
                        val (letter, index) = heads[(y / size.height * heads.size).toInt().coerceIn(0, heads.lastIndex)]
                        if (letter != active) {
                            active = letter
                            scope.launch { grid.scrollToItem(index) }
                        }
                    }
                    val down = awaitFirstDown()
                    down.consume()
                    jump(down.position.y)
                    do {
                        val e = awaitPointerEvent()
                        e.changes.forEach { it.consume() }
                        e.changes.firstOrNull()?.let { jump(it.position.y) }
                    } while (e.changes.any { it.pressed })
                    active = null
                }
            },
        verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        heads.forEachIndexed { i, (letter, _) ->
            if (i % step == 0) {
                Text(letter.toString(), fontSize = 11.sp, lineHeight = 13.sp, color = if (letter == active) c.accent else c.textMuted)
            }
        }
    }
}
