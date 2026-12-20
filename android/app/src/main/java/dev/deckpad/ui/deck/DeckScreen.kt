package dev.deckpad.ui.deck

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.PairedPc
import dev.deckpad.data.model.Profile
import dev.deckpad.data.model.Tile
import dev.deckpad.data.net.ConnState
import dev.deckpad.domain.DeckNav
import dev.deckpad.domain.TileLooks
import dev.deckpad.ui.DeckViewModel
import dev.deckpad.ui.Link
import dev.deckpad.ui.components.DeckDrawing
import dev.deckpad.ui.components.EmptyState
import dev.deckpad.ui.components.SkeletonTiles
import dev.deckpad.ui.components.screenInsets
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.LocalDeckColors
import dev.deckpad.ui.theme.Motion
import dev.deckpad.ui.theme.Space

/** Where the layout editor should open: on a page, with a tile's settings open, or with a tile picked up for moving. */
data class EditRequest(val pageId: String? = null, val tileId: String? = null, val move: Boolean = false)

@Composable
fun DeckScreen(vm: DeckViewModel, pc: PairedPc, onMenu: () -> Unit, onConnection: () -> Unit, onEdit: (EditRequest) -> Unit, guarded: (() -> Unit) -> Unit) {
    val config by vm.config.collectAsStateWithLifecycle()
    val conn by vm.connState.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val errorTiles by vm.errorTiles.collectAsStateWithLifecycle()
    val tileStates by vm.tileStates.collectAsStateWithLifecycle()
    val shownProfileId by vm.shownProfileId.collectAsStateWithLifecycle()
    val autoProfile by vm.autoProfile.collectAsStateWithLifecycle()
    val openFolder by vm.openFolder.collectAsStateWithLifecycle()
    var confirmTile by remember { mutableStateOf<Tile?>(null) }
    var menuTile by remember { mutableStateOf<Tile?>(null) }

    val deck = config?.deck ?: DeckSettings()
    val profile = DeckNav.profile(config, shownProfileId)
    val allPages = profile?.pages.orEmpty()
    val pages = DeckNav.swipePages(profile)
    val folder = openFolder?.let { id -> allPages.firstOrNull { it.id == id } }
    val connected = conn is ConnState.Connected
    BackHandler(enabled = folder != null) { vm.closeFolder() }

    // Taps on tiles marked "confirm" ask first; everything else goes straight through.
    val events = remember(vm) {
        TileEvents(
            trigger = { tile, trigger -> if (trigger == "press" && tile.confirm) confirmTile = tile else vm.trigger(tile, trigger) },
            options = { menuTile = it },
        )
    }
    val grid: @Composable (Page, Modifier) -> Unit = { page, modifier ->
        if (page.tiles.isEmpty()) {
            EmptyPage { onEdit(EditRequest(page.id)) }
        } else {
            TileGrid(page, deck.tileSpacing.dp, deck.tileAspect, modifier.padding(horizontal = deck.pagePadding.dp).padding(bottom = deck.pagePadding.dp)) { tile ->
                TileView(
                    tile = tile, deck = deck, connected = connected, haptics = prefs.haptics, error = tile.id in errorTiles,
                    events = events, on = DeckNav.isToggle(tile) && tileStates[tile.id] == true,
                )
            }
        }
    }
    val bar: @Composable (String?) -> Unit = { folderName ->
        TopBar(
            link, deck, ProfileBar(config?.profiles.orEmpty(), profile, autoProfile.id != null && autoProfile.id == profile?.id, vm::pickProfile),
            onMenu, onConnection, folderName, vm::closeFolder,
        )
    }

    Box(Modifier.fillMaxSize()) {
        DeckBackground(deck.backdrop)
        Column(Modifier.fillMaxSize().windowInsetsPadding(screenInsets)) {
            when {
                config == null || pages.isEmpty() -> {
                    bar(null)
                    Waiting(link, pc.name, empty = config != null, modifier = Modifier.weight(1f))
                }
                folder != null -> {
                    LiveVitals(folder)
                    bar(folder.name.ifEmpty { "Folder" })
                    key(folder.id) { grid(folder, Modifier.weight(1f).fillMaxWidth().arriving(0.92f)) }
                }
                else -> key(profile?.id) { // a new profile starts on its first page
                    val pageCount by rememberUpdatedState(pages.size)
                    val pager = rememberPagerState(pageCount = { pageCount })
                    LiveVitals(pages, pager)
                    bar(null)
                    HorizontalPager(
                        state = pager, key = { i -> pages.getOrNull(i)?.id ?: i }, modifier = Modifier.weight(1f).fillMaxWidth().arriving(),
                        beyondViewportPageCount = 1, // the next page is ready before the finger moves
                    ) { i -> pages.getOrNull(i)?.let { grid(it, Modifier.fillMaxSize()) } }
                    if (pages.size > 1) PageDots(pages, pager, inkOn(deck))
                }
            }
        }
        QuickActions(menuTile, deck, onDismiss = { menuTile = null }, onAction = { tile, action ->
            menuTile = null
            val page = allPages.firstOrNull { p -> p.tiles.any { it.id == tile.id } }?.id
            when (action) {
                QuickAction.EDIT -> onEdit(EditRequest(page, tile.id))
                QuickAction.MOVE -> onEdit(EditRequest(page, tile.id, move = true))
                QuickAction.DUPLICATE -> guarded { vm.duplicateTile(tile) }
                QuickAction.DELETE -> guarded { vm.deleteTile(tile) }
            }
        })
    }

    confirmTile?.let { tile ->
        AlertDialog(
            onDismissRequest = { confirmTile = null },
            title = { Text(tile.label.ifEmpty { "Run this action?" }) },
            text = { Text("Are you sure? This runs on ${pc.name}.") },
            confirmButton = {
                Button(onClick = {
                    confirmTile = null
                    vm.trigger(tile, "press")
                }) { Text("Run") }
            },
            dismissButton = { TextButton(onClick = { confirmTile = null }) { Text("Cancel") } },
        )
    }
}

/** The text colour for what stands directly on the deck's background. */
@Composable
fun inkOn(deck: DeckSettings): Color {
    val text = LocalDeckColors.current.text
    val back = backdropColor(deck.backdrop)
    return when {
        TileLooks.contrast(text, back) >= 4.5f -> text
        TileLooks.contrast(Color.White, back) >= TileLooks.contrast(Color.Black, back) -> Color.White
        else -> Color.Black
    }
}

@Composable
private fun EmptyPage(onAdd: () -> Unit) {
    EmptyState(
        drawing = { DeckDrawing(Modifier.size(150.dp, 84.dp), empty = true) }, title = "Nothing here yet",
        text = "Add apps, websites, shortcuts or live PC data.", action = "Add your first tile", onAction = onAdd,
    )
}

/** Nothing received from the PC yet: outlines of tiles, and after a while what to check. */
@Composable
private fun Waiting(link: Link, pcName: String, empty: Boolean, modifier: Modifier) {
    Box(modifier.fillMaxWidth()) {
        when {
            empty -> EmptyState(drawing = { DeckDrawing(Modifier.size(150.dp, 84.dp), empty = true) }, title = "The deck is empty",
                text = "Choose Profiles in the menu and add a starter deck.")
            link == Link.OFFLINE -> EmptyState(drawing = { DeckDrawing(Modifier.size(150.dp, 84.dp), empty = true) }, title = "$pcName can't be reached",
                text = "Start DeckPad Pro on the PC. With USB, check the cable and that USB debugging is on. With Wi-Fi, both must be in the same network. The phone keeps trying.")
            else -> SkeletonTiles("Waiting for $pcName")
        }
    }
}

/** Reads the current page down here, so turning a page does not redraw the whole screen. */
@Composable
private fun LiveVitals(pages: List<Page>, pager: PagerState) = LiveVitals(pages.getOrNull(pager.currentPage) ?: pages.first())

/** Asks the PC for live vitals only while the page on screen shows some. */
@Composable
private fun LiveVitals(page: Page) {
    val vitals = LocalVitals.current
    val liveTiles = page.tiles.any { it.widget != null }
    DisposableEffect(vitals, liveTiles) {
        vitals?.want("deck", liveTiles)
        onDispose { vitals?.want("deck", false) }
    }
}

private class ProfileBar(
    val profiles: List<Profile>,
    val current: Profile?,
    /** The current profile was chosen by the app in front on the PC. */
    val auto: Boolean,
    val onPick: (String) -> Unit,
)

@Composable
private fun TopBar(
    link: Link, deck: DeckSettings, profiles: ProfileBar, onMenu: () -> Unit, onConnection: () -> Unit, folder: String?, onBack: () -> Unit,
) {
    val ink = inkOn(deck)
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        if (folder != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close folder", tint = ink) }
            Text(folder, color = ink, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            LinkChip(link, ink, onConnection)
        }
        Spacer(Modifier.weight(1f))
        ProfileChip(profiles, ink)
        IconButton(onClick = onMenu) { Icon(Icons.Filled.Menu, "Menu", tint = ink) }
    }
}

/** The connection: a dot and a word, so it doesn't depend on seeing colours. */
@Composable
fun LinkChip(link: Link, ink: Color, onClick: () -> Unit) {
    val c = Deck.colors
    val dot by animateColorAsState(
        when (link) {
            Link.USB, Link.WIFI -> c.ok
            Link.RECONNECTING -> c.warn
            Link.OFFLINE -> c.textMuted
        },
        Motion.small(), label = "link",
    )
    Row(
        Modifier.clip(CircleShape).clickable(onClickLabel = "Connection details", role = Role.Button, onClick = onClick).heightIn(min = 48.dp)
            .padding(horizontal = Space.md).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        Text(link.text, color = ink, style = MaterialTheme.typography.labelLarge)
    }
}

/** The profile's name; tap it to switch when there are several. */
@Composable
private fun ProfileChip(bar: ProfileBar, ink: Color) {
    val current = bar.current ?: return
    if (bar.profiles.size < 2) return
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(CircleShape).clickable(onClickLabel = "Switch profile", role = Role.DropdownList) { open = true }.heightIn(min = 48.dp)
                .padding(start = Space.md, end = Space.xs),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            if (bar.auto) Icon(Icons.Filled.AutoMode, "Chosen by the app in front on the PC", Modifier.size(16.dp), tint = ink)
            Text(current.name.ifEmpty { current.id }, Modifier.widthIn(max = 220.dp), color = ink, style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Filled.ArrowDropDown, null, tint = ink)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            bar.profiles.forEach { p ->
                DropdownMenuItem(
                    text = { Text(p.name.ifEmpty { p.id }) },
                    trailingIcon = if (p.id == current.id) {
                        { Icon(Icons.Filled.Check, "Shown now") }
                    } else null,
                    onClick = {
                        open = false
                        bar.onPick(p.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun PageDots(pages: List<Page>, pager: PagerState, ink: Color) {
    val current = pager.currentPage
    val name = pages.getOrNull(current)?.name.orEmpty()
    Row(
        Modifier.fillMaxWidth().height(14.dp).semantics { contentDescription = "Page ${current + 1} of ${pages.size}: $name" },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(pages.size) { i ->
            Box(Modifier.size(if (i == current) 18.dp else 6.dp, 6.dp).clip(CircleShape).background(ink.copy(alpha = if (i == current) 0.9f else 0.45f)))
        }
    }
}
