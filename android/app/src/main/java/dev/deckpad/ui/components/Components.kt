package dev.deckpad.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Radius
import dev.deckpad.ui.theme.Space

@Composable
fun SearchField(value: String, label: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, label = { Text(label) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = if (value.isEmpty()) null else {
            { IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Close, "Clear search") } }
        },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        shape = Radius.medium, modifier = modifier.fillMaxWidth(),
    )
}

/** A chip that is at least 48 dp tall and shows that it is selected with a tick, not only with colour. */
@Composable
fun SelectChip(text: String, selected: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    val c = Deck.colors
    val tint = if (selected) c.onAccent else c.text
    Row(
        modifier.clip(Radius.medium).background(if (selected) c.accent else c.surface2)
            .selectable(selected, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = Space.md),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        (if (selected) Icons.Filled.Check else icon)?.let { Icon(it, null, Modifier.size(18.dp), tint = tint) }
        Text(text, color = tint, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val LETTER_COLORS =
    listOf(0xFF1D4E89, 0xFF00695A, 0xFF6240C4, 0xFFAD3517, 0xFF7A5000, 0xFF8A2C5B, 0xFF3F5B1F, 0xFF37474F)

/** Stands in for a missing icon: the first letter, on a colour that stays the same for the same name. */
@Composable
fun LetterIcon(name: String, size: Dp, modifier: Modifier = Modifier) {
    val letter = name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
    Box(
        modifier.size(size).clip(Radius.small)
            .background(Color(LETTER_COLORS[Math.floorMod(name.hashCode(), LETTER_COLORS.size)])).clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) { Text(letter, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.5f).sp) }
}

/** True for icons that are almost black all over, such as GitHub's: they cannot be seen on a dark screen. */
private fun isDark(image: ImageBitmap): Boolean {
    val px = image.toPixelMap()
    var seen = 0
    var sum = 0f
    val step = maxOf(1, minOf(px.width, px.height) / 16)
    for (y in 0 until px.height step step) for (x in 0 until px.width step step) {
        val c = px[x, y]
        if (c.alpha > 0.5f) {
            seen++
            sum += c.luminance()
        }
    }
    return seen > 0 && sum / seen < 0.04f
}

@Composable
fun IconOrLetter(image: ImageBitmap?, name: String, size: Dp, busy: Boolean = false) {
    when {
        busy -> CircularProgressIndicator(Modifier.size(size).padding(Space.sm), strokeWidth = 3.dp)
        image != null -> {
            val hard = remember(image) { isDark(image) } && Deck.colors.bg.luminance() < 0.2f
            Image(image, null, if (hard) Modifier.size(size).clip(Radius.small).background(Color.White).padding(Space.xs) else Modifier.size(size))
        }
        else -> LetterIcon(name, size)
    }
}

/** Icon, name, one line of detail, and whatever [end] adds. The whole row can be tapped. */
@Composable
fun PickRow(
    title: String,
    detail: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    end: @Composable () -> Unit = {},
    detailLines: Int = 1,
) {
    val c = Deck.colors
    Row(
        modifier.fillMaxWidth().clip(Radius.medium).background(if (selected) c.surface3 else Color.Transparent)
            .selectable(selected, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp).padding(horizontal = Space.sm, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        icon()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) {
                Text(detail, style = MaterialTheme.typography.labelMedium, color = c.textMuted, maxLines = detailLines,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        if (selected) Icon(Icons.Filled.Check, null, tint = c.accent)
        end()
    }
}

/** Says why there is nothing to see, and what can be done about it. */
@Composable
fun EmptyState(
    icon: ImageVector? = null, title: String, text: String, action: String? = null, drawing: (@Composable () -> Unit)? = null,
    onAction: () -> Unit = {},
) {
    val c = Deck.colors
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.xl)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.sm, Alignment.CenterVertically),
    ) {
        if (drawing != null) drawing()
        if (icon != null) Box(Modifier.size(64.dp).clip(Radius.card).background(c.surface2), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(32.dp), tint = c.accent)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.text, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textMuted, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 380.dp))
        if (action != null) OutlinedButton(onClick = onAction) { Text(action) }
    }
}

/** Grey rows where the list will be. */
@Composable
fun SkeletonRows(count: Int = 6) {
    val c = Deck.colors
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(
        0.45f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "pulse",
    )
    Column(
        Modifier.fillMaxWidth().padding(Space.lg).graphicsLayer { alpha = pulse }.semantics { contentDescription = "Loading" },
        verticalArrangement = Arrangement.spacedBy(Space.lg),
    ) {
        repeat(count) { i ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(Radius.small).background(c.surface2))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.fillMaxWidth(if (i % 2 == 0) 0.5f else 0.36f).height(14.dp).clip(Radius.small).background(c.surface2))
                    Box(Modifier.fillMaxWidth(0.25f).height(10.dp).clip(Radius.small).background(c.surface2))
                }
            }
        }
    }
}
