package dev.deckpad.ui.deck

import android.view.HapticFeedbackConstants
import android.view.SoundEffectConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import dev.deckpad.domain.TileLooks
import dev.deckpad.ui.icons.MaterialIconSet
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.LocalDeckColors
import dev.deckpad.ui.theme.Motion
import dev.deckpad.ui.theme.contentColorFor
import dev.deckpad.ui.theme.parseHexColor
import kotlinx.coroutines.launch

val LocalIconCache = staticCompositionLocalOf<IconCache?> { null }

/** How a tile looks (no input handling). Used by the deck and by the editor. */
@Composable
fun TileFace(
    tile: Tile,
    deck: DeckSettings,
    modifier: Modifier = Modifier,
    pressed: Boolean = false,
    outline: Color? = null,
    /** Switched on: without a colour of its own, the whole tile is in the accent. */
    on: Boolean = false,
    /** Shows a wave for the presses it reports. */
    touches: MutableInteractionSource? = null,
) {
    val theme = LocalDeckColors.current
    val shape = RoundedCornerShape((if (tile.radius >= 0) tile.radius else deck.tileRadius).dp)
    val style = tile.style.ifEmpty { deck.tileStyle }
    val lit = on && DeckNav.lightsUp(tile, deck)
    val bg = if (lit) theme.accent else parseHexColor(tile.bg, theme.tile)
    val look = TileLooks.of(
        style = style,
        bg = if (pressed && tile.pressedBg.isNotBlank()) parseHexColor(tile.pressedBg, bg) else bg,
        bg2 = if (lit || tile.bg2.isBlank() || (pressed && tile.pressedBg.isNotBlank())) null else parseHexColor(tile.bg2, bg),
        text = if (lit) contentColorFor(theme.accent) else parseHexColor(tile.fg, theme.text), behind = backdropColor(deck.backdrop), accent = theme.accent,
        own = lit || tile.bg.isNotBlank(), pressed = pressed && tile.pressedBg.isBlank(),
    )
    val fg = look.text
    val border = when {
        outline != null -> Modifier.border(3.dp, outline, shape)
        tile.borderWidth > 0 -> Modifier.border(tile.borderWidth.dp, parseHexColor(tile.border, theme.accent), shape)
        look.edgeWidth > 0f -> Modifier.border(look.edgeWidth.dp, Brush.verticalGradient(listOf(look.edgeTop, look.edgeBottom)), shape)
        else -> Modifier
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize().clip(shape)
            .background(Brush.verticalGradient(listOf(look.top, look.bottom)), shape).then(border)
            .then(if (touches != null) Modifier.indication(touches, ripple(color = fg)) else Modifier),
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

/** A soft light around a tile, [reach] wide. A few rings instead of a blur: old phones can't blur quickly. */
private fun Modifier.glow(color: Color, radius: Float) = drawBehind {
    val step = 2.dp.toPx()
    val corner = radius.dp.toPx().coerceAtMost(size.minDimension / 2)
    for (i in 0 until 6) {
        val out = step * (i + 0.5f)
        drawRoundRect(
            color.copy(alpha = 0.35f * (1f - i / 6f)), Offset(-out, -out), Size(size.width + out * 2, size.height + out * 2),
            CornerRadius(corner + out), Stroke(step + 0.5f),
        )
    }
}

/** What a tile can do. The deck makes it once, so that a change in one tile doesn't redraw the others. */
class TileEvents(val trigger: (Tile, String) -> Unit, val options: (Tile) -> Unit)

/**
 * A deck button. Tap = "press"; double tap = "double" when it has a doubleAction (only then do single taps wait to rule
 * out a second tap). A long press opens the tile's menu, or runs its holdAction when it has one.
 * With deck.fireOnDown (and no hold or double action) it fires as soon as the finger touches.
 * [on] = a toggle tile that is switched on: drawn with its "on" look, or outlined in the accent.
 */
@Composable
fun TileView(tile: Tile, deck: DeckSettings, connected: Boolean, haptics: Boolean, error: Boolean, events: TileEvents, on: Boolean = false) {
    var pressed by remember { mutableStateOf(false) }
    val scale = remember { Animatable(1f) }
    LaunchedEffect(pressed) {
        if (pressed) scale.animateTo(0.93f, tween(Motion.PRESS)) else scale.animateTo(1f, Motion.drop())
    }
    val solid by animateFloatAsState(if (connected) 1f else 0.45f, Motion.sheetIn(), label = "connected")
    // A press that failed shakes the tile once, besides the red outline.
    val shake = remember { Animatable(0f) }
    LaunchedEffect(error) {
        if (error) shake.animateTo(0f, keyframes {
            durationMillis = 300
            -6f at 60
            6f at 140
            -3f at 220
        })
    }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val touches = remember { MutableInteractionSource() }
    val hasHold = tile.holdAction != null
    val hasDouble = tile.doubleAction != null
    val fireOnDown = deck.fireOnDown && !hasHold && !hasDouble
    val currentHaptics by rememberUpdatedState(haptics)
    val currentSound by rememberUpdatedState(deck.clickSound)
    val currentRipple by rememberUpdatedState(deck.ripple)
    val currentEvents by rememberUpdatedState(events)
    val currentTile by rememberUpdatedState(tile)

    fun feedback(long: Boolean = false) {
        if (currentHaptics) {
            view.performHapticFeedback(if (long) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.VIRTUAL_KEY)
        }
        if (currentSound && !long) view.playSoundEffect(SoundEffectConstants.CLICK)
    }

    fun wave(at: Offset): PressInteraction.Press? =
        if (currentRipple) PressInteraction.Press(at).also { scope.launch { touches.emit(it) } } else null

    fun end(wave: PressInteraction.Press?) {
        if (wave != null) scope.launch { touches.emit(PressInteraction.Release(wave)) }
    }

    // A live-data tile without actions is a display only: no press feedback, no "no action" error.
    val displayOnly = tile.widget != null && tile.action == null && !hasHold && !hasDouble
    val gestures = if (fireOnDown && !displayOnly) {
        Modifier.pointerInput(tile.id, true) {
            awaitEachGesture {
                val down = awaitFirstDown()
                pressed = true
                feedback()
                val wave = wave(down.position)
                currentEvents.trigger(currentTile, "press")
                waitForUpOrCancellation()
                end(wave)
                pressed = false
            }
        }
    } else {
        Modifier.pointerInput(tile.id, hasHold, hasDouble, displayOnly) {
            detectTapGestures(
                onDoubleTap = if (hasDouble) {
                    { _ -> currentEvents.trigger(currentTile, "double") }
                } else null,
                onPress = { at ->
                    if (!displayOnly) {
                        pressed = true
                        feedback()
                        val wave = wave(at)
                        tryAwaitRelease()
                        end(wave)
                        pressed = false
                    }
                },
                onTap = { if (!displayOnly) currentEvents.trigger(currentTile, "press") },
                onLongPress = {
                    feedback(long = true)
                    if (hasHold) currentEvents.trigger(currentTile, "hold") else currentEvents.options(currentTile)
                },
            )
        }
    }

    val face = if (on) DeckNav.onFace(tile) else tile
    val accent = LocalDeckColors.current.accent
    val radius = (if (tile.radius >= 0) tile.radius else deck.tileRadius).toFloat()
    TileFace(
        tile = face,
        deck = deck,
        pressed = pressed,
        outline = when {
            error -> Deck.colors.error
            on && !DeckNav.lightsUp(face, deck) && (face.bg.isBlank() || !DeckNav.hasOnLook(tile)) -> accent
            else -> null
        },
        on = on,
        touches = if (deck.ripple) touches else null,
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                alpha = solid
                translationX = shake.value.dp.toPx()
            }
            .then(if (on && deck.glow) Modifier.glow(accent, radius) else Modifier)
            .then(gestures)
            .spoken(replace = tile.widget == null) {
                if (tile.widget == null) contentDescription = tile.label.ifEmpty { "Tile without a name" }
                if (DeckNav.isToggle(tile)) stateDescription = if (on) "On" else "Off"
                if (!displayOnly) {
                    role = Role.Button
                    onClick { currentEvents.trigger(currentTile, "press"); true }
                }
                customActions = listOf(CustomAccessibilityAction("Tile menu") { currentEvents.options(currentTile); true })
            },
    )
}

/** A plain tile is read by its name once; a live-data tile keeps the values drawn inside it. */
private fun Modifier.spoken(replace: Boolean, properties: SemanticsPropertyReceiver.() -> Unit): Modifier =
    if (replace) clearAndSetSemantics(properties) else semantics(mergeDescendants = true, properties)
