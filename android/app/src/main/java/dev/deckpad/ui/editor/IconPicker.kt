package dev.deckpad.ui.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.deckpad.ui.icons.MaterialIconSet

/**
 * Picks a tile icon: an emoji or short text, a built-in Material icon, or a picture from the
 * phone (uploaded to the PC, so it is part of the shared config and survives re-installs).
 */
@Composable
fun IconPickerDialog(
    current: String,
    uploading: Boolean,
    onPick: (String) -> Unit,
    onPickImage: (android.net.Uri) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by remember {
        mutableStateOf(
            when {
                current.startsWith("mi:") -> "icons"
                current.startsWith("img:") -> "image"
                else -> "emoji"
            },
        )
    }
    var query by remember { mutableStateOf("") }
    var text by remember { mutableStateOf(if (current.startsWith("mi:") || current.startsWith("img:")) "" else current) }
    val imageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            onPickImage(uri)
            onDismiss()
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = 620.dp),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Choose an icon", style = MaterialTheme.typography.titleLarge)
                ChoiceChips(
                    listOf("emoji" to "Emoji / text", "icons" to "Icons", "image" to "Image"),
                    selected = tab,
                ) { tab = it }

                when (tab) {
                    "emoji" -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = text, onValueChange = { text = it.take(8) }, singleLine = true,
                                label = { Text("Any emoji or short text") }, modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { onPick(text.trim()) }, enabled = text.isNotBlank()) { Text("Use") }
                        }
                        LazyVerticalGrid(GridCells.Adaptive(52.dp), Modifier.heightIn(max = 380.dp)) {
                            items(MaterialIconSet.emoji) { e ->
                                PickCell(onClick = { onPick(e) }) { Text(e, fontSize = 28.sp) }
                            }
                        }
                    }
                    "icons" -> {
                        OutlinedTextField(
                            value = query, onValueChange = { query = it }, singleLine = true,
                            label = { Text("Search, e.g. volume") }, modifier = Modifier.fillMaxWidth(),
                        )
                        val entries = MaterialIconSet.byName.entries.filter {
                            query.isBlank() || it.key.contains(query.trim().lowercase().replace(' ', '_'))
                        }
                        LazyVerticalGrid(GridCells.Adaptive(64.dp), Modifier.heightIn(max = 380.dp)) {
                            items(entries.toList(), key = { it.key }) { (name, vector) ->
                                PickCell(onClick = { onPick("mi:$name") }) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(vector, contentDescription = name, modifier = Modifier.padding(2.dp))
                                        Text(name.replace('_', ' '), fontSize = 9.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        Text(
                            "Pick a picture from this phone. It is resized to 256 px and stored on the PC, " +
                                "so it stays with your deck.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(
                            onClick = {
                                imageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            enabled = !uploading,
                        ) { Text(if (uploading) "Uploading…" else "Choose image") }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { onPick("") }) { Text("No icon") }
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
            }
        }
    }
}

@Composable
private fun PickCell(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.padding(3.dp).aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}
