package com.runway.app.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** One set of timings for the whole app: things arrive gently and leave quickly. */
object Motion {
    val easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    private const val IN = 320
    private const val OUT = 200

    private fun <T> enter() = tween<T>(IN, easing = easing)
    private fun <T> exit() = tween<T>(OUT, easing = easing)

    // Going deeper: the new screen comes from the right.
    val push: EnterTransition = slideInHorizontally(enter()) { it / 5 } + fadeIn(enter())
    val pushedBack: ExitTransition = slideOutHorizontally(enter()) { -it / 12 } + fadeOut(exit())

    // Going back: the reverse.
    val pop: EnterTransition = slideInHorizontally(enter()) { -it / 12 } + fadeIn(enter())
    val popped: ExitTransition = slideOutHorizontally(exit()) { it / 5 } + fadeOut(exit())

    // Adding something: it rises from the bottom, like a sheet.
    val rise: EnterTransition = slideInVertically(enter()) { it / 4 } + fadeIn(enter())
    val sink: ExitTransition = slideOutVertically(exit()) { it / 4 } + fadeOut(exit())

    /** Switching tabs: fade through, with no sideways movement. */
    fun tab(): ContentTransform =
        (fadeIn(tween(210, delayMillis = 60)) + scaleIn(tween(210, delayMillis = 60), initialScale = 0.985f))
            .togetherWith(fadeOut(tween(60)))

    fun step(forward: Boolean): ContentTransform =
        (slideInHorizontally(enter()) { if (forward) it / 4 else -it / 4 } + fadeIn(enter()))
            .togetherWith(slideOutHorizontally(exit()) { if (forward) -it / 4 else it / 4 } + fadeOut(exit()))
}

/** Counts from the old amount to the new one so a change is noticed. */
@Composable
fun animatedAmount(target: Long): Long {
    var shown by remember { mutableLongStateOf(0L) }
    LaunchedEffect(target) {
        val start = shown
        if (start != target) {
            animate(0f, 1f, animationSpec = tween(700, easing = Motion.easing)) { fraction, _ ->
                // Whole rupees while moving, so the decimals do not flicker.
                shown = (start + ((target - start) * fraction.toDouble()).toLong()) / 100 * 100
            }
            shown = target
        }
    }
    return shown
}
