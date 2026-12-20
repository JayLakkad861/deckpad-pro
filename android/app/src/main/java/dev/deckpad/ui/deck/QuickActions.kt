package dev.deckpad.ui.deck

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Tile
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Motion
import dev.deckpad.ui.theme.Radius
import dev.deckpad.ui.theme.Space

enum class QuickAction(val label: String, val icon: ImageVector) {
    EDIT("Edit", Icons.Filled.Edit),
    DUPLICATE("Duplicate", Icons.Filled.ContentCopy),
    MOVE("Move", Icons.Filled.OpenWith),
    DELETE("Delete", Icons.Filled.Delete),
}

/** The menu after a long press on a tile. */
@Composable
fun QuickActions(tile: Tile?, deck: DeckSettings, onAction: (Tile, QuickAction) -> Unit, onDismiss: () -> Unit) {
    val c = Deck.colors
    // Keeps showing the tile while the menu fades out.
    var last by remember { mutableStateOf(tile) }
    if (tile != null) last = tile
    val shown = last ?: return
    BackHandler(enabled = tile != null, onBack = onDismiss)

    AnimatedVisibility(tile != null, enter = fadeIn(Motion.small()), exit = fadeOut(Motion.small())) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { detectTapGestures { onDismiss() } })
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            tile != null, enter = fadeIn(Motion.small()) + scaleIn(Motion.sheetIn(), 0.9f),
            exit = fadeOut(Motion.small()) + scaleOut(Motion.sheetOut(), 0.95f),
        ) {
            Row(
                Modifier.clip(Radius.card).background(c.surface2).pointerInput(Unit) { detectTapGestures { } }
                    .semantics { paneTitle = "Tile menu" }.padding(Space.lg),
                horizontalArrangement = Arrangement.spacedBy(Space.lg), verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(112.dp)) { TileFace(shown, deck) }
                Column(Modifier.width(220.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        shown.label.ifEmpty { "Tile" }, Modifier.padding(start = Space.md, bottom = Space.xs).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    QuickAction.entries.forEach { a ->
                        val tint = if (a == QuickAction.DELETE) c.error else c.text
                        Row(
                            Modifier.fillMaxWidth().clip(Radius.medium).clickable(role = Role.Button) { onAction(shown, a) }
                                .heightIn(min = 48.dp).padding(horizontal = Space.md),
                            horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(a.icon, null, Modifier.size(22.dp), tint = tint)
                            Text(a.label, style = MaterialTheme.typography.bodyLarge, color = tint)
                        }
                    }
                }
            }
        }
    }
}
