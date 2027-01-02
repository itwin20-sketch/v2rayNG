package com.v2ray.ang.ui.mobile.main.component

import android.os.SystemClock
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassNavigationShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.compose.softAccentSurface
import com.v2ray.ang.ui.mobile.main.HomeTraffic
import com.v2ray.ang.ui.mobile.main.ConnectionTransition
import com.v2ray.ang.ui.mobile.main.SmartPhase
import com.v2ray.ang.vm.SmartConnectStatus
import com.v2ray.ang.ui.mobile.main.MainUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun ConnectionDuration(startedAt: Long, palette: GlassPalette) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val elapsed by produceState(0L, startedAt, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                value = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0) / 1_000
                delay(1_000)
            }
        }
    }
    Text(DateUtils.formatElapsedTime(elapsed), color = palette.secondary, style = MaterialTheme.typography.labelMedium)
}

internal fun vpnStatusLabel(state: MainUiState, smart: SmartPhase?, verified: Boolean? = null): Int = when {
    smart == SmartPhase.Recovering -> R.string.smart_recovering
    smart == SmartPhase.CheckingPrimary -> R.string.relay_sc_check_primary
    smart == SmartPhase.Reserve -> R.string.smart_reserve
    smart == SmartPhase.ProtectionRequired -> R.string.profile_protection_required
    smart == SmartPhase.NoInternet -> R.string.smart_no_internet
    smart == SmartPhase.Unstable -> R.string.smart_unstable
    state.connectionTransition == ConnectionTransition.Connecting -> R.string.dock_connecting
    state.connectionTransition == ConnectionTransition.Reconnecting -> R.string.smart_recovering
    verified == false && smart == SmartPhase.Error -> R.string.relay_journal_check_failed
    smart == SmartPhase.Error && state.isRunning -> R.string.relay_vpn_tunnel_running
    state.connectionError || smart == SmartPhase.Error -> R.string.smart_error
    state.isRunning && (verified == true || state.connectionTest?.let {
        it.routeVerified && it.delayMillis >= 0 && it.errorMessage.isBlank()
    } == true) -> R.string.relay_vpn_confirmed_connected
    state.isRunning -> R.string.relay_vpn_tunnel_running
    else -> R.string.connection_not_connected
}

@Composable
internal fun vpnStatusColor(label: Int, palette: GlassPalette): Color =
    when (label) {
        R.string.smart_recovering, R.string.smart_reserve, R.string.relay_sc_check_primary,
        R.string.smart_unstable -> Color(0xFFB88C32)
        R.string.smart_error, R.string.relay_journal_check_failed -> MaterialTheme.colorScheme.error
        R.string.dock_connecting -> palette.accent
        R.string.relay_vpn_confirmed_connected -> Color(0xFF44965D)
        else -> palette.secondary
    }

@Composable
internal fun SoftVpnSummary(
    state: MainUiState,
    server: ServerRowUiModel?,
    palette: GlassPalette,
    onDetails: (() -> Unit)? = null,
    countryName: String? = null,
    onLocateServer: (() -> Unit)? = null,
) {
    val smart by SmartConnectStatus.phase.collectAsStateWithLifecycle()
    val update by SmartConnectStatus.update.collectAsStateWithLifecycle()
    val verified = update?.verificationFor(state.runningServerGuid, state.connectedAtElapsedMillis)
    val label = vpnStatusLabel(state, smart, verified)
    val status = stringResource(label)
    val statusColor = vpnStatusColor(label, palette)
    Row(
        Modifier.fillMaxWidth().softAccentSurface(palette).heightIn(min = 48.dp)
            .then(if (onDetails == null) Modifier else Modifier.clickable(
                role = Role.Button, onClickLabel = stringResource(R.string.glass_home_statistics), onClick = onDetails,
            ))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(9.dp).background(statusColor, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(status, color = palette.foreground, style = MaterialTheme.typography.titleSmall)
            if (smart == SmartPhase.Error && state.isRunning) {
                val detail = if (label == R.string.relay_journal_check_failed)
                    R.string.relay_vpn_tunnel_running else R.string.relay_smart_switch_failed
                Text(stringResource(detail),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
            }
            val name = server?.remarks?.takeIf { it.isNotBlank() } ?: stringResource(R.string.glass_choose_server)
            val serverLabel = countryName?.takeUnless { name.contains(it, ignoreCase = true) }
                ?.let { "$name · $it" } ?: name
            val locateModifier = if (onLocateServer == null) Modifier else Modifier.clickable(
                role = Role.Button, onClickLabel = stringResource(R.string.relay_locate_active), onClick = onLocateServer,
            )
            Text(serverLabel, modifier = locateModifier, color = palette.secondary, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (state.isRunning) {
            val startedAt = state.connectedAtElapsedMillis
            if (startedAt != null) ConnectionDuration(startedAt, palette)
            else Text(stringResource(R.string.glass_home_duration_missing),
                color = palette.secondary, style = MaterialTheme.typography.labelMedium)
        }
        if (onDetails != null) {
            Icon(painterResource(R.drawable.ic_expand_more_24dp), null, Modifier.size(18.dp), tint = palette.secondary)
        }
    }
}

@Composable
internal fun GlassConnectionStatistics(
    traffic: HomeTraffic?,
    serverName: String?,
    connectedAt: Long?,
    speedEnabled: Boolean,
    testText: String?,
    verifiedHttps: Boolean,
    dark: Boolean,
    onClose: () -> Unit,
    onSettings: () -> Unit,
    controls: @Composable () -> Unit,
) {
    val palette = glassPalette(dark)
    val context = LocalContext.current
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)
                .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.relay_details_title), color = palette.foreground,
                        style = MaterialTheme.typography.titleMedium)
                    if (serverName != null) Text(serverName, color = palette.foreground)
                    if (connectedAt != null) ConnectionDuration(connectedAt, palette)
                    if (verifiedHttps) Text(stringResource(R.string.relay_journal_verified),
                        color = palette.secondary, style = MaterialTheme.typography.labelSmall)
                }
                IconButton(onClick = onClose) {
                    Icon(painterResource(android.R.drawable.ic_menu_close_clear_cancel),
                        stringResource(R.string.relay_details_close), tint = palette.secondary)
                }
            }
            val sample = traffic?.sample
            if (sample != null) {
                val rate = listOf(
                    R.string.glass_traffic_download to sample.downloadBytesPerSecond,
                    R.string.glass_traffic_upload to sample.uploadBytesPerSecond,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rate.forEach { (label, bytes) ->
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(label), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.glass_traffic_rate, Formatter.formatShortFileSize(context, bytes)),
                                color = palette.foreground)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.relay_details_traffic), Modifier.weight(1f),
                        color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                    Text(Formatter.formatShortFileSize(context, sample.downloadedBytes + sample.uploadedBytes),
                        color = palette.foreground, style = MaterialTheme.typography.bodyMedium)
                }
            } else if (!speedEnabled) {
                TextButton(onClick = onSettings) { Text(stringResource(R.string.title_pref_speed_enabled)) }
            } else {
                Text(stringResource(R.string.glass_traffic_unavailable), color = palette.secondary)
            }
            if (testText != null) Text(testText, color = palette.secondary, style = MaterialTheme.typography.bodySmall)
            controls()
        }
    }
}

@Composable
private fun GlassServerText(
    server: ServerRowUiModel?,
    foreground: Color,
    secondary: Color,
    modifier: Modifier,
    supportingText: String? = null,
) {
    Column(modifier) {
        Text(
            server?.remarks?.takeIf { it.isNotBlank() } ?: stringResource(R.string.glass_choose_server),
            color = foreground,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val detail = supportingText ?: server?.typeDescription
        if (detail != null) {
            Text(
                detail,
                color = secondary,
                style = MaterialTheme.typography.labelMedium,
                maxLines = if (supportingText == null) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun NextChevron(tint: Color) {
    Icon(
        painterResource(R.drawable.ic_expand_more_24dp),
        contentDescription = null,
        modifier = Modifier.size(18.dp).rotate(
            if (LocalLayoutDirection.current == LayoutDirection.Rtl) 90f else -90f
        ),
        tint = tint,
    )
}

internal fun DrawScope.drawPowerSymbol(color: Color, radius: Float, strokeWidth: Float) {
    drawArc(
        color = color,
        startAngle = -49f,
        sweepAngle = 278f,
        useCenter = false,
        topLeft = center - Offset(radius, radius * 0.81f),
        size = Size(radius * 2f, radius * 2f),
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
    )
    drawLine(
        color,
        start = center - Offset(0f, radius * 1.23f),
        end = center,
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
}

@Composable
internal fun GlassHomeNavigation(
    section: MainSection,
    dark: Boolean,
    onHome: (() -> Unit)?,
    onServers: () -> Unit,
    onSubscriptions: () -> Unit,
    onSettings: () -> Unit,
) {
    val palette = glassPalette(dark)
    val active = palette.accent
    val inactive = palette.secondary
    val shape = GlassNavigationShape
    val labelStyle = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp)
    val textMeasurer = rememberTextMeasurer()
    val items = listOfNotNull(
        onHome?.let { GlassTab(R.drawable.ic_relay_power, stringResource(R.string.relay_home_tab), section == MainSection.Home, it) },
        GlassTab(R.drawable.ic_nav_servers_24dp, stringResource(R.string.glass_servers), section == MainSection.Servers, onServers),
        GlassTab(R.drawable.ic_subscriptions_24dp, stringResource(R.string.glass_subscriptions), section == MainSection.Subscriptions, onSubscriptions),
        GlassTab(MainDestination.Settings.iconRes, stringResource(R.string.title_settings), section == MainSection.Settings, onSettings),
    )
    Box(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 1.dp, bottom = 2.dp)
                .then(if (palette.liquidOpacity != null) Modifier.glassSurface(palette, shape, com.v2ray.ang.ui.mobile.compose.GlassTokens.Navigation)
                    else Modifier.clip(shape).background(palette.navigationSurface).border(0.5.dp, palette.edgeShadow, shape)),
        ) {
            val density = LocalDensity.current
            val minimumTarget = with(density) { 48.dp.toPx() }
            val labelPadding = with(density) { 8.dp.toPx() }
            val itemWidths = items.map { item ->
                maxOf(minimumTarget, textMeasurer.measure(item.label, labelStyle, maxLines = 1).size.width + labelPadding)
            }
            val showLabels = itemWidths.sum() <= with(density) { maxWidth.toPx() }
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                items.forEach { item ->
                    GlassNavigationItem(
                        item = item,
                        showLabel = showLabels,
                        color = if (item.selected) active else inactive,
                        labelStyle = labelStyle,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private data class GlassTab(
    val iconRes: Int,
    val label: String,
    val selected: Boolean,
    val onClick: () -> Unit,
)

@Composable
private fun GlassNavigationItem(
    item: GlassTab,
    showLabel: Boolean,
    color: Color,
    labelStyle: TextStyle,
    modifier: Modifier,
) {
    Column(
        modifier
            .heightIn(min = 48.dp)
            .selectable(item.selected, role = Role.Tab, onClick = item.onClick)
            .padding(horizontal = 3.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
    ) {
        Box(
            Modifier.background(
                if (item.selected) color.copy(alpha = 0.16f) else Color.Transparent,
                RoundedCornerShape(7.dp),
            ).padding(horizontal = 7.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(item.iconRes),
                contentDescription = if (showLabel) null else item.label,
                modifier = Modifier.size(18.dp),
                tint = color,
            )
        }
        if (showLabel) {
            Text(item.label, color = color, style = labelStyle, maxLines = 1)
        }
    }
}
