package dev.deckpad.ui.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.deckpad.data.library.Answer
import dev.deckpad.data.library.Starter
import dev.deckpad.data.library.Starters
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Profile
import dev.deckpad.domain.DeckEdits
import dev.deckpad.domain.DeckNav
import dev.deckpad.ui.DeckViewModel
import dev.deckpad.ui.components.PickRow
import dev.deckpad.ui.components.SkeletonRows
import dev.deckpad.ui.components.SkeletonTiles
import dev.deckpad.ui.deck.EditRequest
import dev.deckpad.ui.deck.MiniDeck
import dev.deckpad.ui.deck.TileIcon
import dev.deckpad.ui.picker.ConfirmBar
import dev.deckpad.ui.picker.LiveKind
import dev.deckpad.ui.picker.LivePicker
import dev.deckpad.ui.picker.Notice
import dev.deckpad.ui.picker.PickerFrame
import dev.deckpad.ui.shell.ScreenTitle
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Radius
import dev.deckpad.ui.theme.Space

private enum class Ask { RENAME, APPS, DELETE }

@Composable
fun ProfilesScreen(vm: DeckViewModel, onOpen: (Profile) -> Unit, onEdit: (EditRequest) -> Unit, guarded: (() -> Unit) -> Unit) {
    val config by vm.config.collectAsStateWithLifecycle()
    val shown by vm.shownProfileId.collectAsStateWithLifecycle()
    val cfg = config
    var asking by remember { mutableStateOf<Pair<Ask, String>?>(null) }
    var adding by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Profiles") {
            Button(onClick = { guarded { adding = true } }, enabled = cfg != null) {
                Icon(Icons.Filled.Add, null, Modifier.padding(end = Space.xs).size(18.dp))
                Text("New")
            }
        }
        if (cfg == null) {
            SkeletonTiles("Waiting for the PC", rows = 1, cols = 3)
            return@Column
        }
        val current = DeckNav.profile(cfg, shown)?.id
        LazyVerticalGrid(
            GridCells.Adaptive(212.dp), contentPadding = PaddingValues(start = Space.lg, end = Space.lg, bottom = Space.lg),
            horizontalArrangement = Arrangement.spacedBy(Space.md), verticalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            items(cfg.profiles, key = { it.id }) { p ->
                ProfileCard(
                    p, cfg.deck, active = p.id == current, home = p.id == cfg.activeProfile, only = cfg.profiles.size == 1, onOpen = { onOpen(p) },
                    onEdit = {
                        vm.pickProfile(p.id)
                        onEdit(EditRequest(p.pages.firstOrNull()?.id))
                    },
                    onAsk = { what -> guarded { asking = what to p.id } },
                    onHome = { guarded { vm.change(step = DeckEdits.makeHome(p.id)) } },
                    onCopy = { guarded { vm.addProfile("${p.name} copy", p.pages) } },
                )
            }
        }
    }

    val target = cfg?.profiles?.firstOrNull { it.id == asking?.second }
    if (target != null) when (asking?.first) {
        Ask.RENAME -> NameDialog(target.name, onDismiss = { asking = null }) { name ->
            asking = null
            vm.change(step = DeckEdits.editProfile(target.id) { it.copy(name = name) })
        }
        Ask.APPS -> AppsDialog(target, onDismiss = { asking = null }) { apps -> vm.change(step = DeckEdits.editProfile(target.id) { it.copy(apps = apps) }) }
        Ask.DELETE -> AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Delete \"${target.name.ifEmpty { "this profile" }}\"?") },
            text = { Text("Its ${target.pages.sumOf { it.tiles.size }} tiles on ${target.pages.size} ${if (target.pages.size == 1) "page" else "pages"} are deleted. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    asking = null
                    vm.change(step = DeckEdits.deleteProfile(target.id))
                }) { Text("Delete", color = Deck.colors.error) }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } },
        )
        null -> Unit
    }
    if (adding) NewProfile(vm, cfg?.deck ?: DeckSettings(), onBack = { adding = false })
}

@Composable
private fun ProfileCard(
    p: Profile, deck: DeckSettings, active: Boolean, home: Boolean, only: Boolean, onOpen: () -> Unit, onEdit: () -> Unit, onAsk: (Ask) -> Unit,
    onHome: () -> Unit, onCopy: () -> Unit,
) {
    val c = Deck.colors
    val name = p.name.ifEmpty { p.id }
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier.clip(Radius.card).background(c.surface1).border(2.dp, if (active) c.accent else Color.Transparent, Radius.card)
            .clickable(onClickLabel = "Show this profile", onClick = onOpen).padding(Space.sm),
    ) {
        p.pages.firstOrNull()?.let { MiniDeck(it, deck, Modifier.fillMaxWidth().height(92.dp)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = Space.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (home) Icon(Icons.Filled.Star, "Opens first", Modifier.size(16.dp), tint = c.accent)
                    if (active) Icon(Icons.Filled.Check, "Shown now", Modifier.size(16.dp), tint = c.accent)
                }
                Text(
                    if (p.apps.isEmpty()) (if (p.pages.size == 1) "1 page" else "${p.pages.size} pages") else "Opens with ${p.apps.joinToString(", ") { it.removeSuffix(".exe") }}",
                    style = MaterialTheme.typography.labelMedium, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Options for $name", tint = c.text) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    @Composable
                    fun item(text: String, color: Color = c.text, enabled: Boolean = true, run: () -> Unit) = DropdownMenuItem(
                        text = { Text(text, color = if (enabled) color else c.textMuted) }, enabled = enabled, onClick = {
                            menu = false
                            run()
                        },
                    )
                    item("Edit tiles", run = onEdit)
                    item("Rename") { onAsk(Ask.RENAME) }
                    item("Open with PC apps…") { onAsk(Ask.APPS) }
                    item("Open this one first", enabled = !home, run = onHome)
                    item("Duplicate", run = onCopy)
                    item("Delete", c.error, enabled = !only) { onAsk(Ask.DELETE) }
                }
            }
        }
    }
}

@Composable
private fun NameDialog(initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Rename profile") },
        text = { OutlinedTextField(name, { name = it.take(40) }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { Button(onClick = { onDone(name.trim()) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The PC apps that bring a profile up when they are in front. */
@Composable
private fun AppsDialog(profile: Profile, onDismiss: () -> Unit, onChange: (List<String>) -> Unit) {
    var pick by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    fun add(name: String) {
        val clean = name.trim().lowercase()
        if (clean.isNotEmpty() && clean !in profile.apps) onChange(profile.apps + clean)
    }
    if (pick) {
        LivePicker(LiveKind.WINDOW, "", onPick = { add(it.id); pick = false }, onDismiss = { pick = false })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Open with PC apps") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text("The deck switches to \"${profile.name}\" while one of these apps is in front on the PC, and back afterwards.",
                    style = MaterialTheme.typography.bodyMedium)
                profile.apps.forEach { app ->
                    Row(Modifier.fillMaxWidth().clip(Radius.medium).background(Deck.colors.surface2).padding(start = Space.md), verticalAlignment = Alignment.CenterVertically) {
                        Text(app, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        IconButton(onClick = { onChange(profile.apps - app) }) { Icon(Icons.Filled.Close, "Remove $app") }
                    }
                }
                OutlinedButton(onClick = { pick = true }) { Text("Add an open app…") }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    OutlinedTextField(typed, { typed = it.take(80) }, Modifier.weight(1f), singleLine = true, label = { Text("Or type it, e.g. obs64.exe") })
                    TextButton(onClick = { add(typed); typed = "" }, enabled = typed.isNotBlank()) { Text("Add") }
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Done") } },
    )
}

/** Empty, or one of the PC's starter decks, with a look at what it contains. */
@Composable
private fun NewProfile(vm: DeckViewModel, deck: DeckSettings, onBack: () -> Unit) {
    var answer by remember { mutableStateOf<Answer<Starters>?>(null) }
    var chosen by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { answer = vm.starters() }
    val starters = (answer as? Answer.Ok)?.value?.templates.orEmpty()
    val starter = starters.firstOrNull { it.id == chosen }
    PickerFrame(
        "New profile", onBack, notice = (answer as? Answer.Failed)?.let { "Starter decks: ${it.message}" },
        left = {
            PickRow("Empty", "3 rows, 5 columns", chosen.isEmpty(), { chosen = "" }, icon = { StarterIcon("add") })
            if (answer == null) SkeletonRows(3)
            StarterRows(starters, chosen) { chosen = it }
        },
        right = {
            val page = starter?.pages?.firstOrNull() ?: DeckEdits.emptyPage()
            MiniDeck(page, deck, Modifier.weight(1f).fillMaxWidth().padding(Space.lg))
            starter?.note?.takeIf { it.isNotEmpty() }?.let { Notice(it, Modifier.padding(horizontal = Space.lg).padding(bottom = Space.sm)) }
            ConfirmBar("") {
                OutlinedTextField(name, { name = it.take(40) }, singleLine = true, label = { Text("Name") }, placeholder = { Text(starter?.name ?: "New profile") })
                Button(onClick = { if (vm.addProfile(name.ifBlank { starter?.name ?: "New profile" }, starter?.pages ?: listOf(DeckEdits.emptyPage()))) onBack() }) { Text("Add") }
            }
        },
    )
}

@Composable
fun StarterRows(starters: List<Starter>, chosen: String, onChoose: (String) -> Unit) {
    starters.forEach { s -> PickRow(s.name, s.about, s.id == chosen, { onChoose(s.id) }, icon = { StarterIcon(s.icon) }, detailLines = 2) }
}

@Composable
fun StarterIcon(name: String) {
    Box(Modifier.size(40.dp).clip(Radius.small).background(Deck.colors.surface3), contentAlignment = Alignment.Center) {
        TileIcon("mi:$name", 24.dp, Deck.colors.accent)
    }
}
