package dev.deckpad.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.deckpad.ui.components.screenInsets
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Motion
import dev.deckpad.ui.theme.Radius
import dev.deckpad.ui.theme.Space

enum class Screen(val label: String, val icon: ImageVector) {
    DECK("Deck", Icons.Filled.GridView),
    DASHBOARD("Dashboard", Icons.Filled.Speed),
    PROFILES("Profiles", Icons.Filled.Layers),
    SETTINGS("Settings", Icons.Filled.Settings),
}

/**
 * The menu rail and the screen next to it. On the deck the rail is hidden to leave the room to the tiles, and slides in
 * over them while [railOpen].
 */
@Composable
fun AppShell(
    screen: Screen,
    onScreen: (Screen) -> Unit,
    railOpen: Boolean,
    onCloseRail: () -> Unit,
    onEdit: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (screen != Screen.DECK) {
        BackHandler { onScreen(Screen.DECK) }
        Row(Modifier.fillMaxSize().background(Deck.colors.bg)) {
            Rail(screen, onScreen, onEdit)
            Box(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(
                screenInsets.only(WindowInsetsSides.Vertical + WindowInsetsSides.End),
            )) { content() }
        }
        return
    }
    BackHandler(enabled = railOpen, onBack = onCloseRail)
    Box(Modifier.fillMaxSize()) {
        Box(if (railOpen) Modifier.clearAndSetSemantics { } else Modifier) { content() }
        AnimatedVisibility(railOpen, enter = fadeIn(Motion.sheetIn()), exit = fadeOut(Motion.sheetOut())) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { detectTapGestures { onCloseRail() } })
        }
        AnimatedVisibility(
            railOpen, enter = slideInHorizontally(Motion.sheetIn()) { -it }, exit = slideOutHorizontally(Motion.sheetOut()) { -it },
        ) {
            Rail(screen, { onCloseRail(); onScreen(it) }, { onCloseRail(); onEdit() })
        }
    }
}

@Composable
private fun Rail(screen: Screen, onScreen: (Screen) -> Unit, onEdit: () -> Unit) {
    Column(
        Modifier.fillMaxHeight().background(Deck.colors.surface1)
            .windowInsetsPadding(screenInsets.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
            .width(88.dp).verticalScroll(rememberScrollState()).selectableGroup().padding(vertical = Space.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Screen.entries.forEach { RailItem(it.label, it.icon, it == screen) { onScreen(it) } }
        Spacer(Modifier.padding(top = Space.sm))
        RailItem("Edit deck", Icons.Filled.Edit, false, onEdit)
    }
}

@Composable
private fun RailItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val c = Deck.colors
    val pill by animateColorAsState(if (selected) c.accent else Color.Transparent, Motion.small(), label = "rail")
    Column(
        Modifier.fillMaxWidth().clip(Radius.medium).selectable(selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = 62.dp).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.clip(Radius.card).background(pill).padding(horizontal = 18.dp, vertical = 4.dp)) {
            Icon(icon, null, Modifier.size(22.dp), tint = if (selected) c.onAccent else c.textMuted)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) c.text else c.textMuted,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Title on the left, buttons on the right. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier, inset: Dp = Space.lg, end: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = inset, end = Space.lg).padding(vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        Text(text, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = Deck.colors.text)
        end()
    }
}
