package dev.deckpad.ui.deck

import android.view.HapticFeedbackConstants
import android.view.SoundEffectConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Tile
import dev.deckpad.data.store.IconCache
import dev.deckpad.domain.DeckNav
import dev.deckpad.ui.icons.MaterialIconSet
import dev.deckpad.ui.theme.LocalDeckColors
import dev.deckpad.ui.theme.parseHexColor

val LocalIconCache = staticCompositionLocalOf<IconCache?> { null }

private val ErrorRed = Color(0xFFFF5252)

/** How a tile looks (no input handling). Used by the deck and by the editor. */
@Composable
fun TileFace(
    tile: Tile,
    deck: DeckSettings,
    modifier: Modifier = Modifier,
    pressed: Boolean = false,
    outline: Color? = null,
) {
    val theme = LocalDeckColors.current
    val shape = RoundedCornerShape(deck.tileRadius.dp)
    val bg = parseHexColor(tile.bg, theme.tile)
    val bg2 = if (tile.bg2.isBlank()) null else parseHexColor(tile.bg2, bg)
    val fg = parseHexColor(tile.fg, theme.text)
    val pressedBg = if (tile.pressedBg.isBlank()) lerpToWhite(bg) else parseHexColor(tile.pressedBg, bg)
    val background = when {
        pressed -> Brush.verticalGradient(listOf(pressedBg, pressedBg))
        bg2 != null -> Brush.verticalGradient(listOf(bg, bg2))
        else -> Brush.verticalGradient(listOf(bg, bg))
    }
    val border = when {
        outline != null -> Modifier.border(3.dp, outline, shape)
        tile.borderWidth > 0 -> Modifier.border(tile.borderWidth.dp, parseHexColor(tile.border, theme.accent), shape)
        else -> Modifier
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize().clip(shape).background(background, shape).then(border),
        contentAlignment = Alignment.Center,
    ) {
        val side = min(maxWidth, maxHeight)
        val density = LocalDensity.current
        val iconDp = side * (tile.iconScale ?: deck.iconScale)
        val labelSize = with(density) { (side * deck.labelScale).coerceAtLeast(8.dp).toSp() }
        val showIcon = tile.icon.isNotEmpty() && tile.labelPos != "only"
        val showLabel = deck.showLabels && tile.label.isNotEmpty() && tile.labelPos != "hidden" && side >= 36.dp
        val label: @Composable () -> Unit = {
            Text(
                tile.label,
                fontSize = labelSize,
                color = fg,
                fontWeight = if (tile.bold) FontWeight.Bold else FontWeight.Medium,
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val widget = tile.widget
        if (widget != null) {
            VitalWidget(
                tile, widget, fg, side, labelSize,
                showLabel = deck.showLabels && tile.labelPos != "hidden" && side >= 36.dp,
            )
            return@BoxWithConstraints
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(4.dp),
        ) {
            if (showLabel && tile.labelPos == "top") label()
            if (showIcon) TileIcon(tile.icon, iconDp, fg)
            if (showLabel && tile.labelPos != "top") label()
            if (!showIcon && !showLabel && tile.labelPos == "only" && tile.label.isNotEmpty()) label()
        }
    }
}

@Composable
fun TileIcon(icon: String, size: androidx.compose.ui.unit.Dp, tint: Color) {
    when {
        icon.startsWith("mi:") -> {
            val vector = MaterialIconSet.byName[icon.removePrefix("mi:")]
            if (vector != null) Icon(vector, contentDescription = null, tint = tint, modifier = Modifier.size(size))
            else Text("?", color = tint, fontSize = with(LocalDensity.current) { (size * 0.8f).toSp() })
        }
        icon.startsWith("img:") -> {
            val cache = LocalIconCache.current
            val name = IconCache.imageName(icon)
            val version = cache?.version?.collectAsState()?.value ?: 0
            val bitmap = remember(name, version) { name?.let { cache?.load(it) } }
            if (bitmap != null) {
                Image(bitmap, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(size))
            } else {
                Text("…", color = tint, fontSize = with(LocalDensity.current) { (size * 0.6f).toSp() })
            }
        }
        else -> Text(icon, color = tint, maxLines = 1, fontSize = with(LocalDensity.current) { (size * 0.85f).toSp() })
    }
}

/**
 * A deck button. Tap = "press"; long press = "hold" when the tile has a holdAction; double tap =
 * "double" when it has a doubleAction (only then do single taps wait to rule out a second tap).
 * With deck.fireOnDown (and neither of those) it fires as soon as the finger touches.
 * [on] = a toggle tile that is switched on: drawn with its "on" look, or outlined in the accent.
 */
@Composable
fun TileView(
    tile: Tile,
    deck: DeckSettings,
    connected: Boolean,
    haptics: Boolean,
    error: Boolean,
    onTrigger: (Tile, String) -> Unit,
    on: Boolean = false,
) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.93f else 1f, label = "tile-press")
    val view = LocalView.current
    val hasHold = tile.holdAction != null
    val hasDouble = tile.doubleAction != null
    val fireOnDown = deck.fireOnDown && !hasHold && !hasDouble
    val currentTrigger by rememberUpdatedState(onTrigger)
    val currentHaptics by rememberUpdatedState(haptics)
    val currentSound by rememberUpdatedState(deck.clickSound)
    val currentTile by rememberUpdatedState(tile)

    fun feedback(long: Boolean = false) {
        if (currentHaptics) {
            view.performHapticFeedback(if (long) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.VIRTUAL_KEY)
        }
        if (currentSound && !long) view.playSoundEffect(SoundEffectConstants.CLICK)
    }

    // A live-data tile without actions is a display only: no press feedback, no "no action" error.
    val displayOnly = tile.widget != null && tile.action == null && !hasHold && !hasDouble
    val gestures = if (displayOnly) {
        Modifier
    } else if (fireOnDown) {
        Modifier.pointerInput(tile.id, true) {
            awaitEachGesture {
                awaitFirstDown()
                pressed = true
                feedback()
                currentTrigger(currentTile, "press")
                waitForUpOrCancellation()
                pressed = false
            }
        }
    } else {
        Modifier.pointerInput(tile.id, hasHold, hasDouble) {
            detectTapGestures(
                onDoubleTap = if (hasDouble) {
                    { _ -> currentTrigger(currentTile, "double") }
                } else null,
                onPress = {
                    pressed = true
                    feedback()
                    tryAwaitRelease()
                    pressed = false
                },
                onTap = { currentTrigger(currentTile, "press") },
                onLongPress = if (hasHold) {
                    { _ ->
                        feedback(long = true)
                        currentTrigger(currentTile, "hold")
                    }
                } else null,
            )
        }
    }

    val customOn = on && DeckNav.hasOnLook(tile)
    TileFace(
        tile = if (customOn) DeckNav.onFace(tile) else tile,
        deck = deck,
        pressed = pressed,
        outline = when {
            error -> ErrorRed
            on && !customOn -> LocalDeckColors.current.accent
            else -> null
        },
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (connected) 1f else 0.45f
            }
            .then(gestures)
            .semantics {
                if (!displayOnly) role = Role.Button
                contentDescription = tile.label.ifEmpty { tile.widget?.metric ?: tile.id } +
                    if (DeckNav.isToggle(tile)) (if (on) ", on" else ", off") else ""
            },
    )
}

private fun lerpToWhite(c: Color, t: Float = 0.18f) = Color(
    red = c.red + (1f - c.red) * t,
    green = c.green + (1f - c.green) * t,
    blue = c.blue + (1f - c.blue) * t,
    alpha = c.alpha,
)
