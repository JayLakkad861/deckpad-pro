package dev.deckpad.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/** Whether the system bars are hidden (the "Full screen" setting). */
val LocalImmersive = staticCompositionLocalOf { true }

/**
 * The area screens keep clear of. While the system bars are hidden they do not count: Android shows them for a
 * moment with every dialog, and the screen behind it would jump aside.
 */
val screenInsets: WindowInsets
    @Composable get() = if (LocalImmersive.current) WindowInsets.displayCutout.union(WindowInsets.ime) else WindowInsets.safeDrawing
