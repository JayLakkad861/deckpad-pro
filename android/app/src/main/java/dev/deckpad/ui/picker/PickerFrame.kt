package dev.deckpad.ui.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.deckpad.data.library.LibraryRepository
import dev.deckpad.ui.components.screenInsets
import dev.deckpad.ui.components.FullScreen
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.NewLook
import dev.deckpad.ui.theme.Radius
import dev.deckpad.ui.theme.Space

/** What the pickers need; provided once by the activity. */
data class PickerDeps(val library: LibraryRepository, val connected: Boolean)

val LocalPickerDeps = staticCompositionLocalOf<PickerDeps> { error("PickerDeps not provided") }

/**
 * Every picker looks the same: a full screen with controls on the left and things to choose on the right.
 * [onBack] runs for the arrow and for the system's back.
 */
@Composable
fun PickerFrame(
    title: String,
    onBack: () -> Unit,
    notice: String? = null,
    leftWidth: Dp = 264.dp,
    left: @Composable ColumnScope.() -> Unit,
    right: @Composable ColumnScope.() -> Unit,
) {
    FullScreen(onBack) {
        NewLook { PickerLayout(title, onBack, notice, leftWidth, left, right) }
    }
}

@Composable
private fun PickerLayout(
    title: String,
    onBack: () -> Unit,
    notice: String?,
    leftWidth: Dp,
    left: @Composable ColumnScope.() -> Unit,
    right: @Composable ColumnScope.() -> Unit,
) {
    val c = Deck.colors
    CompositionLocalProvider(LocalContentColor provides c.text) {
        Row(Modifier.fillMaxSize().background(c.bg).windowInsetsPadding(screenInsets)) {
            Column(Modifier.width(leftWidth).fillMaxHeight().background(c.surface1)) {
                Row(Modifier.heightIn(min = 56.dp).padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState())
                        .padding(start = Space.md, end = Space.md, bottom = Space.md),
                    verticalArrangement = Arrangement.spacedBy(Space.sm), content = left,
                )
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (notice != null) Notice(notice, Modifier.padding(Space.sm))
                right()
            }
        }
    }
}

@Composable
fun Notice(text: String, modifier: Modifier = Modifier) {
    val c = Deck.colors
    Box(modifier.fillMaxWidth().clip(Radius.medium).background(c.surface2).padding(horizontal = Space.md, vertical = Space.sm)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.warn,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/** The bar with the main button under a list. */
@Composable
fun ConfirmBar(text: String, content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .padding(horizontal = Space.lg, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
        content()
    }
}

@Composable
fun LeftButton(icon: ImageVector, text: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(
        onClick = onClick, enabled = enabled, shape = Radius.medium, contentPadding = PaddingValues(horizontal = Space.md),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Icon(icon, null, Modifier.size(20.dp))
        Text(text, Modifier.weight(1f).padding(start = Space.md), textAlign = TextAlign.Start)
    }
}
