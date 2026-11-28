package com.v2ray.ang.ui.mobile.main.component

import android.os.SystemClock
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassNavigationShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.glassControl
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.compose.rememberReducedGlassEffects
import com.v2ray.ang.ui.mobile.main.HomeBlock
import com.v2ray.ang.ui.mobile.main.HomeLayout
import com.v2ray.ang.ui.mobile.main.HomeTraffic
import com.v2ray.ang.ui.mobile.main.ConnectionTransition
import com.v2ray.ang.ui.mobile.main.SmartPhase
import com.v2ray.ang.vm.SmartConnectStatus
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.serverCountryFlag
import com.v2ray.ang.ui.mobile.main.MainUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale
import com.v2ray.ang.vm.ServiceChecksViewModel
import com.v2ray.ang.vm.ConnectionProfilesViewModel

@Composable
internal fun GlassVpnHome(
    layout: HomeLayout,
    serviceChecks: ServiceChecksViewModel,
    profiles: ConnectionProfilesViewModel,
    onAndroidSettings: () -> Unit,
    onRequestWifiPermission: () -> Unit,
    server: ServerRowUiModel?,
    uiState: MainUiState,
    traffic: HomeTraffic?,
    favorite: Boolean,
    testText: String?,
    dark: Boolean,
    reducedEffects: Boolean,
    onEdit: (() -> Unit)?,
    onFavorite: () -> Unit,
    onAction: (MainAction) -> Unit,
    onServers: () -> Unit,
    onNavigate: (MainDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = glassPalette(dark)
    val smart by SmartConnectStatus.phase.collectAsStateWithLifecycle()
    val status = stringResource(vpnStatusLabel(uiState, smart))
    val statusColor = vpnStatusColor(uiState, smart, palette)
    val visibleBlocks = layout.order.filterNot(layout.hidden::contains)
    val trafficIndex = visibleBlocks.indexOf(HomeBlock.Traffic)
    val chartInTraffic = trafficIndex >= 0 && visibleBlocks.getOrNull(trafficIndex + 1) == HomeBlock.Chart
    val spacing = if (layout.compact) 8.dp else 14.dp
    val inset = if (layout.compact) 12.dp else 16.dp

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(spacing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(Modifier.size(36.dp).glassSurface(palette), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_privacy_24dp), null, tint = palette.accent)
                }
                Column(Modifier.weight(1f).padding(start = 3.dp)) {
                    Text(
                        stringResource(R.string.glass_vpn),
                        color = palette.foreground,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    server?.let {
                        Text(
                            it.typeDescription, color = palette.secondary,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                GlassHeaderAction(
                    R.drawable.ic_logcat_24dp, R.string.glass_home_diagnostics, palette,
                ) { onNavigate(MainDestination.Diagnostics) }
                if (onEdit != null) {
                    GlassHeaderAction(R.drawable.ic_edit_24dp, R.string.glass_home_edit, palette, onEdit)
                }
                GlassHeaderAction(
                    R.drawable.ic_settings_24dp, R.string.title_settings, palette,
                ) { onNavigate(MainDestination.Settings) }
            }

            if (HomeBlock.Profiles in visibleBlocks && visibleBlocks.first() == HomeBlock.Profiles) {
                GlassConnectionProfiles(profiles, palette, onAndroidSettings, onRequestWifiPermission)
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(vertical = if (layout.compact) 5.dp else 12.dp),
            ) {
                Box(
                    Modifier.clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClick = { onAction(MainAction.ToggleService) },
                        )
                        .semantics { contentDescription = status },
                    contentAlignment = Alignment.Center,
                ) {
                    GlassConnectionOrb(uiState.isRunning, palette, reducedEffects)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(7.dp).background(statusColor, CircleShape))
                    Text(status, color = palette.foreground, style = MaterialTheme.typography.titleMedium)
                }
                if (uiState.isRunning) {
                    val startedAt = uiState.connectedAtElapsedMillis
                    if (startedAt != null) {
                        ConnectionDuration(startedAt, palette)
                    } else {
                        Text(
                            stringResource(R.string.glass_home_duration_missing),
                            color = palette.secondary, style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            for (block in visibleBlocks) {
                when (block) {
                    HomeBlock.Profiles -> {
                        if (visibleBlocks.first() != block) GlassConnectionProfiles(profiles, palette, onAndroidSettings, onRequestWifiPermission)
                    }
                    HomeBlock.Server -> GlassSelectedServer(
                        server, favorite, palette, inset, onServers, onFavorite,
                    )
                    HomeBlock.ExternalIp -> GlassExternalIp(uiState, palette, inset)
                    HomeBlock.Regions -> GlassPendingBlock(block.label, R.drawable.ic_routing_24dp, palette, inset)
                    HomeBlock.Traffic -> GlassTrafficCard(
                        traffic = traffic,
                        speedEnabled = uiState.speedEnabled,
                        dark = dark,
                        includeChart = chartInTraffic,
                        onSettings = { onNavigate(MainDestination.Settings) },
                    )
                    HomeBlock.Chart -> {
                        if (!chartInTraffic) {
                            GlassHomeSection(palette, inset) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        stringResource(block.label),
                                        Modifier.weight(1f),
                                        color = palette.foreground,
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    GlassTrafficChart(traffic?.recentRates.orEmpty(), palette.traffic, palette.secondary)
                                }
                            }
                        }
                    }
                    HomeBlock.Services -> GlassServiceChecks(serviceChecks, palette, inset, reducedEffects)
                    HomeBlock.Diagnostics -> GlassHomeSection(palette, inset) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                stringResource(block.label), Modifier.weight(1f),
                                color = palette.foreground, style = MaterialTheme.typography.titleSmall,
                            )
                            IconButton(
                                onClick = { onAction(MainAction.TestCurrentServer) },
                                enabled = uiState.isRunning,
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_stopwatch_24dp),
                                    stringResource(R.string.connection_test_pending),
                                )
                            }
                        }
                        Text(
                            testText ?: stringResource(R.string.glass_home_no_test),
                            color = palette.secondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassHeaderAction(icon: Int, label: Int, palette: GlassPalette, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painterResource(icon), stringResource(label),
            modifier = Modifier.size(34.dp).glassSurface(palette).padding(8.dp),
            tint = palette.foreground,
        )
    }
}

@Composable
private fun ConnectionDuration(startedAt: Long, palette: GlassPalette) {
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

@Composable
private fun GlassSelectedServer(
    server: ServerRowUiModel?,
    favorite: Boolean,
    palette: GlassPalette,
    inset: Dp,
    onServers: () -> Unit,
    onFavorite: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            Modifier.weight(1f)
                .glassSurface(palette, GlassCardShape)
                .clickable(role = Role.Button, onClick = onServers)
                .heightIn(min = 48.dp)
                .padding(horizontal = inset, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(painterResource(R.drawable.ic_nav_servers_24dp), null, tint = palette.accent)
            GlassServerText(server, palette.foreground, palette.secondary, Modifier.weight(1f))
            val delayMillis = server?.testDelayMillis
            if (delayMillis != null && delayMillis > 0) {
                Text(
                    stringResource(R.string.server_test_delay_value, delayMillis),
                    color = palette.connected, style = MaterialTheme.typography.labelMedium,
                )
            }
            NextChevron(palette.secondary)
        }
        if (server != null) {
            val label = stringResource(
                if (favorite) R.string.glass_home_unfavorite else R.string.glass_home_favorite
            )
            Box(
                Modifier.size(48.dp).glassSurface(palette, GlassCardShape)
                    .clickable(role = Role.Button, onClick = onFavorite)
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (favorite) "★" else "☆", color = palette.accent, fontSize = 21.sp)
            }
        }
    }
}

@Composable
private fun GlassExternalIp(uiState: MainUiState, palette: GlassPalette, inset: Dp) {
    val result = uiState.connectionTest?.takeIf { uiState.isRunning && it.delayMillis >= 0 }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val country = result?.country?.takeIf { it.length == 2 && it.all { letter -> letter in 'A'..'Z' || letter in 'a'..'z' } }
    val locale = ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    val countryName = country?.let { Locale.Builder().setRegion(it).build().getDisplayCountry(locale) }
    val info = listOfNotNull(result?.ipAddress?.takeIf { it.isNotBlank() }, countryName)
        .joinToString(" · ")
    val flag = country?.uppercase(Locale.ROOT)?.map { letter ->
        String(Character.toChars(0x1F1E6 + (letter - 'A')))
    }?.joinToString("")
    GlassHomeSection(palette, inset) {
        Text(stringResource(R.string.glass_home_external_ip), color = palette.foreground, style = MaterialTheme.typography.titleSmall)
        Text(
            if (info.isBlank()) context.getString(R.string.glass_home_no_test)
            else listOfNotNull(flag, info).joinToString(" "),
            color = palette.secondary, style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun GlassPendingBlock(label: Int, icon: Int, palette: GlassPalette, inset: Dp) {
    GlassHomeSection(palette, inset) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null, Modifier.size(17.dp), tint = palette.accent)
            Text(stringResource(label), Modifier.weight(1f), color = palette.foreground, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.glass_home_pending), color = palette.secondary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun GlassHomeSection(
    palette: GlassPalette,
    inset: Dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)
            .padding(horizontal = inset, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

@Composable
internal fun GlassTrafficCard(
    traffic: HomeTraffic?,
    speedEnabled: Boolean,
    dark: Boolean,
    includeChart: Boolean,
    onSettings: () -> Unit,
) {
    val palette = glassPalette(dark)
    val foreground = palette.foreground
    val secondary = palette.secondary
    val accent = palette.traffic
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .glassSurface(palette, GlassCardShape)
                .then(
                    if (speedEnabled) Modifier
                    else Modifier.clickable(role = Role.Button, onClick = onSettings)
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.glass_traffic_title),
                    modifier = Modifier.weight(1f),
                    color = foreground,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (!speedEnabled) {
                    Text(
                        stringResource(R.string.title_pref_speed_enabled),
                        color = secondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    NextChevron(secondary)
                }
            }
            val sample = traffic?.sample
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassTrafficValue(
                    label = stringResource(R.string.glass_traffic_download),
                    bytes = sample?.downloadedBytes,
                    bytesPerSecond = sample?.downloadBytesPerSecond,
                    foreground = foreground,
                    secondary = secondary,
                    modifier = Modifier.weight(1f),
                )
                GlassTrafficValue(
                    label = stringResource(R.string.glass_traffic_upload),
                    bytes = sample?.uploadedBytes,
                    bytesPerSecond = sample?.uploadBytesPerSecond,
                    foreground = foreground,
                    secondary = secondary,
                    modifier = Modifier.weight(1f),
                )
                if (includeChart) GlassTrafficChart(traffic?.recentRates.orEmpty(), accent, secondary)
            }
        }
    }
}

@Composable
private fun GlassTrafficValue(
    label: String,
    bytes: Long?,
    bytesPerSecond: Long?,
    foreground: Color,
    secondary: Color,
    modifier: Modifier,
) {
    val context = LocalContext.current
    Column(modifier) {
        Text(label, color = secondary, style = MaterialTheme.typography.labelSmall)
        Text(
            bytes?.let { Formatter.formatShortFileSize(context, it) }
                ?: stringResource(R.string.glass_traffic_unavailable),
            color = foreground,
            style = MaterialTheme.typography.titleSmall,
        )
        if (bytesPerSecond != null) {
            Text(
                stringResource(
                    R.string.glass_traffic_rate,
                    Formatter.formatShortFileSize(context, bytesPerSecond),
                ),
                color = secondary,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun GlassTrafficChart(rates: List<Long>, accent: Color, secondary: Color) {
    Canvas(Modifier.width(52.dp).height(30.dp)) {
        val peak = rates.maxOrNull()
        val baseline = size.height - 1.dp.toPx()
        if (peak == null) {
            drawLine(secondary.copy(alpha = 0.4f), Offset(0f, baseline), Offset(size.width, baseline))
        } else {
            val spacing = size.width / 16
            val first = 16 - rates.size
            rates.forEachIndexed { index, rate ->
                val height = (baseline * rate.toDouble() / peak.coerceAtLeast(1L))
                    .toFloat().coerceAtLeast(2.dp.toPx())
                val x = (first + index + 0.5f) * spacing
                drawLine(
                    accent,
                    Offset(x, baseline),
                    Offset(x, baseline - height),
                    strokeWidth = spacing * 0.55f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

private fun vpnStatusLabel(state: MainUiState, smart: SmartPhase?): Int = when {
    smart == SmartPhase.Recovering -> R.string.smart_recovering
    smart == SmartPhase.Reserve -> R.string.smart_reserve
    smart == SmartPhase.NoInternet -> R.string.smart_no_internet
    smart == SmartPhase.Unstable -> R.string.smart_unstable
    state.connectionTransition == ConnectionTransition.Connecting -> R.string.dock_connecting
    state.connectionTransition == ConnectionTransition.Reconnecting -> R.string.smart_recovering
    state.connectionError || smart == SmartPhase.Error -> R.string.smart_error
    state.isRunning -> R.string.connection_connected_tv
    else -> R.string.connection_not_connected
}

@Composable
private fun vpnStatusColor(state: MainUiState, smart: SmartPhase?, palette: GlassPalette): Color =
    when (vpnStatusLabel(state, smart)) {
        R.string.smart_recovering, R.string.smart_reserve -> Color(0xFFC2752A)
        R.string.smart_unstable -> Color(0xFFDAA73C)
        R.string.smart_error -> MaterialTheme.colorScheme.error
        R.string.dock_connecting -> palette.accent
        R.string.connection_connected_tv -> palette.connected
        else -> palette.secondary
    }

@Composable
internal fun GlassConnectionDock(
    server: ServerRowUiModel?,
    state: MainUiState,
    country: String?,
    traffic: HomeTraffic?,
    dark: Boolean,
    onServers: (() -> Unit)?,
    onExpand: () -> Unit,
    onTest: () -> Unit,
    onToggle: () -> Unit,
) {
    val isRunning = state.isRunning
    val transition = state.connectionTransition
    val smart by SmartConnectStatus.phase.collectAsStateWithLifecycle()
    val busyRecovery = smart == SmartPhase.Recovering || smart == SmartPhase.Reserve
    val toggleLabel = stringResource(if (isRunning || busyRecovery) R.string.glass_disconnect else R.string.glass_connect)
    val palette = glassPalette(dark)
    val expandLabel = stringResource(R.string.glass_home_statistics)
    val expand by rememberUpdatedState(onExpand)
    val context = LocalContext.current
    val status = stringResource(vpnStatusLabel(state, smart))
    val speed = traffic?.sample?.let {
        val aggregate = it.downloadBytesPerSecond + it.uploadBytesPerSecond
        stringResource(R.string.glass_traffic_rate, Formatter.formatShortFileSize(context, aggregate))
    }
    val delay = state.connectionTest?.delayMillis?.takeIf { it >= 0L }
        ?: server?.testDelayMillis?.takeIf { it > 0 }
    val ping = delay?.let {
        stringResource(R.string.server_test_delay_value, it)
    }
    val detail = listOfNotNull(status, ping, speed).joinToString(" · ")
    val foreground = palette.foreground
    val secondary = palette.secondary
    val pulse = if (transition == ConnectionTransition.Connecting && !rememberReducedGlassEffects()) {
        val light by rememberInfiniteTransition(label = "VPN connecting").animateFloat(
            initialValue = 0.66f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(760), RepeatMode.Reverse),
            label = "VPN connecting color",
        )
        light
    } else 1f
    val stateColor = vpnStatusColor(state, smart, palette).copy(alpha = pulse)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp)
                .glassSurface(palette)
                .pointerInput(Unit) {
                    val threshold = 28.dp.toPx()
                    var upwardDistance = 0f
                    detectVerticalDragGestures(
                        onDragStart = { upwardDistance = 0f },
                        onDragEnd = { if (upwardDistance >= threshold) expand() },
                    ) { change, amount ->
                        upwardDistance -= amount
                        change.consume()
                    }
                }
                .semantics {
                    customActions = listOf(CustomAccessibilityAction(expandLabel) {
                        expand()
                        true
                    })
                }
                .padding(start = 10.dp, end = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .clickable(enabled = onServers != null, role = Role.Button) { onServers?.invoke() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(7.dp).background(
                        stateColor, CircleShape
                    ),
                )
                (country ?: server?.countryFromLabel)?.let { code ->
                    Text(serverCountryFlag(code), style = MaterialTheme.typography.titleMedium)
                }
                GlassServerText(
                    server, foreground, secondary, Modifier.weight(1f),
                    supportingText = detail,
                )
            }
            if (isRunning && transition == null) {
                IconButton(onClick = onTest) {
                    Icon(
                        painterResource(R.drawable.ic_stopwatch_24dp),
                        contentDescription = stringResource(R.string.connection_test_pending),
                        tint = secondary,
                    )
                }
            }
            IconButton(
                onClick = onToggle,
                enabled = transition == null,
                modifier = Modifier
                    .glassControl(
                        palette, active = isRunning,
                        failureColor = if (smart != null || transition != null || state.connectionError) stateColor else null,
                    )
                    .semantics { contentDescription = toggleLabel },
            ) {
                Canvas(Modifier.size(22.dp)) {
                    drawPowerSymbol(Color.White, size.minDimension * 0.34f, 2.dp.toPx())
                }
            }
        }
    }
}

@Composable
internal fun GlassConnectionStatistics(
    traffic: HomeTraffic?,
    speedEnabled: Boolean,
    testText: String?,
    dark: Boolean,
    onClose: () -> Unit,
    onSettings: () -> Unit,
) {
    val palette = glassPalette(dark)
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = palette.navigationSurface.copy(alpha = 1f),
        titleContentColor = palette.foreground,
        textContentColor = palette.secondary,
        title = { Text(stringResource(R.string.glass_home_statistics)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTrafficCard(traffic, speedEnabled, dark, includeChart = true, onSettings = onSettings)
                if (testText != null) Text(testText, color = palette.secondary)
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text(stringResource(android.R.string.ok), color = palette.accent)
            }
        },
    )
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

@Composable
private fun GlassConnectionOrb(
    isRunning: Boolean,
    palette: GlassPalette,
    reducedEffects: Boolean,
) {
    val glow by animateFloatAsState(
        targetValue = if (isRunning) 1f else 0.5f,
        animationSpec = tween(if (reducedEffects) 0 else 220),
        label = "Connection glow",
    )
    Canvas(Modifier.size(76.8.dp)) {
        val radius = size.minDimension / 2f
        val edgeWidth = 1.dp.toPx()
        val fill = if (isRunning) palette.activeControl else palette.idleControl
        drawCircle(fill.copy(alpha = if (reducedEffects) 0.82f else 0.52f), radius = radius - edgeWidth)
        if (reducedEffects) {
            drawCircle(palette.edgeLight, radius = radius - edgeWidth, style = Stroke(width = edgeWidth))
        } else {
            drawCircle(
                Brush.radialGradient(
                    listOf(palette.edgeLight.copy(alpha = 0.18f), Color.Transparent),
                    center = center - Offset(radius * 0.36f, radius * 0.38f),
                    radius = radius,
                ),
                radius = radius - edgeWidth,
            )
            drawCircle(
                Brush.sweepGradient(listOf(palette.cyanGlow, palette.edgeLight, palette.violetGlow, palette.cyanGlow)),
                radius = radius - edgeWidth,
                style = Stroke(width = edgeWidth * 1.5f),
                alpha = glow,
            )
        }
        drawPowerSymbol(Color.White, radius * 0.29f, 2.dp.toPx())
    }
}

private fun DrawScope.drawPowerSymbol(color: Color, radius: Float, strokeWidth: Float) {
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
    onHome: () -> Unit,
    onServers: () -> Unit,
    onSubscriptions: () -> Unit,
    onDiagnostics: () -> Unit,
    onSettings: () -> Unit,
) {
    val palette = glassPalette(dark)
    val active = palette.accent
    val inactive = palette.secondary
    val shape = GlassNavigationShape
    val labelStyle = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp)
    val textMeasurer = rememberTextMeasurer()
    val items = listOf(
        GlassTab(R.drawable.ic_nav_home_24dp, stringResource(R.string.glass_home), section == MainSection.Home, onHome),
        GlassTab(R.drawable.ic_nav_servers_24dp, stringResource(R.string.glass_servers), section == MainSection.Servers, onServers),
        GlassTab(R.drawable.ic_subscriptions_24dp, stringResource(R.string.glass_subscriptions), section == MainSection.Subscriptions, onSubscriptions),
        GlassTab(MainDestination.Diagnostics.iconRes, stringResource(R.string.glass_home_diagnostics), section == MainSection.Diagnostics, onDiagnostics),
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
                .clip(shape)
                .background(palette.navigationSurface)
                .border(0.5.dp, palette.edgeShadow, shape),
        ) {
            val density = LocalDensity.current
            val minimumTarget = with(density) { 48.dp.toPx() }
            val labelPadding = with(density) { 8.dp.toPx() }
            val itemWidths = items.map { item ->
                maxOf(minimumTarget, textMeasurer.measure(item.label, labelStyle, maxLines = 1).size.width + labelPadding)
            }
            val showLabels = itemWidths.sum() <= with(density) { maxWidth.toPx() } &&
                density.fontScale <= 1.3f
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                items.forEachIndexed { index, item ->
                    GlassNavigationItem(
                        item = item,
                        showLabel = showLabels,
                        color = if (item.selected) active else inactive,
                        labelStyle = labelStyle,
                        modifier = Modifier.weight(if (showLabels) itemWidths[index] else 1f),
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
