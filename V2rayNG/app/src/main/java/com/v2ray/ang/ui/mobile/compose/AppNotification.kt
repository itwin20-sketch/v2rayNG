package com.v2ray.ang.ui.mobile.compose

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.AppNotificationData
import com.v2ray.ang.handler.AppNotificationManager
import com.v2ray.ang.handler.AppNotificationType
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

internal val LocalRelayNoticeClearance = staticCompositionLocalOf<((Int) -> Unit)?> { null }

@Composable
internal fun relayNoticeClearance(): Modifier {
    val reserve = LocalRelayNoticeClearance.current ?: return Modifier
    return Modifier.onSizeChanged { reserve(it.height) }
}

internal fun relayHaptic(view: View, result: AppNotificationType? = null) {
    if (!MmkvManager.decodeSettingsBool(AppConfig.PREF_RELAY_HAPTICS, true)) return
    val effect = if (result == AppNotificationType.ERROR) HapticFeedbackConstants.KEYBOARD_TAP
        else HapticFeedbackConstants.CLOCK_TICK
    view.performHapticFeedback(effect)
}

@Composable
internal fun AppNotificationBridge(clearance: Int) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    var current by remember { mutableStateOf<AppNotificationData?>(null) }
    LaunchedEffect(lifecycle, view) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            coroutineScope {
                val pending = Channel<AppNotificationData>(8, BufferOverflow.DROP_OLDEST)
                launch { AppNotificationManager.notifications.collect { pending.trySend(it) } }
                try {
                    for (message in pending) {
                        current = message
                        if (message.haptic) relayHaptic(view, message.type)
                        delay(message.durationMs)
                        current = null
                        delay(150)
                    }
                } finally {
                    current = null
                    pending.cancel()
                }
            }
        }
    }
    val density = LocalDensity.current
    val bottom = with(density) { max(clearance, WindowInsets.navigationBars.getBottom(this)).toDp() } + 8.dp
    val palette = glassPalette(LocalDarkTheme.current)
    var last by remember { mutableStateOf<AppNotificationData?>(null) }
    SideEffect { if (current != null) last = current }
    Box(Modifier.fillMaxSize().zIndex(1f).padding(horizontal = 12.dp).padding(bottom = bottom),
        contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = current != null,
            enter = fadeIn(tween(160)) + slideInVertically(tween(180)) { it / 3 },
            exit = fadeOut(tween(130)) + slideOutVertically(tween(140)) { it / 4 },
        ) {
            val message = current ?: last
            if (message != null) {
                val (icon, accent) = when (message.type) {
                    AppNotificationType.SUCCESS -> R.drawable.ic_fab_check to palette.connected
                    AppNotificationType.ERROR -> R.drawable.ic_catalog_clear to lerp(palette.secondary, MaterialTheme.colorScheme.error, 0.55f)
                    AppNotificationType.INFO, AppNotificationType.NORMAL -> R.drawable.ic_about_24dp to palette.accent
                }
                val dismissLabel = stringResource(android.R.string.cancel)
                Surface(
                    Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(max = 180.dp)
                        .clickable(onClickLabel = dismissLabel) { current = null }
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    shape = GlassCardShape, color = palette.surfaceTop,
                    border = BorderStroke(1.dp, lerp(palette.edgeShadow, accent, 0.35f)), shadowElevation = 3.dp,
                ) {
                    Row(Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(icon), null, Modifier.size(17.dp), tint = accent)
                        Text(message.message.toString(),
                            Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            color = palette.foreground, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
