package dev.deckpad.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.deckpad.data.library.Answer
import dev.deckpad.data.model.Backdrop
import dev.deckpad.data.model.DeckJson
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Page
import dev.deckpad.data.model.ThemeSpec
import dev.deckpad.domain.LayoutOps
import dev.deckpad.ui.editor.ChoiceChips
import dev.deckpad.ui.editor.ColorRow
import dev.deckpad.ui.editor.SectionTitle
import dev.deckpad.ui.editor.SliderRow
import dev.deckpad.ui.editor.Stepper
import dev.deckpad.ui.editor.SwitchRow
import dev.deckpad.ui.editor.fmtDp
import dev.deckpad.ui.editor.fmtPercent
import dev.deckpad.ui.theme.Accent
import dev.deckpad.ui.theme.AmoledColors
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.LocalDeckColors
import dev.deckpad.ui.theme.Space
import dev.deckpad.ui.theme.contentColorFor
import dev.deckpad.ui.theme.dynamicColorAvailable
import kotlinx.coroutines.launch

val TILE_STYLES = listOf("flat" to "Flat", "glass" to "Glass", "neumorphic" to "Soft", "outlined" to "Outlined")

/** What the panels need to change the deck's look; used by Settings (saves by itself) and by the editor (saves with Save). */
class StyleEdits(
    /** Changes with the same key belong together (dragging a slider). */
    val deck: (key: String?, change: (DeckSettings) -> DeckSettings) -> Unit,
    val grid: (rows: Int, cols: Int) -> Unit,
    val upload: suspend (Uri) -> Answer<String>,
    val say: (String) -> Unit,
)

@Composable
fun ThemeChips(theme: ThemeSpec, onChange: (ThemeSpec) -> Unit) {
    ChoiceChips(
        listOf("dark" to "Dark", "amoled" to "AMOLED black", "light" to "Light", "dynamic" to "Material You", "custom" to "Custom"),
        selected = theme.mode, enabled = { it != "dynamic" || dynamicColorAvailable() },
    ) { onChange(theme.copy(mode = it)) }
    if (!dynamicColorAvailable()) Small("Material You needs Android 12 or newer.")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccentRow(theme: ThemeSpec, onChange: (ThemeSpec) -> Unit) {
    val light = LocalDeckColors.current.isLight
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        Accent.entries.forEach { a ->
            val color = if (light) a.light else a.dark
            // The theme's own accent is the blue one.
            val selected = theme.accent == a.key || (theme.accent.isEmpty() && a == Accent.BLUE && theme.mode !in setOf("custom", "dynamic"))
            Box(
                Modifier.size(48.dp).clip(CircleShape).selectable(selected, role = Role.RadioButton) { onChange(theme.copy(accent = a.key)) }
                    .semantics { contentDescription = a.label }.padding(6.dp).clip(CircleShape).background(color)
                    .border(if (selected) 3.dp else 0.dp, if (selected) Deck.colors.text else Color.Transparent, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (selected) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = contentColorFor(color)) }
        }
    }
}

/** Colours, tile style and background. */
@Composable
fun ThemePanel(deck: DeckSettings, edits: StyleEdits) {
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var uploading by remember { mutableStateOf(false) }
    fun theme(t: ThemeSpec) = edits.deck(null) { it.copy(theme = t) }
    fun back(key: String? = null, f: (Backdrop) -> Backdrop) = edits.deck(key) { it.copy(backdrop = f(it.backdrop)) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            uploading = true
            when (val a = edits.upload(uri)) {
                is Answer.Ok -> back { it.copy(type = "image", image = a.value) }
                is Answer.Failed -> edits.say(a.message)
            }
            uploading = false
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        SectionTitle("Theme")
        ThemeChips(deck.theme, ::theme)
        if (deck.theme.mode == "custom") {
            val c = deck.theme.custom
            fun custom(f: (dev.deckpad.data.model.ThemeColors) -> dev.deckpad.data.model.ThemeColors) =
                edits.deck(null) { it.copy(theme = it.theme.copy(custom = f(it.theme.custom))) }
            ColorRow("Background", c.background, AmoledColors.background, allowDefault = false) { v -> custom { it.copy(background = v) } }
            ColorRow("Tiles", c.tile, AmoledColors.tile, allowDefault = false) { v -> custom { it.copy(tile = v) } }
            ColorRow("Text and icons", c.text, AmoledColors.text, allowDefault = false) { v -> custom { it.copy(text = v) } }
            ColorRow("Accent", c.accent, AmoledColors.accent, allowDefault = false) { v ->
                edits.deck(null) { it.copy(theme = it.theme.copy(accent = "", custom = it.theme.custom.copy(accent = v))) }
            }
        }
        SectionTitle("Accent")
        AccentRow(deck.theme, ::theme)

        SectionTitle("Tiles")
        ChoiceChips(TILE_STYLES, deck.tileStyle) { v -> edits.deck(null) { it.copy(tileStyle = v) } }
        SwitchRow("Glow", deck.glow, "A soft light around tiles that are switched on") { v -> edits.deck(null) { it.copy(glow = v) } }
        SwitchRow("Ripple", deck.ripple, "A wave from your finger while pressing") { v -> edits.deck(null) { it.copy(ripple = v) } }

        SectionTitle("Background")
        val b = deck.backdrop
        ChoiceChips(
            listOf("theme" to "Plain", "solid" to "Colour", "gradient" to "Gradient", "image" to "Picture", "animated" to "Moving"), b.type,
        ) { v ->
            if (v == "image" && b.image.isEmpty()) pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            else back { it.copy(type = v) }
        }
        val base = LocalDeckColors.current
        if (b.type in setOf("solid", "gradient", "animated")) {
            ColorRow(if (b.type == "solid") "Colour" else "First colour", b.color, if (b.type == "solid") base.background else base.accent) { v -> back { it.copy(color = v) } }
        }
        if (b.type in setOf("gradient", "animated")) ColorRow("Second colour", b.color2, base.background) { v -> back { it.copy(color2 = v) } }
        if (b.type == "animated") Small("Moves slowly. It stands still when Android's \"Remove animations\" is on.")
        if (b.type == "image" || uploading) {
            OutlinedButton(
                onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !uploading,
            ) { Text(if (uploading) "Sending the picture…" else "Choose another picture") }
            SliderRow("Darken the picture", b.dim, 0f..0.9f, ::fmtPercent) { v -> back("dim") { it.copy(dim = v) } }
        }

        SectionTitle("Share this theme")
        FlowButtons {
            OutlinedButton(onClick = {
                clipboard.setText(AnnotatedString(DeckJson.encodeToString(ThemeSpec.serializer(), deck.theme)))
                edits.say("Theme copied")
            }) { Text("Copy theme") }
            OutlinedButton(onClick = {
                val found = readTheme(clipboard.getText()?.text.orEmpty())
                if (found != null) theme(found)
                edits.say(if (found != null) "Theme applied" else "The clipboard does not hold a DeckPad theme")
            }) { Text("Paste theme") }
        }
    }
}

private fun readTheme(text: String): ThemeSpec? {
    val t = runCatching { DeckJson.decodeFromString(ThemeSpec.serializer(), text) }.getOrNull() ?: return null
    fun ok(hex: String) = runCatching { android.graphics.Color.parseColor(hex) }.isSuccess
    return t.takeIf {
        it.mode in setOf("amoled", "dark", "light", "dynamic", "custom") &&
            listOf(it.custom.background, it.custom.tile, it.custom.text, it.custom.accent).all(::ok) &&
            (it.accent.isEmpty() || Accent.entries.any { a -> a.key == it.accent } || ok(it.accent))
    }
}

/** Grid, sizes and how tiles react. [page] = the page whose grid can be changed here. */
@Composable
fun LayoutPanel(deck: DeckSettings, page: Page?, edits: StyleEdits) {
    fun set(key: String?, f: (DeckSettings) -> DeckSettings) = edits.deck(key, f)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        if (page != null) {
            SectionTitle("Grid of \"${page.name.ifEmpty { "this page" }}\"")
            Stepper("Rows", page.rows, 1, LayoutOps.MAX_GRID) { edits.grid(it, page.cols) }
            Stepper("Columns", page.cols, 1, LayoutOps.MAX_GRID) { edits.grid(page.rows, it) }
        }
        SectionTitle("Sizes")
        SliderRow("Icon size", deck.iconScale, 0.1f..0.8f, ::fmtPercent) { v -> set("iconScale") { it.copy(iconScale = v) } }
        SliderRow("Label size", deck.labelScale, 0.06f..0.25f, ::fmtPercent) { v -> set("labelScale") { it.copy(labelScale = v) } }
        SliderRow("Round corners", deck.tileRadius.toFloat(), 0f..40f, ::fmtDp) { v -> set("tileRadius") { it.copy(tileRadius = v.toInt()) } }
        SliderRow("Space between tiles", deck.tileSpacing.toFloat(), 0f..24f, ::fmtDp) { v -> set("tileSpacing") { it.copy(tileSpacing = v.toInt()) } }
        SliderRow("Space around the grid", deck.pagePadding.toFloat(), 0f..32f, ::fmtDp) { v -> set("pagePadding") { it.copy(pagePadding = v.toInt()) } }

        SectionTitle("Tile shape")
        val shape = when {
            deck.tileAspect <= 0f -> "fill"
            deck.tileAspect == 1f -> "square"
            else -> "ratio"
        }
        ChoiceChips(listOf("fill" to "Fill the screen", "square" to "Square", "ratio" to "Own shape"), shape) { s ->
            set(null) {
                it.copy(tileAspect = when (s) {
                    "fill" -> 0f
                    "square" -> 1f
                    else -> if (it.tileAspect > 0f && it.tileAspect != 1f) it.tileAspect else 1.5f
                })
            }
        }
        if (shape == "ratio") {
            SliderRow("Width compared to height", deck.tileAspect, 0.5f..2.5f, { String.format(java.util.Locale.ROOT, "%.2f", it) }) { v ->
                set("tileAspect") { it.copy(tileAspect = (v * 20).toInt() / 20f) }
            }
        }

        SectionTitle("Behaviour")
        SwitchRow("Show labels", deck.showLabels) { b -> set(null) { it.copy(showLabels = b) } }
        SwitchRow("Click sound", deck.clickSound, "Only when Android's touch sounds are on") { b -> set(null) { it.copy(clickSound = b) } }
        SwitchRow("Press on touch", deck.fireOnDown, "Faster, but swiping between pages or holding a tile presses it as well") { b ->
            set(null) { it.copy(fireOnDown = b) }
        }
    }
}

@Composable
internal fun Small(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Deck.colors.textMuted)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FlowButtons(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.xs)) { content() }
}
