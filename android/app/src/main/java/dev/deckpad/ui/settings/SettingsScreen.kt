package dev.deckpad.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.PairedPc
import dev.deckpad.data.net.ConnState
import dev.deckpad.data.net.prettyFingerprint
import dev.deckpad.domain.DeckEdits
import dev.deckpad.domain.DeckNav
import dev.deckpad.ui.DeckViewModel
import dev.deckpad.ui.components.EmptyState
import dev.deckpad.ui.deck.MiniDeck
import dev.deckpad.ui.editor.ChoiceChips
import dev.deckpad.ui.editor.SwitchRow
import dev.deckpad.ui.shell.ScreenTitle
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Space

enum class SettingsTab(val label: String) { THEME("Theme"), DECK("Deck"), PHONE("Phone"), PC("PC") }

/** Changes are saved by themselves; the small deck on the left shows them at once. */
@Composable
fun SettingsScreen(vm: DeckViewModel, pc: PairedPc, tab: SettingsTab, onTab: (SettingsTab) -> Unit, guarded: (() -> Unit) -> Unit) {
    val config by vm.config.collectAsStateWithLifecycle()
    val conn by vm.connState.collectAsStateWithLifecycle()
    val shown by vm.shownProfileId.collectAsStateWithLifecycle()
    val deck = config?.deck ?: DeckSettings()
    val pages = DeckNav.profile(config, shown)?.pages.orEmpty()
    var pageId by rememberSaveable { mutableStateOf<String?>(null) }
    val page = pages.firstOrNull { it.id == pageId } ?: pages.firstOrNull()
    // Read again after unlocking.
    var round by remember { mutableStateOf(0) }
    val locked = remember(round, tab) { vm.locked }

    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.width(256.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            ScreenTitle("Settings", inset = 0.dp)
            if (page != null) MiniDeck(page, deck, Modifier.fillMaxWidth().height(112.dp), moving = true)
            ChoiceChips(SettingsTab.entries.map { it to it.label }, tab, onSelect = onTab)
        }
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = Space.xl).padding(bottom = Space.xl, top = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            when {
                tab == SettingsTab.PHONE -> PhoneSettings(vm)
                tab == SettingsTab.PC -> PcSettings(vm, pc, conn)
                conn !is ConnState.Connected || page == null -> EmptyState(Icons.Filled.CloudOff, "Not connected to the PC",
                    "The look belongs to the deck, and the deck is kept on the PC. Connect to change it.")
                locked -> EmptyState(Icons.Filled.Lock, "Editing is locked", "Enter the PIN to change how the deck looks.", "Unlock") { guarded { round++ } }
                else -> {
                    val edits = remember(vm, page.id) {
                        StyleEdits(
                            deck = { _, f -> vm.change { it.copy(deck = f(it.deck)) } },
                            grid = { r, c -> vm.change("Some tiles would not fit. Move or shrink them first.", DeckEdits.setGrid(page.id, r, c)) },
                            upload = vm::uploadBackground, say = { vm.say(it) },
                        )
                    }
                    if (tab == SettingsTab.THEME) ThemePanel(deck, edits) else {
                        if (pages.size > 1) ChoiceChips(pages.map { it.id to it.name.ifEmpty { "Page" } }, page.id) { pageId = it }
                        LayoutPanel(deck, page, edits)
                    }
                }
            }
        }
    }
}

@Composable
private fun PhoneSettings(vm: DeckViewModel) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val hasPin by vm.hasEditPin.collectAsStateWithLifecycle()
    var settingPin by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    Small("These settings are only for this phone.")
    SwitchRow("Vibrate on press", prefs.haptics, onChange = vm::setHaptics)
    SwitchRow("Keep screen on", prefs.keepScreenOn, onChange = vm::setKeepScreenOn)
    SwitchRow("Full screen", prefs.immersive, "Hides Android's bars. Swipe from the edge to see them.", vm::setImmersive)
    HorizontalDivider()
    Text("Editing PIN", style = MaterialTheme.typography.titleMedium, color = Deck.colors.text)
    Small(if (hasPin) "Changing the deck on this phone needs the PIN." else "Without a PIN, anyone holding this phone can change the deck.")
    OutlinedButton(onClick = { if (hasPin) removing = true else settingPin = true }) { Text(if (hasPin) "Remove PIN" else "Set a PIN") }
    if (settingPin) {
        PinDialog("Set editing PIN", "It is asked before the deck can be changed on this phone.", null, onDismiss = { settingPin = false }, onSubmit = {
            vm.setEditPin(it)
            settingPin = false
        })
    }
    if (removing) CheckPin(vm, "Remove PIN", "Enter the current PIN.", onDismiss = { removing = false }) {
        removing = false
        vm.setEditPin(null)
    }
}

@Composable
private fun PcSettings(vm: DeckViewModel, pc: PairedPc, conn: ConnState) {
    var unpairing by remember { mutableStateOf(false) }
    Info("PC", pc.name)
    Info("Connection", when (conn) {
        is ConnState.Connected -> if (conn.host == "127.0.0.1") "Connected with USB" else "Connected with Wi-Fi (${conn.host}:${pc.port})"
        is ConnState.Connecting -> "Connecting to ${if (conn.host == "127.0.0.1") "the USB cable" else conn.host}…"
        is ConnState.Waiting -> "Not connected. The phone keeps trying.\nLast problem: ${conn.reason}"
        is ConnState.Rejected -> conn.reason
        ConnState.Idle -> "Not connected"
    })
    Info("Addresses that are tried", pc.hosts.joinToString(", ") { if (it == "127.0.0.1") "USB" else it })
    Info("The PC's fingerprint", prettyFingerprint(pc.fingerprint))
    Small("It must match the one on the PC's pairing page.")
    HorizontalDivider()
    FlowButtons {
        OutlinedButton(onClick = { vm.setSetupOpen(true) }) { Text("Show the first steps again") }
        TextButton(onClick = { unpairing = true }) { Text("Unpair this phone", color = Deck.colors.error) }
    }
    Spacer(Modifier.height(Space.sm))
    if (unpairing) {
        AlertDialog(
            onDismissRequest = { unpairing = false },
            title = { Text("Unpair from ${pc.name}?") },
            text = { Text("The deck stays on the PC. To connect again you need a new code from the PC.") },
            confirmButton = {
                TextButton(onClick = {
                    unpairing = false
                    vm.unpair()
                }) { Text("Unpair", color = Deck.colors.error) }
            },
            dismissButton = { TextButton(onClick = { unpairing = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Info(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Deck.colors.textMuted)
        Text(value, style = MaterialTheme.typography.bodyLarge, color = Deck.colors.text)
    }
}
