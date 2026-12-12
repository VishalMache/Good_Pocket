package com.runway.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Fades and lifts into place the first time it is seen. [order] staggers neighbours. */
@Composable
fun Modifier.appear(order: Int = 0): Modifier {
    var seen by rememberSaveable { mutableStateOf(false) }
    val shown = remember { Animatable(if (seen) 1f else 0f) }
    LaunchedEffect(Unit) {
        shown.animateTo(1f, tween(420, delayMillis = order.coerceIn(0, 8) * 60, easing = Motion.easing))
        seen = true
    }
    return graphicsLayer {
        alpha = shown.value
        translationY = (1f - shown.value) * 24.dp.toPx()
    }
}

/** Gives a little under the finger and springs back. Share [source] with the clickable. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.95f else 1f,
        spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** A share of something that grows from nothing when it first shows, then follows changes. */
@Composable
fun grow(target: Float, millis: Int = 700, delay: Int = 0): Float {
    val value = remember { Animatable(0f) }
    LaunchedEffect(target) { value.animateTo(target, tween(millis, delay, Motion.easing)) }
    return value.value
}
