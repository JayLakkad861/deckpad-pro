package dev.deckpad.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.deckpad.data.model.Page
import dev.deckpad.domain.LayoutOps
import dev.deckpad.ui.theme.Space

/** Page name, grid size, order, and delete. */
@Composable
fun PageDialog(vm: EditorViewModel, page: Page, index: Int, pageCount: Int, onDismiss: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"${page.name}\"?") },
            text = { Text("Its ${page.tiles.size} tiles are deleted too. You can still undo before saving.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deletePage()
                    confirmDelete = false
                    onDismiss()
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
        return
    }
    // Two columns side by side, so everything is in view on a phone held sideways.
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 680.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Page settings") },
        text = {
            Row(Modifier.verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.xl)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    OutlinedTextField(
                        value = page.name, onValueChange = vm::renamePage, singleLine = true,
                        label = { Text("Page name") }, modifier = Modifier.fillMaxWidth(),
                    )
                    SwitchRow(
                        "Folder page", page.folder,
                        hint = "Hidden from swiping; a tile with the \"Open folder\" action opens it",
                    ) { vm.setPageFolder(it) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Stepper("Rows", page.rows, 1, LayoutOps.MAX_GRID) { vm.setGrid(it, page.cols) }
                    Stepper("Columns", page.cols, 1, LayoutOps.MAX_GRID) { vm.setGrid(page.rows, it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        OutlinedButton(onClick = { vm.movePage(-1) }, enabled = index > 0) { Text("Move left") }
                        OutlinedButton(onClick = { vm.movePage(1) }, enabled = index < pageCount - 1) { Text("Move right") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = {
            TextButton(onClick = { confirmDelete = true }, enabled = pageCount > 1) {
                Text("Delete page", color = MaterialTheme.colorScheme.error)
            }
        },
    )
}
