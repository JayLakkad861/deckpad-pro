package dev.deckpad.ui.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.deckpad.data.library.Answer
import dev.deckpad.domain.Keys
import dev.deckpad.ui.components.SelectChip
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.Radius
import dev.deckpad.ui.theme.Space
import kotlinx.coroutines.launch

/** Puts a shortcut together by tapping keys, or records it from the PC's keyboard. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeyPicker(current: List<String>, onPick: (List<String>) -> Unit, onDismiss: () -> Unit) {
    val deps = LocalPickerDeps.current
    val scope = rememberCoroutineScope()
    var keys by remember { mutableStateOf(Keys.ordered(current)) }
    var recording by remember { mutableStateOf(false) }
    var stopped by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val isRecording by rememberUpdatedState(recording)
    // The PC's keyboard is held back while it records, so leaving must end it.
    DisposableEffect(Unit) { onDispose { if (isRecording) deps.library.stopRecording() } }

    fun record() {
        recording = true
        stopped = false
        message = null
        scope.launch {
            when (val a = deps.library.recordKeys()) {
                is Answer.Ok -> if (a.value.isNotEmpty()) keys = Keys.ordered(a.value)
                else if (!stopped) message = "No keys were pressed on the PC. Try again."
                is Answer.Failed -> message = a.message
            }
            recording = false
        }
    }

    PickerFrame(
        title = "Choose keys", onBack = onDismiss, notice = message, leftWidth = 320.dp,
        left = {
            Column(
                Modifier.fillMaxWidth().clip(Radius.medium).background(Deck.colors.surface2).padding(Space.lg)
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                if (recording) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                        Text("Press the keys on the PC now", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("They only go to DeckPad. It stops by itself after 10 seconds.",
                        style = MaterialTheme.typography.labelMedium, color = Deck.colors.textMuted)
                } else {
                    Text(if (keys.isEmpty()) "No keys yet" else Keys.describe(keys), style = MaterialTheme.typography.titleLarge)
                    Text(if (keys.isEmpty()) "Tap keys on the right, or record them" else "Pressed together",
                        style = MaterialTheme.typography.labelMedium, color = Deck.colors.textMuted)
                }
            }
            if (recording) {
                OutlinedButton(onClick = { stopped = true; deps.library.stopRecording() }, Modifier.fillMaxWidth()) {
                    Text("Stop recording")
                }
            } else {
                OutlinedButton(onClick = ::record, enabled = deps.connected, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Keyboard, null, Modifier.size(20.dp))
                    Text(if (deps.connected) "Record on the PC" else "Record (PC offline)", Modifier.padding(start = Space.sm))
                }
            }
            Button(onClick = { onPick(keys) }, enabled = keys.isNotEmpty() && !recording, modifier = Modifier.fillMaxWidth()) {
                Text("Use these keys")
            }
            if (keys.isNotEmpty() && !recording) TextButton(onClick = { keys = emptyList() }) { Text("Clear") }
        },
        right = {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(Space.md),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                Keys.GROUPS.forEach { (name, group) ->
                    Text(name, style = MaterialTheme.typography.labelLarge, color = Deck.colors.textMuted,
                        modifier = Modifier.semantics { heading() })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        group.forEach { k ->
                            SelectChip(Keys.label(k), k in keys, Modifier.widthIn(min = 48.dp)) { keys = Keys.toggle(keys, k) }
                        }
                    }
                }
            }
        },
    )
}
