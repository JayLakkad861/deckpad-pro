package dev.deckpad.ui.deck

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.runtime.key
import androidx.compose.ui.text.font.FontWeight
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.Profile
import dev.deckpad.data.model.Tile
import dev.deckpad.domain.DeckNav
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.PairedPc
import dev.deckpad.data.net.ConnState
import dev.deckpad.ui.DeckViewModel
import dev.deckpad.ui.settings.SettingsDialog
import dev.deckpad.ui.theme.DeckColors
import kotlinx.coroutines.flow.collectLatest
import dev.deckpad.ui.theme.LocalDeckColors

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DeckScreen(vm: DeckViewModel, pc: PairedPc, onEdit: (pageIndex: Int) -> Unit) {
    val config by vm.config.collectAsStateWithLifecycle()
    val conn by vm.connState.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val errorTiles by vm.errorTiles.collectAsStateWithLifecycle()
    val tileStates by vm.tileStates.collectAsStateWithLifecycle()
    val shownProfileId by vm.shownProfileId.collectAsStateWithLifecycle()
    val autoProfile by vm.autoProfile.collectAsStateWithLifecycle()
    val openFolder by vm.openFolder.collectAsStateWithLifecycle()
    val colors = LocalDeckColors.current
    val snackbar = remember { SnackbarHostState() }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var confirmTile by remember { mutableStateOf<Tile?>(null) }

    LaunchedEffect(Unit) {
        // The newest message replaces the one on screen, so quick presses don't queue up.
        vm.messages.collectLatest { snackbar.showSnackbar(it) }
    }

    val deck = config?.deck ?: DeckSettings()
    val profile = DeckNav.profile(config, shownProfileId)
    val allPages = profile?.pages.orEmpty()
    val pages = DeckNav.swipePages(profile)
    val folder = openFolder?.let { id -> allPages.firstOrNull { it.id == id } }
    val connected = conn is ConnState.Connected
    val profileBar = ProfileBar(
        profiles = config?.profiles.orEmpty(),
        current = profile,
        auto = autoProfile.id != null && autoProfile.id == profile?.id,
        onPick = vm::pickProfile,
    )

    BackHandler(enabled = folder != null) { vm.closeFolder() }

    // Taps on tiles marked "confirm" ask first; everything else goes straight through.
    val onTrigger: (Tile, String) -> Unit = { tile, trigger ->
        if (trigger == "press" && tile.confirm) confirmTile = tile else vm.trigger(tile, trigger)
    }
    val tileContent: @Composable (Tile) -> Unit = { tile ->
        TileView(
            tile = tile,
            deck = deck,
            connected = connected,
            haptics = prefs.haptics,
            error = tile.id in errorTiles,
            onTrigger = onTrigger,
            on = DeckNav.isToggle(tile) && tileStates[tile.id] == true,
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        if (pages.isEmpty()) {
            Column(Modifier.fillMaxSize()) {
                StatusBar(conn, pc, "", colors, profileBar, onEdit = { onEdit(0) }, onSettings = { showSettings = true })
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        if (connected) "The PC sent an empty deck." else "Waiting for your PC…",
                        color = colors.text.copy(alpha = 0.6f),
                    )
                }
            }
        } else if (folder != null) {
            LiveVitals(folder)
            Column(Modifier.fillMaxSize()) {
                StatusBar(
                    conn, pc, folder.name, colors, profileBar,
                    onEdit = { onEdit(allPages.indexOf(folder).coerceAtLeast(0)) },
                    onSettings = { showSettings = true },
                    onBack = vm::closeFolder,
                )
                TileGrid(
                    page = folder,
                    spacing = deck.tileSpacing.dp,
                    aspect = deck.tileAspect,
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(deck.pagePadding.dp),
                    tileContent = tileContent,
                )
            }
        } else {
            // A new profile starts on its first page.
            key(profile?.id) {
                val pageCount by rememberUpdatedState(pages.size)
                val pagerState = rememberPagerState(pageCount = { pageCount })
                val current = pages.getOrNull(pagerState.currentPage) ?: pages.first()
                LiveVitals(current)

                Column(Modifier.fillMaxSize()) {
                    StatusBar(
                        conn, pc, current.name, colors, profileBar,
                        onEdit = { onEdit(allPages.indexOf(current).coerceAtLeast(0)) },
                        onSettings = { showSettings = true },
                    )
                    HorizontalPager(
                        state = pagerState,
                        key = { idx -> pages.getOrNull(idx)?.id ?: idx },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) { idx ->
                        val page = pages.getOrNull(idx) ?: return@HorizontalPager
                        TileGrid(
                            page = page,
                            spacing = deck.tileSpacing.dp,
                            aspect = deck.tileAspect,
                            modifier = Modifier.fillMaxSize().padding(deck.pagePadding.dp),
                            tileContent = tileContent,
                        )
                    }
                    if (pages.size > 1) PageDots(pages.size, pagerState.currentPage, colors)
                }
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(12.dp))

        (conn as? ConnState.Rejected)?.let { rejected ->
            RejectedOverlay(rejected.reason, onPairAgain = vm::unpair)
        }
    }

    confirmTile?.let { tile ->
        AlertDialog(
            onDismissRequest = { confirmTile = null },
            title = { Text(tile.label.ifEmpty { "Run this action?" }) },
            text = { Text("Are you sure? This runs on ${pc.name}.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmTile = null
                    vm.trigger(tile, "press")
                }) { Text("Run") }
            },
            dismissButton = { TextButton(onClick = { confirmTile = null }) { Text("Cancel") } },
        )
    }

    if (showSettings) {
        SettingsDialog(
            vm = vm, pc = pc, conn = conn, prefs = prefs,
            onEditLayout = {
                showSettings = false
                onEdit(0)
            },
            onDismiss = { showSettings = false },
        )
    }
}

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

/** The profile's name; tap it to switch when there are several. */
@Composable
private fun ProfileChip(bar: ProfileBar, colors: DeckColors) {
    val current = bar.current ?: return
    if (bar.profiles.size < 2) return
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(CircleShape)
                .background(colors.text.copy(alpha = 0.10f))
                .clickable { open = true }
                .padding(horizontal = 10.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (bar.auto) {
                Icon(Icons.Filled.AutoMode, "Picked by the app in front on the PC",
                    tint = colors.accent, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(current.name.ifEmpty { current.id }, color = colors.text.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 1)
            Icon(Icons.Filled.ArrowDropDown, null, tint = colors.text.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            bar.profiles.forEach { p ->
                DropdownMenuItem(
                    text = {
                        Text(
                            p.name.ifEmpty { p.id },
                            fontWeight = if (p.id == current.id) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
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
private fun StatusBar(
    conn: ConnState,
    pc: PairedPc,
    pageName: String,
    colors: DeckColors,
    profileBar: ProfileBar,
    onEdit: () -> Unit,
    onSettings: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val (dot, text) = when (conn) {
        is ConnState.Connected -> Color(0xFF66BB6A) to
            "${conn.server} · ${if (conn.host == "127.0.0.1") "USB" else "Wi-Fi"}"
        is ConnState.Connecting -> Color(0xFFFFB74D) to "Connecting to ${pc.name}…"
        is ConnState.Waiting -> Color(0xFFFFB74D) to "Reconnecting… (${conn.reason})"
        is ConnState.Rejected -> Color(0xFFEF5350) to "Not paired"
        ConnState.Idle -> Color(0xFF9E9E9E) to "Idle"
    }
    val dim = colors.text.copy(alpha = 0.6f)
    Row(
        Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Row(
                Modifier.clip(CircleShape).clickable(onClick = onBack).padding(end = 8.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close folder", tint = colors.text, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(pageName.ifEmpty { "Folder" }, color = colors.text, fontSize = 13.sp, maxLines = 1,
                    fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.weight(1f))
        } else {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(8.dp))
            Text(text, color = dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            ProfileChip(profileBar, colors)
            Spacer(Modifier.width(8.dp))
            Text(pageName, color = dim, fontSize = 12.sp, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Filled.Edit, "Edit layout", tint = dim,
            modifier = Modifier.clip(CircleShape).clickable(onClick = onEdit).padding(5.dp).size(18.dp))
        Icon(Icons.Filled.Settings, "Settings", tint = dim,
            modifier = Modifier.clip(CircleShape).clickable(onClick = onSettings).padding(5.dp).size(18.dp))
    }
}

@Composable
private fun PageDots(count: Int, current: Int, colors: DeckColors) {
    Row(
        Modifier.fillMaxWidth().height(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { i ->
            Box(
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(if (i == current) 8.dp else 6.dp)
                    .clip(CircleShape)
                    .background(colors.text.copy(alpha = if (i == current) 0.85f else 0.3f)),
            )
        }
    }
}

@Composable
private fun RejectedOverlay(reason: String, onPairAgain: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color(0xE6000000)).clickable(enabled = true, onClick = {}),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Text(reason, color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onPairAgain) { Text("Pair again") }
        }
    }
}
