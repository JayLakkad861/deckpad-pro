package dev.deckpad.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.deckpad.data.library.Answer
import dev.deckpad.data.library.Starters
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.net.ConnState
import dev.deckpad.domain.DeckEdits
import dev.deckpad.ui.DeckViewModel
import dev.deckpad.ui.components.screenInsets
import dev.deckpad.ui.components.DeckDrawing
import dev.deckpad.ui.components.PickRow
import dev.deckpad.ui.components.SkeletonRows
import dev.deckpad.ui.components.SkeletonTiles
import dev.deckpad.ui.deck.MiniDeck
import dev.deckpad.ui.editor.ChoiceChips
import dev.deckpad.ui.editor.SectionTitle
import dev.deckpad.ui.picker.Notice
import dev.deckpad.ui.profiles.StarterIcon
import dev.deckpad.ui.profiles.StarterRows
import dev.deckpad.ui.settings.AccentRow
import dev.deckpad.ui.settings.TILE_STYLES
import dev.deckpad.ui.settings.ThemeChips
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Space

/** Left: where you are and a picture. Right: what to do, with the buttons always in sight below it. */
@Composable
private fun Step(
    number: Int, title: String, text: String, picture: @Composable ColumnScope.() -> Unit, buttons: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Deck.colors
    Row(Modifier.fillMaxSize().background(c.bg).windowInsetsPadding(screenInsets)) {
        Column(
            Modifier.width(300.dp).fillMaxHeight().background(c.surface1).verticalScroll(rememberScrollState()).padding(Space.xl),
            verticalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            Row(
                Modifier.semantics(mergeDescendants = true) { contentDescription = "Step $number of 3" },
                horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(3) { i -> Box(Modifier.size(if (i + 1 == number) 24.dp else 8.dp, 8.dp).clip(CircleShape).background(if (i < number) c.accent else c.surface3)) }
                Text("$number of 3", Modifier.padding(start = Space.sm), style = MaterialTheme.typography.labelMedium, color = c.textMuted)
            }
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = c.text)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
            picture()
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.xl, vertical = Space.md),
                verticalArrangement = Arrangement.spacedBy(Space.sm), content = content,
            )
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = Space.xl, vertical = Space.xs),
                horizontalArrangement = Arrangement.spacedBy(Space.sm, Alignment.End), verticalAlignment = Alignment.CenterVertically,
            ) { buttons() }
        }
    }
}

/** Step 1, also shown after unpairing. */
@Composable
fun ConnectStep(vm: DeckViewModel) {
    val c = Deck.colors
    val ui by vm.pairingUi.collectAsStateWithLifecycle()
    val scan = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let(vm::onQrScanned) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var wifi by rememberSaveable { mutableStateOf(false) }
    var host by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf("8765") }
    var code by rememberSaveable { mutableStateOf("") }
    Step(
        1, "Connect to your PC", "Your phone becomes a deck of buttons for the PC.",
        picture = { DeckDrawing(Modifier.fillMaxWidth().height(120.dp), toPc = true) },
        buttons = {
            if (ui.busy) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                Text("Pairing…", color = c.text)
            }
            TextButton(onClick = { manual = !manual }, enabled = !ui.busy) { Text(if (manual) "Scan instead" else "Enter code instead") }
            Button(
                enabled = !ui.busy,
                onClick = {
                    if (manual) vm.pairManually(if (wifi) host else "127.0.0.1", port, code)
                    else scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("Point the camera at the code on the PC")
                        .setBeepEnabled(false).setOrientationLocked(false))
                },
            ) {
                if (!manual) Icon(Icons.Filled.QrCodeScanner, null, Modifier.padding(end = Space.sm).size(20.dp))
                Text(if (manual) "Pair" else "Scan QR code")
            }
        },
    ) {
        ui.error?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = c.error, style = MaterialTheme.typography.bodyLarge) }
        ChoiceChips(listOf(false to "USB cable", true to "Wi-Fi"), wifi) { wifi = it }
        if (manual) {
            if (wifi) {
                OutlinedTextField(host, { host = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("The PC's address, e.g. 192.168.1.20") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) }, Modifier.weight(1f), singleLine = true, label = { Text("6-digit code") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), singleLine = true, label = { Text("Port") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Text("The code and the port are next to the QR code on the PC.", style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
        } else {
            val steps = if (wifi) listOf(
                "Start DeckPad Pro on the PC. In its settings, switch on \"Also accept Wi-Fi\".",
                "Connect the phone to the same network as the PC.",
                "Open \"Pair a phone\" on the PC and scan the code.",
            ) else listOf(
                "On the phone, open Android's Settings, then About phone, and tap the build number 7 times.",
                "In Developer options, switch on USB debugging.",
                "Plug the phone into the PC and choose Allow when the phone asks.",
                "Start DeckPad Pro on the PC, open \"Pair a phone\" and scan the code.",
            )
            steps.forEachIndexed { i, s ->
                Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(c.surface3), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = c.text)
                    }
                    Text(s, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = c.text)
                }
            }
        }
    }
}

/** Steps 2 and 3 after pairing. Every one can be skipped, and nothing is replaced unless the deck was never changed. */
@Composable
fun SetupSteps(vm: DeckViewModel) {
    val config by vm.config.collectAsStateWithLifecycle()
    val conn by vm.connState.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableStateOf(2) }
    var starters by remember { mutableStateOf<Answer<Starters>?>(null) }
    val connected = conn is ConnState.Connected
    LaunchedEffect(connected) { if (connected && starters !is Answer.Ok) starters = vm.starters() }
    BackHandler { if (step == 3) step = 2 }
    val cfg = config
    if (cfg == null) {
        Box(Modifier.fillMaxSize().background(Deck.colors.bg)) { SkeletonTiles("Getting your deck from the PC") }
        return
    }
    val deck = cfg.deck
    val mine = cfg.activeProfileOrFirst()?.pages?.firstOrNull() ?: DeckEdits.emptyPage()
    if (step == 2) {
        fun set(f: (DeckSettings) -> DeckSettings) = vm.change { it.copy(deck = f(it.deck)) }
        Step(
            2, "Choose a look", "You can change all of this later in Settings.",
            picture = { MiniDeck(mine, deck, Modifier.fillMaxWidth().height(130.dp), moving = true) },
            buttons = {
                TextButton(onClick = { vm.setSetupOpen(false) }) { Text("Skip") }
                Button(onClick = { step = 3 }) { Text("Next") }
            },
        ) {
            if (!connected) Notice("Waiting for the PC…")
            SectionTitle("Theme")
            ThemeChips(deck.theme) { t -> set { it.copy(theme = t) } }
            SectionTitle("Accent")
            AccentRow(deck.theme) { t -> set { it.copy(theme = t) } }
            SectionTitle("Tiles")
            ChoiceChips(TILE_STYLES, deck.tileStyle) { s -> set { it.copy(tileStyle = s) } }
        }
        return
    }

    val list = (starters as? Answer.Ok)?.value
    // Nothing preselected that would replace something: "keep" unless the deck is still the one DeckPad came with.
    var choice by rememberSaveable { mutableStateOf("") }
    val chosen = list?.templates?.firstOrNull { it.id == choice }
    Step(
        3, "Choose a starter deck",
        if (list?.changed == false) "It replaces the example deck. Every tile can be changed later." else "It is added as a new profile. Your own tiles stay.",
        picture = {
            MiniDeck(chosen?.pages?.firstOrNull() ?: mine, deck, Modifier.fillMaxWidth().height(130.dp))
            chosen?.note?.takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Deck.colors.warn) }
        },
        buttons = {
            TextButton(onClick = { step = 2 }) { Text("Back") }
            Button(onClick = {
                val ok = chosen == null || vm.addProfile(chosen.name, chosen.pages, replace = list?.changed == false)
                if (ok) {
                    if (chosen != null && list?.changed != false) vm.change { c -> c.profiles.lastOrNull()?.let { c.copy(activeProfile = it.id) } }
                    vm.setSetupOpen(false)
                }
            }) { Text(if (chosen == null) "Keep and finish" else "Use this deck") }
        },
    ) {
        PickRow(if (list?.changed == false) "Keep the example deck" else "Keep mine", "Change nothing", choice.isEmpty(), { choice = "" }, icon = { StarterIcon("grid_view") })
        when (val s = starters) {
            null -> SkeletonRows(4)
            is Answer.Failed -> {
                Notice("The starter decks can't be loaded. ${s.message}")
                Spacer(Modifier.height(Space.xs))
            }
            is Answer.Ok -> StarterRows(s.value.templates, choice) { choice = it }
        }
    }
}
