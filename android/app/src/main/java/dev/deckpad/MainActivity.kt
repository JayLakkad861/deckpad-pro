package dev.deckpad

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.deckpad.data.model.PairedPc
import dev.deckpad.data.model.ThemeSpec
import dev.deckpad.data.net.ConnState
import dev.deckpad.ui.DeckMessage
import dev.deckpad.ui.DeckViewModel
import dev.deckpad.ui.PairedLoad
import dev.deckpad.ui.components.EmptyState
import dev.deckpad.ui.components.LocalImmersive
import dev.deckpad.ui.components.screenInsets
import dev.deckpad.ui.dashboard.DashboardScreen
import dev.deckpad.ui.deck.DeckScreen
import dev.deckpad.ui.deck.EditRequest
import dev.deckpad.ui.deck.LocalIconCache
import dev.deckpad.ui.deck.LocalVitals
import dev.deckpad.ui.deck.arriving
import dev.deckpad.ui.editor.EditorScreen
import dev.deckpad.ui.editor.EditorViewModel
import dev.deckpad.ui.onboarding.ConnectStep
import dev.deckpad.ui.onboarding.SetupSteps
import dev.deckpad.ui.picker.LocalPickerDeps
import dev.deckpad.ui.picker.PickerDeps
import dev.deckpad.ui.profiles.ProfilesScreen
import dev.deckpad.ui.settings.CheckPin
import dev.deckpad.ui.settings.SettingsScreen
import dev.deckpad.ui.settings.SettingsTab
import dev.deckpad.ui.shell.AppShell
import dev.deckpad.ui.shell.Screen
import dev.deckpad.ui.theme.Deck
import dev.deckpad.ui.theme.DeckPadTheme
import dev.deckpad.ui.theme.Motion
import dev.deckpad.ui.theme.Space
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: DeckViewModel by viewModels()
    private val editor: EditorViewModel by viewModels()
    private var immersive = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // The background reaches behind the camera; the content keeps clear of it.
            window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        }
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
            val conn by vm.connState.collectAsStateWithLifecycle()
            val connected = conn is ConnState.Connected
            val pickers = remember(connected) { PickerDeps(container.library, connected) }
            CompositionLocalProvider(LocalIconCache provides icons, LocalVitals provides vitals, LocalPickerDeps provides pickers) {
                DeckPadTheme(theme) {
                    CompositionLocalProvider(LocalImmersive provides prefs.immersive) { AppRoot(vm, editor) }
                }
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
    val setup by vm.setupOpen.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val toasts = remember { SnackbarHostState() }
    var afterPin by remember { mutableStateOf<(() -> Unit)?>(null) }
    // What changes the deck goes through here: it asks for the PIN first when there is one.
    val guarded: (() -> Unit) -> Unit = { run -> if (vm.locked) afterPin = run else run() }

    LaunchedEffect(Unit) {
        merge(vm.messages, editor.messages.map { DeckMessage(it) }).collect { m ->
            val answer = toasts.showSnackbar(m.text, m.undo?.let { "Undo" }, withDismissAction = m.undo == null,
                duration = if (m.undo != null) SnackbarDuration.Long else SnackbarDuration.Short)
            if (answer == SnackbarResult.ActionPerformed) m.undo?.invoke()
        }
    }

    Box(Modifier.fillMaxSize().background(Deck.colors.bg)) {
        val pc = (paired as? PairedLoad.Ready)?.pc
        when {
            paired == PairedLoad.Loading || setup == null -> Unit
            pc == null -> ConnectStep(vm)
            conn is ConnState.Rejected -> EmptyState(Icons.Filled.LinkOff, "Not paired any more", (conn as ConnState.Rejected).reason, "Pair again") { vm.unpair() }
            editor.state != null -> Box(Modifier.fillMaxSize().arriving()) { EditorScreen(editor, connected = conn is ConnState.Connected) }
            setup == true -> SetupSteps(vm)
            else -> MainScreens(vm, pc, guarded) { at ->
                guarded { scope.launch { vm.settled()?.let { editor.begin(it, vm.shownProfileId.value, at) } } }
            }
        }
        SnackbarHost(toasts, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(screenInsets).padding(bottom = Space.lg).widthIn(max = 480.dp))
    }

    afterPin?.let { run ->
        CheckPin(vm, "Editing is locked", "Enter the PIN to change the deck.", onDismiss = { afterPin = null }) {
            afterPin = null
            run()
        }
    }
}

@Composable
private fun MainScreens(vm: DeckViewModel, pc: PairedPc, guarded: (() -> Unit) -> Unit, onEdit: (EditRequest) -> Unit) {
    var screen by rememberSaveable { mutableStateOf(Screen.DECK) }
    var rail by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(SettingsTab.THEME) }
    // Each screen comes back as it was left: the deck on its page, lists where they were scrolled to.
    val kept = rememberSaveableStateHolder()
    AppShell(screen, { screen = it }, rail, { rail = false }, { onEdit(EditRequest()) }) {
        Crossfade(screen, animationSpec = Motion.small(), label = "screen") { shown ->
            kept.SaveableStateProvider(shown.name) {
                when (shown) {
                    Screen.DECK -> DeckScreen(vm, pc, onMenu = { rail = true }, onEdit = onEdit, guarded = guarded, onConnection = {
                        tab = SettingsTab.PC
                        screen = Screen.SETTINGS
                    })
                    Screen.DASHBOARD -> DashboardScreen(vm, guarded)
                    Screen.PROFILES -> ProfilesScreen(vm, guarded = guarded, onEdit = onEdit, onOpen = {
                        vm.pickProfile(it.id)
                        screen = Screen.DECK
                    })
                    Screen.SETTINGS -> SettingsScreen(vm, pc, tab, { tab = it }, guarded)
                }
            }
        }
    }
}
