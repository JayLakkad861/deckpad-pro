package dev.deckpad

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.deckpad.data.model.ThemeSpec
import dev.deckpad.data.net.ConnState
import dev.deckpad.ui.DeckViewModel
import dev.deckpad.ui.PairedLoad
import dev.deckpad.ui.deck.DeckScreen
import dev.deckpad.ui.deck.LocalIconCache
import dev.deckpad.ui.deck.LocalVitals
import dev.deckpad.ui.editor.EditorScreen
import dev.deckpad.ui.editor.EditorViewModel
import dev.deckpad.ui.pairing.PairingScreen
import dev.deckpad.ui.settings.PinDialog
import dev.deckpad.ui.theme.DeckPadTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: DeckViewModel by viewModels()
    private val editor: EditorViewModel by viewModels()
    private var immersive = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val container = (application as DeckPadApp).container
        val icons = container.icons
        val vitals = container.connection.vitals
        setContent {
            val prefs by vm.prefs.collectAsStateWithLifecycle()
            val config by vm.config.collectAsStateWithLifecycle()
            // While editing, the draft's theme is shown so theme changes preview live.
            val theme = editor.state?.draft?.deck?.theme ?: config?.deck?.theme ?: ThemeSpec()
            LaunchedEffect(prefs.keepScreenOn) { applyKeepScreenOn(prefs.keepScreenOn) }
            LaunchedEffect(prefs.immersive) {
                immersive = prefs.immersive
                applyImmersive()
            }
            CompositionLocalProvider(LocalIconCache provides icons, LocalVitals provides vitals) {
                DeckPadTheme(theme) { AppRoot(vm, editor) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.setForeground(true)
    }

    override fun onStop() {
        vm.setForeground(false)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive() // dialogs and the notification shade can bring the bars back
    }

    private fun applyKeepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun applyImmersive() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (immersive) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
private fun AppRoot(vm: DeckViewModel, editor: EditorViewModel) {
    val paired by vm.paired.collectAsStateWithLifecycle()
    val conn by vm.connState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var pinForPage by remember { mutableStateOf<Int?>(null) }
    var pinError by remember { mutableStateOf<String?>(null) }

    when (val p = paired) {
        PairedLoad.Loading -> Box(Modifier.fillMaxSize().background(Color.Black))
        is PairedLoad.Ready -> {
            val pc = p.pc
            when {
                pc == null -> PairingScreen(vm)
                editor.state != null -> EditorScreen(editor, connected = conn is ConnState.Connected)
                else -> DeckScreen(vm, pc, onEdit = { page ->
                    val cfg = vm.config.value
                    if (cfg != null) {
                        if (vm.hasEditPin.value) {
                            pinError = null
                            pinForPage = page
                        } else {
                            editor.begin(cfg, vm.shownProfileId.value, page)
                        }
                    }
                })
            }
        }
    }

    pinForPage?.let { page ->
        PinDialog(
            title = "Editing is locked",
            message = "Enter the PIN to edit the layout.",
            error = pinError,
            onSubmit = { pin ->
                scope.launch {
                    val cfg = vm.config.value
                    if (vm.checkEditPin(pin) && cfg != null) {
                        pinForPage = null
                        editor.begin(cfg, vm.shownProfileId.value, page)
                    } else {
                        pinError = "Wrong PIN"
                    }
                }
            },
            onDismiss = { pinForPage = null },
        )
    }
}
