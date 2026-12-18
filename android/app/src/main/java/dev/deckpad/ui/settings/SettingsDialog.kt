package dev.deckpad.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.deckpad.data.model.PairedPc
import dev.deckpad.data.net.ConnState
import dev.deckpad.data.net.prettyFingerprint
import dev.deckpad.ui.DeckViewModel
import dev.deckpad.ui.UiPrefs

@Composable
fun SettingsDialog(
    vm: DeckViewModel,
    pc: PairedPc,
    conn: ConnState,
    prefs: UiPrefs,
    onEditLayout: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmUnpair by remember { mutableStateOf(false) }
    var settingPin by remember { mutableStateOf(false) }
    val hasPin by vm.hasEditPin.collectAsStateWithLifecycle()

    if (settingPin) {
        PinDialog(
            title = "Set editing PIN",
            message = "The PIN is asked before the layout editor opens on this phone.",
            error = null,
            onSubmit = {
                vm.setEditPin(it)
                settingPin = false
            },
            onDismiss = { settingPin = false },
        )
        return
    }

    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text("Unpair from ${pc.name}?") },
            text = { Text("You will need a new pairing code from the PC to connect again.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmUnpair = false
                    onDismiss()
                    vm.unpair()
                }) { Text("Unpair") }
            },
            dismissButton = { TextButton(onClick = { confirmUnpair = false }) { Text("Cancel") } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(onClick = onEditLayout, modifier = Modifier.fillMaxWidth()) { Text("Edit layout") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (hasPin) "Editing is locked with a PIN" else "Editing is not locked", Modifier.weight(1f))
                    if (hasPin) {
                        TextButton(onClick = { vm.setEditPin(null) }) { Text("Remove") }
                    } else {
                        TextButton(onClick = { settingPin = true }) { Text("Set PIN") }
                    }
                }
                HorizontalDivider()
                Info("PC", pc.name)
                Info(
                    "Connection",
                    when (conn) {
                        is ConnState.Connected -> "Connected via ${conn.host}:${pc.port}"
                        is ConnState.Connecting -> "Connecting to ${conn.host}…"
                        is ConnState.Waiting -> "Retrying: ${conn.reason}"
                        is ConnState.Rejected -> conn.reason
                        ConnState.Idle -> "Idle"
                    },
                )
                Info("Addresses", pc.hosts.joinToString(", "))
                Info("PC fingerprint", prettyFingerprint(pc.fingerprint))
                HorizontalDivider()
                Toggle("Vibrate on press", prefs.haptics, vm::setHaptics)
                Toggle("Keep screen on", prefs.keepScreenOn, vm::setKeepScreenOn)
                Toggle("Full screen (hide system bars)", prefs.immersive, vm::setImmersive)
                HorizontalDivider()
                TextButton(onClick = { confirmUnpair = true }) {
                    Text("Unpair this phone", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun Info(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
