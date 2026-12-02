package com.v2ray.ang.ui.mobile.compose

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import kotlin.math.abs
import kotlin.math.max

@Composable
internal fun relayGesturesEnabled(): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val enabled by produceState(MmkvManager.decodeSettingsBool(AppConfig.PREF_RELAY_GESTURES, true), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = MmkvManager.decodeSettingsBool(AppConfig.PREF_RELAY_GESTURES, true)
        }
    }
    return enabled
}

@Composable
internal fun RelayPullRefresh(
    enabled: Boolean, refreshing: Boolean, palette: GlassPalette, onRefresh: () -> Unit,
    modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit,
) {
    var pull by remember { mutableFloatStateOf(0f) }
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    val action by rememberUpdatedState(onRefresh)
    val canPull by rememberUpdatedState(enabled && !refreshing)
    LaunchedEffect(enabled, refreshing) { if (!canPull) pull = 0f }
    val connection = remember(threshold) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0 || pull <= 0) return Offset.Zero
                val consumed = available.y.coerceAtLeast(-pull)
                pull += consumed
                return Offset(0f, consumed)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!canPull || source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
                pull = (pull + available.y).coerceAtMost(threshold * 1.5f)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull == 0f) return Velocity.Zero
                val refresh = canPull && pull >= threshold
                pull = 0f
                if (refresh) action()
                return Velocity(0f, available.y)
            }
        }
    }
    Box(modifier.then(if (enabled) Modifier.nestedScroll(connection) else Modifier)) {
        content()
        RelayRefreshIndicator(refreshing, { pull / threshold }, palette, Modifier.align(Alignment.TopCenter))
    }
}

@Composable
internal fun RelayRefreshIndicator(
    refreshing: Boolean, progress: () -> Float, palette: GlassPalette, modifier: Modifier = Modifier,
) {
    if (!refreshing && progress() <= 0f) return
    Surface(modifier.padding(top = 5.dp), shape = GlassCardShape, color = palette.surfaceTop, shadowElevation = 2.dp) {
        val indicator = Modifier.padding(7.dp).size(18.dp)
        if (refreshing) CircularProgressIndicator(indicator, color = palette.accent, strokeWidth = 2.dp)
        else CircularProgressIndicator(progress = { progress().coerceIn(0f, 1f) },
            modifier = indicator, color = palette.accent, strokeWidth = 2.dp)
    }
}

@Composable
internal fun RelayRowSwipe(
    enabled: Boolean, canSwipeRight: Boolean, palette: GlassPalette,
    onSwipeLeft: () -> Unit, onSwipeRight: () -> Unit, leftIcon: Int, rightIcon: Int, canSwipeLeft: Boolean = true, content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    val view = LocalView.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val guard = with(density) { 24.dp.toPx() }
    val left = max(guard, WindowInsets.systemGestures.getLeft(density, direction).toFloat())
    val right = max(guard, WindowInsets.systemGestures.getRight(density, direction).toFloat())
    val threshold = with(density) { 56.dp.toPx() }
    val limit = with(density) { 84.dp.toPx() }
    var origin by remember { mutableFloatStateOf(0f) }
    var offset by remember { mutableFloatStateOf(0f) }
    val leftAction by rememberUpdatedState(onSwipeLeft)
    val rightAction by rememberUpdatedState(onSwipeRight)
    val leftAllowed by rememberUpdatedState(canSwipeLeft)
    val rightAllowed by rememberUpdatedState(canSwipeRight)
    val settling by animateFloatAsState(if (offset == 0f) 0f else offset,
        animationSpec = tween(if (offset == 0f) 180 else 0), label = "relay row swipe")
    Box(Modifier.clip(GlassCardShape).onGloballyPositioned { origin = it.positionInWindow().x }
        .pointerInput(view, left, right, threshold, limit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val x = origin + down.position.x
                if (x <= left || x >= view.width - right) return@awaitEachGesture
                val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, delta ->
                    if (if (delta < 0) leftAllowed else rightAllowed) {
                        offset = delta
                        change.consume()
                    }
                } ?: return@awaitEachGesture
                try {
                    val completed = horizontalDrag(start.id) { change ->
                        offset = (offset + change.position.x - change.previousPosition.x)
                            .coerceIn(if (leftAllowed) -limit else 0f, if (rightAllowed) limit else 0f)
                        change.consume()
                    }
                    if (completed && abs(offset) >= threshold && (if (offset < 0) leftAllowed else rightAllowed)) {
                        relayHaptic(view)
                        if (offset < 0) leftAction() else rightAction()
                    }
                } finally {
                    offset = 0f
                }
            }
        }) {
        if (settling != 0f) {
            val swipingRight = settling > 0
            Box(Modifier.matchParentSize().background(palette.surfaceTop).padding(horizontal = 16.dp),
                contentAlignment = if (swipingRight) Alignment.CenterStart else Alignment.CenterEnd) {
                Icon(painterResource(if (swipingRight) rightIcon else leftIcon),
                    null, Modifier.size(20.dp), tint = palette.accent)
            }
        }
        Box(Modifier.graphicsLayer { translationX = settling }) { content() }
    }
}
