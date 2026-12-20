package dev.deckpad.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.deckpad.ui.components.screenInsets
import dev.deckpad.data.library.Answer
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.Tile
import dev.deckpad.domain.DeckNav
import dev.deckpad.domain.TileLooks
import dev.deckpad.ui.deck.DeckBackground
import dev.deckpad.ui.deck.TileFace
import dev.deckpad.ui.deck.TileIcon
import dev.deckpad.ui.deck.backdropColor
import dev.deckpad.ui.settings.Small
import dev.deckpad.ui.settings.TILE_STYLES
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.LocalDeckColors
import dev.deckpad.ui.theme.Radius
import dev.deckpad.ui.theme.Space
import dev.deckpad.ui.theme.parseHexColor
import kotlinx.coroutines.launch

private enum class SheetTab(val label: String) { ACTION("Action"), LOOK("Look"), LIVE("Live data"), MORE("More") }

/** Everything about one tile: how it looks now on the left, its settings on the right. */
@Composable
fun TileSheet(vm: EditorViewModel, page: Page, tile: Tile, deck: DeckSettings, uploading: Boolean, connected: Boolean) {
    val c = Deck.colors
    var tab by rememberSaveable { mutableStateOf(SheetTab.ACTION) }
    var picking by remember { mutableStateOf<Boolean?>(null) } // false = the icon, true = the "on" icon
    BackHandler { vm.edit(null) }

    Row(
        Modifier.fillMaxSize().background(c.bg).windowInsetsPadding(screenInsets)
            .semantics { paneTitle = "Tile settings" },
    ) {
        Column(
            Modifier.width(240.dp).fillMaxHeight().background(c.surface1).verticalScroll(rememberScrollState()).padding(Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            Preview(tile, deck)
            ReadWarning(tile, deck)
            TestButton(vm, tile, connected)
            Button(onClick = { vm.edit(null) }, Modifier.fillMaxWidth().height(48.dp)) { Text("Done") }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.padding(horizontal = Space.xl, vertical = Space.sm)) {
                ChoiceChips(SheetTab.entries.map { it to it.label }, tab) { tab = it }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.xl).padding(bottom = Space.xl),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                val draft = vm.state?.draft
                val plugins by vm.pluginActions.collectAsState()
                ProvideActionTargets(ActionTargets(
                    plugins = plugins,
                    folders = draft?.activeProfileOrFirst()?.pages.orEmpty().filter { it.folder }.map { it.id to it.name.ifEmpty { it.id } },
                    profiles = draft?.profiles.orEmpty().map { it.id to it.name.ifEmpty { it.id } },
                )) {
                    when (tab) {
                        SheetTab.ACTION -> ActionTab(vm, tile) { picking = false }
                        SheetTab.LOOK -> LookTab(vm, tile, deck) { picking = it }
                        SheetTab.LIVE -> {
                            Small("Shows a value of the PC on this tile, like the processor load. A tile can have this and an action.")
                            WidgetEditor(tile.widget) { w -> vm.updateTile(tile.id, "widget") { it.copy(widget = w) } }
                        }
                        SheetTab.MORE -> MoreTab(vm, page, tile)
                    }
                }
            }
        }
    }

    picking?.let { forOn ->
        IconPickerDialog(
            current = if (forOn) tile.onIcon else tile.icon, uploading = uploading,
            onPick = { icon ->
                vm.updateTile(tile.id) { if (forOn) it.copy(onIcon = icon) else it.copy(icon = icon) }
                picking = null
            },
            onPickImage = { uri -> vm.uploadImage(uri, tile.id, onIcon = forOn) },
            onDismiss = { picking = null },
        )
    }
}

@Composable
private fun Preview(tile: Tile, deck: DeckSettings) {
    Box(Modifier.fillMaxWidth().height(132.dp).clip(Radius.card), contentAlignment = Alignment.Center) {
        DeckBackground(deck.backdrop, moving = false)
        // The tile's own proportions, as far as they fit.
        val ratio = (tile.colSpan * 1.35f / tile.rowSpan).coerceIn(0.5f, 2.2f)
        Box(
            Modifier.padding(Space.sm).then(if (ratio > 1.6f) Modifier.fillMaxWidth(0.95f) else Modifier.fillMaxHeight())
                .aspectRatio(ratio, matchHeightConstraintsFirst = ratio <= 1.6f),
        ) { TileFace(tile, deck) }
    }
}

/** Own colours can make a label unreadable; say so instead of silently changing them. */
@Composable
private fun ReadWarning(tile: Tile, deck: DeckSettings) {
    val theme = LocalDeckColors.current
    val c = Deck.colors
    val style = tile.style.ifEmpty { deck.tileStyle }
    if (style == "glass" || style == "outlined") return // these choose a readable text colour by themselves
    if (!TileLooks.hardToRead(parseHexColor(tile.fg, theme.text), parseHexColor(tile.bg, theme.tile), backdropColor(deck.backdrop))) return
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        Icon(Icons.Filled.Warning, null, Modifier.size(18.dp), tint = c.warn)
        Text("The text is hard to read on this colour.", style = MaterialTheme.typography.bodyMedium, color = c.text)
    }
}

@Composable
private fun TestButton(vm: EditorViewModel, tile: Tile, connected: Boolean) {
    val c = Deck.colors
    val action = tile.action ?: return
    if (DeckNav.phoneAction(action) != null) return // only changes what the phone shows; there is nothing to try on the PC
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var answer by remember(action) { mutableStateOf<Answer<String>?>(null) }
    OutlinedButton(
        onClick = {
            busy = true
            scope.launch {
                answer = vm.test(tile)
                busy = false
            }
        },
        Modifier.fillMaxWidth().height(48.dp), enabled = connected && !busy,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
        Text("Test on the PC", Modifier.padding(start = Space.sm))
    }
    answer?.let { a ->
        val ok = a is Answer.Ok
        Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.Error, null, Modifier.size(18.dp), tint = if (ok) c.ok else c.error)
            Text(if (a is Answer.Ok) a.value else (a as Answer.Failed).message, style = MaterialTheme.typography.bodyMedium, color = c.text)
        }
    }
}

@Composable
private fun ActionTab(vm: EditorViewModel, tile: Tile, onIcon: () -> Unit) {
    val id = tile.id
    ActionEditor(tile.action, onPicked = { vm.usePicked(id, it) }) { a -> vm.updateTile(id, "action") { it.copy(action = a) } }
    SectionTitle("Name and icon")
    Row(horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            tile.label, { v -> vm.updateTile(id, "label") { it.copy(label = v.take(40)) } }, Modifier.weight(1f), singleLine = true,
            label = { Text("Name") },
        )
        IconButtonBox(tile.icon, "Change icon", onIcon)
    }
}

@Composable
private fun IconButtonBox(icon: String, text: String, onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.height(56.dp), shape = Radius.medium) {
        if (icon.isNotEmpty()) TileIcon(icon, 24.dp, Deck.colors.text)
        Text(text, Modifier.padding(start = Space.sm))
    }
}

@Composable
private fun LookTab(vm: EditorViewModel, tile: Tile, deck: DeckSettings, onIcon: (on: Boolean) -> Unit) {
    val theme = LocalDeckColors.current
    val id = tile.id
    fun set(key: String? = null, f: (Tile) -> Tile) = vm.updateTile(id, key, f)

    SectionTitle("Style")
    ChoiceChips(listOf("" to "Like the deck") + TILE_STYLES, tile.style) { v -> set { it.copy(style = v) } }
    SwitchRow("Own corners", tile.radius >= 0) { on -> set { it.copy(radius = if (on) deck.tileRadius else -1) } }
    if (tile.radius >= 0) SliderRow("Round corners", tile.radius.toFloat(), 0f..64f, ::fmtDp) { v -> set("radius") { it.copy(radius = v.toInt()) } }

    SectionTitle("Colours")
    ColorRow("Background", tile.bg, theme.tile) { v -> set { it.copy(bg = v) } }
    ColorRow("Second background colour (gradient)", tile.bg2, theme.tile) { v -> set { it.copy(bg2 = v) } }
    ColorRow("Text and icon", tile.fg, theme.text) { v -> set { it.copy(fg = v) } }
    ColorRow("While pressed", tile.pressedBg, theme.tile) { v -> set { it.copy(pressedBg = v) } }
    ColorRow("Border", tile.border, theme.accent) { v -> set { it.copy(border = v) } }
    SliderRow("Border width", tile.borderWidth.toFloat(), 0f..8f, ::fmtDp, steps = 7) { v -> set("borderWidth") { it.copy(borderWidth = v.toInt()) } }

    SectionTitle("Name and icon")
    ChoiceChips(listOf("bottom" to "Name below", "top" to "Name above", "hidden" to "Icon only", "only" to "Name only"), tile.labelPos) { v ->
        set { it.copy(labelPos = v) }
    }
    SwitchRow("Bold name", tile.bold) { b -> set { it.copy(bold = b) } }
    SwitchRow("Own icon size", tile.iconScale != null) { on -> set { it.copy(iconScale = if (on) deck.iconScale else null) } }
    tile.iconScale?.let { scale -> SliderRow("Icon size", scale, 0.1f..0.85f, ::fmtPercent) { v -> set("iconScale") { it.copy(iconScale = v) } } }

    if (DeckNav.isToggle(tile)) {
        SectionTitle("While switched on")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            val face = DeckNav.onFace(tile)
            val line = !DeckNav.lightsUp(face, deck) && (face.bg.isBlank() || !DeckNav.hasOnLook(tile))
            Box(Modifier.size(72.dp)) { TileFace(face, deck, outline = if (line) theme.accent else null, on = true) }
            Column(Modifier.weight(1f)) { Small("Without a colour of its own, the tile lights up in the accent colour.") }
        }
        OutlinedTextField(tile.onLabel, { v -> set("onLabel") { it.copy(onLabel = v.take(40)) } }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Name when on") })
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            IconButtonBox(tile.onIcon, "Icon when on") { onIcon(true) }
            if (tile.onIcon.isNotEmpty()) TextButton(onClick = { set { it.copy(onIcon = "") } }) { Text("Use the normal icon") }
        }
        ColorRow("Background when on", tile.onBg, theme.tile) { v -> set { it.copy(onBg = v) } }
    }
}

@Composable
private fun MoreTab(vm: EditorViewModel, page: Page, tile: Tile) {
    val id = tile.id
    SwitchRow("Ask before running", tile.confirm, "Shows \"Are you sure?\" first. Good for shutting down or closing apps.") { b ->
        vm.updateTile(id) { it.copy(confirm = b) }
    }
    SectionTitle("Size")
    Stepper("Width", tile.colSpan, 1, page.cols - tile.col) { vm.resize(id, tile.rowSpan, it) }
    Stepper("Height", tile.rowSpan, 1, page.rows - tile.row) { vm.resize(id, it, tile.colSpan) }
    SectionTitle("Place")
    OutlinedButton(onClick = { vm.pickUp(id) }) { Text("Move to another cell…") }
    Extra("When held down", "Without an action here, holding the tile opens its menu. With one, use Edit deck in the menu to change it.", tile.holdAction != null) {
        ActionEditor(tile.holdAction) { a -> vm.updateTile(id, "hold") { it.copy(holdAction = a) } }
    }
    Extra("When tapped twice", "With an action here, a single tap waits about 0.3 seconds to see if a second one follows.", tile.doubleAction != null) {
        ActionEditor(tile.doubleAction) { a -> vm.updateTile(id, "double") { it.copy(doubleAction = a) } }
    }
}

/** A second action, folded away until it is used. */
@Composable
private fun Extra(title: String, text: String, used: Boolean, content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(used) }
    LaunchedEffect(used) { if (used) open = true }
    SectionTitle(title)
    Small(text)
    if (open) content() else OutlinedButton(onClick = { open = true }) { Text("Choose an action", maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
