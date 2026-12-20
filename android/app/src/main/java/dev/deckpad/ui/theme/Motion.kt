package dev.deckpad.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * One rhythm for the whole app. Android's "Remove animations" makes every one of these end at once (Compose follows it
 * by itself); things that move on their own must also ask [reducedMotion].
 */
object Motion {
    const val PRESS = 90
    const val SMALL = 150
    const val SHEET_IN = 260
    const val SHEET_OUT = 180

    /** A needle on its way to the next value. */
    const val VALUE = 500

    /** Things that arrive slow down, things that leave speed up. */
    val arrive = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val leave = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    fun <T> small(): FiniteAnimationSpec<T> = tween(SMALL)
    fun <T> sheetIn(): FiniteAnimationSpec<T> = tween(SHEET_IN, easing = arrive)
    fun <T> sheetOut(): FiniteAnimationSpec<T> = tween(SHEET_OUT, easing = leave)
    fun <T> drop(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)
}

@Composable
fun reducedMotion(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}
