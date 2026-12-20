package dev.deckpad.ui.deck

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.deckpad.data.model.DeckSettings
import dev.deckpad.data.model.Page
import dev.deckpad.ui.theme.Radius
import kotlin.math.roundToInt

/** A page as it looks on this phone, drawn small. Purely a picture: it can't be touched and says nothing to screen readers. */
@Composable
fun MiniDeck(page: Page, deck: DeckSettings, modifier: Modifier = Modifier, moving: Boolean = false) {
    Layout(
        modifier = modifier.clip(Radius.medium).clipToBounds().clearAndSetSemantics { },
        content = {
            Box {
                DeckBackground(deck.backdrop, moving = moving)
                TileGrid(page, deck.tileSpacing.dp, deck.tileAspect, Modifier.fillMaxSize().padding(deck.pagePadding.dp)) { TileFace(it, deck) }
            }
        },
    ) { measurables, constraints ->
        // Laid out as wide as the real deck, then scaled down, so sizes in dp keep their proportions.
        val fullWidth = maxOf(760.dp.roundToPx(), constraints.maxWidth)
        val width = constraints.maxWidth
        val scale = width.toFloat() / fullWidth
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else (width * 0.4f).roundToInt()
        val p = measurables.first().measure(Constraints.fixed(fullWidth, (height / scale).roundToInt()))
        layout(width, height) {
            p.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
            }
        }
    }
}
