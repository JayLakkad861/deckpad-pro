package dev.deckpad.ui.picker

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.deckpad.data.library.Answer
import dev.deckpad.data.library.LibraryRepository
import dev.deckpad.data.library.map
import dev.deckpad.ui.components.EmptyState
import dev.deckpad.ui.components.IconOrLetter
import dev.deckpad.ui.components.PickRow
import dev.deckpad.ui.components.SkeletonRows
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Space

/** One thing that is on the PC right now. */
data class LiveItem(val id: String, val name: String, val detail: String = "", val image: ImageBitmap? = null)

enum class LiveKind(val title: String, val hint: String, val icon: ImageVector, val nothing: String, val nothingText: String) {
    SOUND(
        "Sound output", "Speakers and headphones that are connected now. The tile sends the PC's sound there.",
        Icons.Filled.Headphones, "No sound outputs", "Plug in or switch on your speakers or headphones, then refresh.",
    ),
    WINDOW(
        "Choose an app", "Apps with an open window, the one in front first. Open the app on the PC if it is missing.",
        Icons.Filled.DesktopWindows, "No open windows", "Open the app on the PC, then refresh.",
    ),
    MEDIA(
        "Choose a media app", "Apps that have something to play now. Start a song or video on the PC if yours is missing.",
        Icons.Filled.MusicNote, "Nothing is playing", "Start a song or video on the PC, then refresh.",
    ),
}

private suspend fun load(kind: LiveKind, library: LibraryRepository): Answer<List<LiveItem>> {
    fun image(png: String?) = LibraryRepository.decode(LibraryRepository.bytesOf(png))
    return when (kind) {
        LiveKind.SOUND -> library.soundOutputs().map { l -> l.map { LiveItem(it.id, it.name, if (it.default) "In use now" else "") } }
        LiveKind.WINDOW -> library.openWindows().map { l ->
            l.map { LiveItem(it.app, it.name.ifEmpty { it.app }, it.title, image(it.png)) }
        }
        LiveKind.MEDIA -> library.mediaApps().map { l ->
            l.map {
                val state = if (it.playing) "Playing" else "Paused"
                LiveItem(it.app, it.name, if (it.title.isEmpty()) state else "$state: ${it.title}", image(it.png))
            }
        }
    }
}

/** Sound outputs, open windows and media apps. [onManual] = type the name instead; null hides it. */
@Composable
fun LivePicker(kind: LiveKind, current: String, onManual: (() -> Unit)? = null, onPick: (LiveItem) -> Unit, onDismiss: () -> Unit) {
    val deps = LocalPickerDeps.current
    var items by remember { mutableStateOf<Answer<List<LiveItem>>?>(null) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(deps.connected, round) { if (deps.connected) items = load(kind, deps.library) }

    PickerFrame(
        title = kind.title, onBack = onDismiss,
        left = {
            Text(kind.hint, style = MaterialTheme.typography.bodyMedium, color = Deck.colors.textMuted)
            LeftButton(Icons.Filled.Refresh, "Refresh", deps.connected) { items = null; round++ }
            if (onManual != null) LeftButton(Icons.Filled.Edit, "Enter name manually", onClick = onManual)
        },
        right = {
            when (val a = items) {
                null -> if (deps.connected) SkeletonRows(4) else EmptyState(Icons.Filled.CloudOff, "Not connected to the PC",
                    "This list comes from the PC. It appears as soon as the phone is connected.")
                is Answer.Failed -> EmptyState(Icons.Filled.CloudOff, "Can't get the list", a.message, "Try again") { items = null; round++ }
                is Answer.Ok -> if (a.value.isEmpty()) EmptyState(kind.icon, kind.nothing, kind.nothingText) else {
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(Space.sm)) {
                        items(a.value, key = { it.id }) { item ->
                            PickRow(
                                item.name, item.detail, item.id.equals(current, ignoreCase = true), { onPick(item) },
                                icon = {
                                    if (kind == LiveKind.SOUND) Icon(kind.icon, null, Modifier.size(28.dp), tint = Deck.colors.accent)
                                    else IconOrLetter(item.image, item.name, 40.dp)
                                },
                            )
                        }
                    }
                }
            }
        },
    )
}
