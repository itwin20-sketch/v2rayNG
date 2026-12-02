package com.v2ray.ang.ui.mobile.main.component

import android.os.SystemClock
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.compose.softAccentSurface
import com.v2ray.ang.ui.mobile.main.HomeBlock
import com.v2ray.ang.ui.mobile.main.HomeLayout
import com.v2ray.ang.ui.mobile.main.HomeTraffic
import com.v2ray.ang.ui.mobile.main.ConnectionTransition
import com.v2ray.ang.ui.mobile.main.SmartPhase
import com.v2ray.ang.vm.SmartConnectStatus
import com.v2ray.ang.ui.mobile.main.MainAction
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
    val visibleBlocks = layout.order.filterNot { it == HomeBlock.Regions || it in layout.hidden }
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
                if (onEdit != null) {
                    GlassHeaderAction(R.drawable.ic_edit_24dp, R.string.glass_home_edit, palette, onEdit)
                }
            }

            if (HomeBlock.Profiles in visibleBlocks && visibleBlocks.first() == HomeBlock.Profiles) {
                GlassConnectionProfiles(profiles, palette, onAndroidSettings, onRequestWifiPermission)
            }

            SoftVpnSummary(uiState, server, palette)

            for (block in visibleBlocks) {
                when (block) {
                    HomeBlock.Profiles -> {
                        if (visibleBlocks.first() != block) GlassConnectionProfiles(profiles, palette, onAndroidSettings, onRequestWifiPermission)
                    }
                    HomeBlock.Server -> GlassSelectedServer(
                        server, favorite, palette, inset, onServers, onFavorite,
                    )
                    HomeBlock.ExternalIp -> GlassExternalIp(uiState, palette, inset)
                    HomeBlock.Regions -> Unit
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
    val configuration = LocalConfiguration.current
    val country = result?.country?.takeIf { it.length == 2 && it.all { letter -> letter in 'A'..'Z' || letter in 'a'..'z' } }
    val locale = ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.ENGLISH
    val countryName = country?.let { Locale.Builder().setRegion(it).build().getDisplayCountry(locale) }
    val info = listOfNotNull(result?.ipAddress?.takeIf { it.isNotBlank() }, countryName)
        .joinToString(" · ")
    val flag = country?.uppercase(Locale.ROOT)?.map { letter ->
        String(Character.toChars(0x1F1E6 + (letter - 'A')))
    }?.joinToString("")
    GlassHomeSection(palette, inset) {
        Text(stringResource(R.string.glass_home_external_ip), color = palette.foreground, style = MaterialTheme.typography.titleSmall)
        Text(
            if (info.isBlank()) stringResource(R.string.glass_home_no_test)
            else listOfNotNull(flag, info).joinToString(" "),
            color = palette.secondary, style = MaterialTheme.typography.bodySmall,
        )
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

internal fun vpnStatusLabel(state: MainUiState, smart: SmartPhase?): Int = when {
    smart == SmartPhase.Recovering -> R.string.smart_recovering
    smart == SmartPhase.Reserve -> R.string.smart_reserve
    smart == SmartPhase.ProtectionRequired -> R.string.profile_protection_required
    smart == SmartPhase.NoInternet -> R.string.smart_no_internet
    smart == SmartPhase.Unstable -> R.string.smart_unstable
    state.connectionTransition == ConnectionTransition.Connecting -> R.string.dock_connecting
    state.connectionTransition == ConnectionTransition.Reconnecting -> R.string.smart_recovering
    state.connectionError || smart == SmartPhase.Error -> R.string.smart_error
    state.isRunning && state.connectionTest?.let { it.delayMillis >= 0 && it.errorMessage.isBlank() } == true ->
        R.string.connection_connected_tv
    state.isRunning -> R.string.relay_vpn_tunnel_running
    else -> R.string.connection_not_connected
}

@Composable
internal fun vpnStatusColor(state: MainUiState, smart: SmartPhase?, palette: GlassPalette): Color =
    when (vpnStatusLabel(state, smart)) {
        R.string.smart_recovering, R.string.smart_reserve -> Color(0xFFC2752A)
        R.string.smart_unstable -> Color(0xFFDAA73C)
        R.string.smart_error -> MaterialTheme.colorScheme.error
        R.string.dock_connecting -> palette.accent
        R.string.connection_connected_tv -> palette.connected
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
    val status = stringResource(vpnStatusLabel(state, smart))
    val statusColor = vpnStatusColor(state, smart, palette)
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
                .verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.relay_details_title), color = palette.foreground,
                style = MaterialTheme.typography.titleMedium)
            if (serverName != null) Text(serverName, color = palette.foreground)
            if (connectedAt != null) ConnectionDuration(connectedAt, palette)
            val sample = traffic?.sample
            if (sample != null) {
                val rate = listOf(
                    R.string.glass_traffic_download to sample.downloadBytesPerSecond,
                    R.string.glass_traffic_upload to sample.uploadBytesPerSecond,
                )
                Text(stringResource(R.string.relay_details_speed), color = palette.foreground,
                    style = MaterialTheme.typography.titleSmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rate.forEach { (label, bytes) ->
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(label), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.glass_traffic_rate, Formatter.formatShortFileSize(context, bytes)),
                                color = palette.foreground)
                        }
                    }
                }
                Text(stringResource(R.string.relay_details_traffic), color = palette.foreground,
                    style = MaterialTheme.typography.titleSmall)
                listOf(
                    R.string.relay_details_received to sample.downloadedBytes,
                    R.string.relay_details_sent to sample.uploadedBytes,
                    R.string.relay_details_total to (sample.downloadedBytes + sample.uploadedBytes),
                ).forEach { (label, bytes) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(label), Modifier.weight(1f), color = palette.secondary)
                        Text(Formatter.formatShortFileSize(context, bytes), color = palette.foreground)
                    }
                }
            } else if (!speedEnabled) {
                TextButton(onClick = onSettings) { Text(stringResource(R.string.title_pref_speed_enabled)) }
            } else {
                Text(stringResource(R.string.glass_traffic_unavailable), color = palette.secondary)
            }
            if (testText != null) Text(testText, color = palette.secondary, style = MaterialTheme.typography.bodySmall)
            controls()
            TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.relay_details_close))
            }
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
    val items = listOf(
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
