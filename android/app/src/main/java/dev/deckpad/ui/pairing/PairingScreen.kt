package dev.deckpad.ui.pairing

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.deckpad.ui.DeckViewModel

@Composable
fun PairingScreen(vm: DeckViewModel) {
    val ui by vm.pairingUi.collectAsStateWithLifecycle()
    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let(vm::onQrScanned)
    }
    var showManual by rememberSaveable { mutableStateOf(false) }
    var host by rememberSaveable { mutableStateOf("127.0.0.1") }
    var port by rememberSaveable { mutableStateOf("8765") }
    var code by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("DeckPad Pro", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text(
            "Pair this phone with your PC",
            style = MaterialTheme.typography.titleMedium,
            color = Color(0xFFBBBBBB),
        )
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Step("1", "On the phone: Settings → About phone → tap Version/Build number 7 times, " +
                "then Developer options → turn on USB debugging.")
            Step("2", "Plug the phone into the PC and tap Allow on the \"Allow USB debugging?\" prompt " +
                "(tick \"Always allow from this computer\").")
            Step("3", "Start DeckPad Pro on the PC. The tray icon menu should say \"USB tunnel active\". " +
                "A pairing page with a QR code opens in your browser.")
            Step("4", "Tap Scan QR code below and point the camera at it.")
        }

        Button(
            onClick = {
                scanLauncher.launch(
                    ScanOptions()
                        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        .setPrompt("Scan the QR code on your PC's pairing page")
                        .setBeepEnabled(false)
                        .setOrientationLocked(false)
                )
            },
            enabled = !ui.busy,
            modifier = Modifier.widthIn(min = 240.dp).height(52.dp),
        ) { Text("Scan QR code", fontSize = 18.sp) }

        OutlinedButton(onClick = { showManual = !showManual }, enabled = !ui.busy) {
            Text(if (showManual) "Hide manual pairing" else "Enter code manually")
        }

        if (showManual) {
            Column(
                Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = host, onValueChange = { host = it }, singleLine = true,
                    label = { Text("PC address (127.0.0.1 = USB)") }, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = port, onValueChange = { port = it.filter(Char::isDigit).take(5) }, singleLine = true,
                    label = { Text("Port") }, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    value = code, onValueChange = { code = it.filter(Char::isDigit).take(6) }, singleLine = true,
                    label = { Text("6-digit code from the PC") }, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                Button(
                    onClick = { vm.pairManually(host, port, code) },
                    enabled = !ui.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Pair") }
            }
        }

        if (ui.busy) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.padding(6.dp))
                Text("Pairing…", color = Color.White)
            }
        }
        ui.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.widthIn(max = 520.dp))
        }
    }
}

@Composable
private fun Step(n: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text("$n.", color = Color(0xFF64B5F6), fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 8.dp))
        Text(text, color = Color(0xFFDDDDDD), fontSize = 14.sp)
    }
}
