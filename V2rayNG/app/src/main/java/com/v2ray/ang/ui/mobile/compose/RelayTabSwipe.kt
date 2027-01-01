package com.v2ray.ang.ui.mobile.compose

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max

internal fun relaySwipeStep(dx: Float, dy: Float, threshold: Float, rtl: Boolean): Int {
    if (abs(dx) < threshold || abs(dx) <= abs(dy) * 1.25f) return 0
    return if ((dx < 0f) != rtl) 1 else -1
}

internal fun <T> adjacentRelayTab(tabs: List<T>, current: T, step: Int): T? {
    val index = tabs.indexOf(current)
    return if (index >= 0 && step in listOf(-1, 1)) tabs.getOrNull(index + step) else null
}

/** Catalog filters arbitrate before row gestures. The lower tabs let child controls consume first. */
@Composable
internal fun Modifier.relayTabSwipe(
    enabled: Boolean = true,
    priority: Boolean = false,
    onStep: (Int) -> Unit,
): Modifier {
    if (!enabled) return this
    val density = LocalDensity.current
    val layout = LocalLayoutDirection.current
    val view = LocalView.current
    val edge = with(density) { 24.dp.toPx() }
    val threshold = with(density) { 56.dp.toPx() }
    val left = max(edge, WindowInsets.systemGestures.getLeft(density, layout).toFloat())
    val right = max(edge, WindowInsets.systemGestures.getRight(density, layout).toFloat())
    val bottom = max(edge, WindowInsets.systemGestures.getBottom(density).toFloat())
    val travel = with(density) { 56.dp.toPx() }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val translation by animateFloatAsState(
        dragOffset, if (dragOffset == 0f) spring(dampingRatio = 0.94f, stiffness = 520f) else snap(),
        label = "tab swipe",
    )
    var originX by remember { mutableFloatStateOf(0f) }
    var originY by remember { mutableFloatStateOf(0f) }
    val action by rememberUpdatedState(onStep)
    return onGloballyPositioned {
        originX = it.positionInWindow().x
        originY = it.positionInWindow().y
    }.pointerInput(view, left, right, bottom, threshold, layout, priority, travel) {
        val pass = if (priority) PointerEventPass.Initial else PointerEventPass.Main
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = pass)
            val x = originX + down.position.x
            if (x <= left || x >= view.width - right || originY + down.position.y >= view.height - bottom) {
                return@awaitEachGesture
            }
            var horizontal = false
            try {
                while (true) {
                    val event = awaitPointerEvent(pass)
                    val point = event.changes.singleOrNull { it.id == down.id } ?: break
                    if (event.changes.count { it.pressed } > 1 || point.isConsumed) break
                    val delta = point.position - down.position
                    if (!horizontal && abs(delta.y) >= viewConfiguration.touchSlop &&
                        abs(delta.x) <= abs(delta.y) * 1.25f
                    ) break
                    if (!horizontal && abs(delta.x) >= viewConfiguration.touchSlop &&
                        abs(delta.x) > abs(delta.y) * 1.25f
                    ) horizontal = true
                    if (horizontal) {
                        point.consume()
                        val distance = abs(delta.x)
                        dragOffset = delta.x * travel / (travel + distance)
                    }
                    if (!point.pressed) {
                        if (horizontal) {
                            val step = relaySwipeStep(delta.x, delta.y, threshold, layout == LayoutDirection.Rtl)
                            if (step != 0) action(step)
                        }
                        break
                    }
                }
            } finally {
                dragOffset = 0f
            }
        }
    }.graphicsLayer { translationX = translation }
}
