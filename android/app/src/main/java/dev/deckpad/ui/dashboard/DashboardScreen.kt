package dev.deckpad.ui.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.deckpad.data.model.DashCard
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.net.ConnState
import dev.deckpad.data.vitals.MetricMeta
import dev.deckpad.domain.DashboardCards
import dev.deckpad.ui.DeckViewModel
import dev.deckpad.ui.components.SkeletonTiles
import dev.deckpad.ui.deck.LocalVitals
import dev.deckpad.ui.editor.ChoiceChips
import dev.deckpad.ui.editor.FloatField
import dev.deckpad.ui.picker.Notice
import dev.deckpad.ui.shell.ScreenTitle
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Radius
import dev.deckpad.ui.theme.Space
import kotlin.math.roundToInt

/** The PC's live values on cards. "Edit" chooses the cards, their order and the levels that warn. */
@Composable
fun DashboardScreen(vm: DeckViewModel, guarded: (() -> Unit) -> Unit) {
    val store = LocalVitals.current ?: return
    val config by vm.config.collectAsStateWithLifecycle()
    val conn by vm.connState.collectAsStateWithLifecycle()
    val metas by store.meta.collectAsState()
    val frame by store.frame.collectAsState()
    val live = conn is ConnState.Connected
    val deck = config?.deck ?: DeckSettings()
    val cards = remember(deck.dashboard, metas) { DashboardCards.shown(deck, metas.keys) }
    var editing by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(store) {
        store.want("dashboard", true)
        onDispose { store.want("dashboard", false) }
    }
    BackHandler(enabled = editing) { editing = false }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle(if (editing) "Edit dashboard" else "Dashboard") {
            if (editing) {
                if (deck.dashboard.isNotEmpty()) {
                    TextButton(onClick = { vm.change { it.copy(deck = it.deck.copy(dashboard = emptyList())) } }) { Text("Choose for me") }
                }
                Button(onClick = { editing = false }) { Text("Done") }
            } else {
                TextButton(onClick = { guarded { editing = true } }, enabled = live) { Text("Edit") }
            }
        }
        if (!live) Notice("Not connected to the PC. Values come back by themselves.", Modifier.padding(horizontal = Space.lg).padding(bottom = Space.sm))
        when {
            editing -> EditCards(cards, metas) { next -> vm.change { it.copy(deck = it.deck.copy(dashboard = next)) } }
            live && metas.isEmpty() -> SkeletonTiles("Asking the PC for its values", rows = 2, cols = 4)
            else -> LazyVerticalGrid(
                GridCells.Adaptive(148.dp), contentPadding = PaddingValues(start = Space.lg, end = Space.lg, bottom = Space.lg),
                horizontalArrangement = Arrangement.spacedBy(Space.md), verticalArrangement = Arrangement.spacedBy(Space.md),
            ) {
                items(cards, key = { it.metric }, span = { GridItemSpan(if (DashboardCards.wide(it)) minOf(2, maxLineSpan) else 1) }) {
                    VitalCard(it, frame, metas, store, live)
                }
            }
        }
    }
}

private val ROW = 60.dp

@Composable
private fun EditCards(cards: List<DashCard>, metas: Map<String, MetricMeta>, onChange: (List<DashCard>) -> Unit) {
    val others = remember(cards, metas) { DashboardCards.others(cards, metas.keys) }
    var tuned by remember { mutableStateOf<DashCard?>(null) }
    var dragged by remember { mutableIntStateOf(-1) }
    var moved by remember { mutableFloatStateOf(0f) }
    val now by rememberUpdatedState(cards)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.lg).padding(bottom = Space.xl)) {
        Text("Drag the handle or use the arrows to change the order.", Modifier.padding(bottom = Space.sm),
            style = MaterialTheme.typography.bodyMedium, color = Deck.colors.textMuted)
        cards.forEachIndexed { i, card ->
            key(card.metric) {
                Box(
                    Modifier.zIndex(if (i == dragged) 1f else 0f).offset { IntOffset(0, if (i == dragged) moved.roundToInt() else 0) },
                ) {
                    CardRow(card, metas[card.metric], on = true, lifted = i == dragged, canSwitch = cards.size > 1,
                        onSwitch = { onChange(cards.filterNot { it.metric == card.metric }) },
                        onTune = { tuned = card },
                        onUp = if (i > 0) ({ onChange(DashboardCards.moved(cards, i, i - 1)) }) else null,
                        onDown = if (i < cards.lastIndex) ({ onChange(DashboardCards.moved(cards, i, i + 1)) }) else null,
                        handle = Modifier.pointerInput(card.metric) {
                            detectDragGestures(
                                onDragStart = { moved = 0f; dragged = now.indexOfFirst { it.metric == card.metric } },
                                onDragEnd = {
                                    val to = (dragged + (moved / ROW.toPx()).roundToInt()).coerceIn(0, now.lastIndex)
                                    if (to != dragged) onChange(DashboardCards.moved(now, dragged, to))
                                    dragged = -1
                                },
                                onDragCancel = { dragged = -1 },
                            ) { change, by ->
                                change.consume()
                                moved += by.y
                            }
                        },
                    )
                }
            }
        }
        if (others.isNotEmpty()) {
            Text("More values", Modifier.padding(top = Space.lg, bottom = Space.sm), style = MaterialTheme.typography.titleMedium, color = Deck.colors.text)
        }
        others.forEach { card ->
            key(card.metric) {
                CardRow(card, metas[card.metric], on = false, lifted = false, canSwitch = true, onSwitch = { onChange(cards + card) },
                    onTune = null, onUp = null, onDown = null, handle = null)
            }
        }
    }

    tuned?.let { card ->
        CardDialog(card, metas[card.metric], onDismiss = { tuned = null }) { next ->
            tuned = null
            onChange(cards.map { if (it.metric == next.metric) next else it })
        }
    }
}

@Composable
private fun CardRow(
    card: DashCard, meta: MetricMeta?, on: Boolean, lifted: Boolean, canSwitch: Boolean, onSwitch: () -> Unit, onTune: (() -> Unit)?,
    onUp: (() -> Unit)?, onDown: (() -> Unit)?, handle: Modifier?,
) {
    val c = Deck.colors
    val label = meta?.label ?: DashboardCards.name(card.metric)
    Row(
        Modifier.fillMaxWidth().height(ROW).padding(vertical = 2.dp).clip(Radius.medium).background(if (lifted) c.surface3 else c.surface1)
            .padding(end = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (handle != null) {
            Box(handle.size(48.dp), contentAlignment = Alignment.Center) { Icon(Icons.Filled.DragIndicator, null, tint = c.textMuted) }
        } else {
            Box(Modifier.size(Space.lg))
        }
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (meta == null) {
                Text(DashboardCards.whyEmpty(card.metric), style = MaterialTheme.typography.labelMedium, color = c.textMuted, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        if (on) {
            IconButton(onClick = { onUp?.invoke() }, enabled = onUp != null) { Icon(Icons.Filled.KeyboardArrowUp, "Move $label up") }
            IconButton(onClick = { onDown?.invoke() }, enabled = onDown != null) { Icon(Icons.Filled.KeyboardArrowDown, "Move $label down") }
        }
        if (onTune != null) IconButton(onClick = onTune) { Icon(Icons.Filled.Tune, "Look and warning levels of $label") }
        Switch(on, onCheckedChange = { onSwitch() }, enabled = canSwitch, modifier = Modifier.semantics { contentDescription = "Show $label" })
    }
}

@Composable
private fun CardDialog(card: DashCard, meta: MetricMeta?, onDismiss: () -> Unit, onDone: (DashCard) -> Unit) {
    var draft by remember { mutableStateOf(card) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(meta?.label ?: DashboardCards.name(card.metric)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                ChoiceChips(listOf("ring" to "Ring", "gauge" to "Gauge", "line" to "Line", "bar" to "Bar", "value" to "Number"), draft.type) {
                    draft = draft.copy(type = it)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    FloatField("Warning from", draft.warn, Modifier.weight(1f)) { draft = draft.copy(warn = it) }
                    FloatField("Critical from", draft.crit, Modifier.weight(1f)) { draft = draft.copy(crit = it) }
                }
                Text("Leave empty for no warning. A critical level below the warning level means that low values are bad.",
                    style = MaterialTheme.typography.bodySmall, color = Deck.colors.textMuted)
            }
        },
        confirmButton = { Button(onClick = { onDone(draft) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
