package com.v2ray.ang.ui.mobile.main.component

import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.main.HomeServices
import com.v2ray.ang.ui.mobile.main.HomeTraffic
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.util.AppIconFetcher

internal fun Modifier.glassHomeBackdrop(dark: Boolean): Modifier = drawWithCache {
    val base = Brush.verticalGradient(
        if (dark) listOf(Color(0xFF060C19), Color(0xFF0A1A32), Color(0xFF050C19))
        else listOf(Color(0xFFF6FAFF), Color(0xFFE0EDFF), Color(0xFFF4F8FF))
    )
    val glow = Brush.radialGradient(
        colors = if (dark) listOf(Color(0x733166DF), Color.Transparent)
        else listOf(Color(0x797CA9F4), Color.Transparent),
        center = Offset(size.width * 0.75f, size.height * 0.24f),
        radius = (size.maxDimension * 0.57f).coerceAtLeast(1f),
    )
    val ribbon = Path().apply {
        moveTo(0f, size.height * 0.40f)
        cubicTo(size.width * 0.32f, size.height * 0.43f, size.width * 0.60f, size.height * 0.12f,
            size.width, size.height * 0.10f)
        lineTo(size.width, size.height * 0.25f)
        cubicTo(size.width * 0.57f, size.height * 0.23f, size.width * 0.36f, size.height * 0.55f,
            0f, size.height * 0.47f)
        close()
    }
    val ribbonLight = Brush.horizontalGradient(
        if (dark) listOf(Color.Transparent, Color(0x58478DEB), Color.Transparent)
        else listOf(Color.Transparent, Color(0xBFFFFFFF), Color.Transparent)
    )
    onDrawBehind {
        drawRect(base)
        drawRect(glow)
        drawPath(ribbon, ribbonLight)
    }
}

private val DashboardCardShape = RoundedCornerShape(16.dp)

@Composable
internal fun GlassVpnHome(
    server: ServerRowUiModel?,
    isRunning: Boolean,
    testText: String?,
    dark: Boolean,
    onAction: (MainAction) -> Unit,
    onServers: () -> Unit,
    onNavigate: (MainDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val foreground = if (dark) Color(0xFFF1F6FF) else Color(0xFF142C51)
    val secondary = if (dark) Color(0xFFB7C7E5) else Color(0xFF3D5274)
    val accent = if (dark) Color(0xFF91CFFF) else Color(0xFF1556B3)
    val statusLabel = stringResource(
        if (isRunning) R.string.connection_connected_tv else R.string.connection_not_connected
    )

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(38.dp).glassCapsule(dark),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_privacy_24dp), null, tint = accent)
                }
                Text(
                    stringResource(R.string.glass_vpn),
                    modifier = Modifier.weight(1f),
                    color = foreground,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(
                    onClick = { onNavigate(MainDestination.Settings) },
                    modifier = Modifier.glassCapsule(dark),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_settings_24dp),
                        contentDescription = stringResource(R.string.title_settings),
                        tint = foreground,
                    )
                }
            }

            Column(
                Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(
                                if (isRunning) R.string.glass_disconnect else R.string.glass_connect
                            ),
                            onClick = { onAction(MainAction.ToggleService) },
                        )
                        .semantics {
                            contentDescription = statusLabel
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    GlassConnectionOrb(isRunning, dark)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(Modifier.size(7.dp).background(
                        if (isRunning) Color(0xFF2FA876) else secondary, CircleShape
                    ))
                    Text(
                        statusLabel,
                        color = foreground,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .glassCapsule(dark, DashboardCardShape)
                    .clickable(role = Role.Button, onClick = onServers)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_routing_24dp), null, tint = accent)
                GlassServerText(server, foreground, secondary, Modifier.weight(1f))
                if (server != null && server.testDelayMillis > 0) {
                    Text(
                        stringResource(R.string.server_test_delay_value, server.testDelayMillis),
                        color = accent,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                NextChevron(accent)
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (destination in listOf(MainDestination.PerAppProxy, MainDestination.Routing)) {
                    Column(
                        Modifier
                            .weight(1f)
                            .glassCapsule(dark, DashboardCardShape)
                            .clickable(role = Role.Button, onClick = { onNavigate(destination) })
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    ) {
                        Icon(
                            painterResource(destination.iconRes), null,
                            modifier = Modifier.size(18.dp), tint = accent,
                        )
                        Text(
                            stringResource(destination.labelRes),
                            color = foreground,
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            Column(
                Modifier.fillMaxWidth().glassCapsule(dark, DashboardCardShape),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(
                            enabled = isRunning,
                            role = Role.Button,
                            onClick = { onAction(MainAction.TestCurrentServer) },
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_stopwatch_24dp), null, tint = accent)
                    Text(
                        stringResource(R.string.connection_test_pending),
                        modifier = Modifier.weight(1f),
                        color = if (isRunning) foreground else secondary,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (isRunning) NextChevron(accent)
                }
                if (testText != null) {
                    Text(
                        testText,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                        color = secondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
internal fun GlassTrafficCard(
    traffic: HomeTraffic?,
    speedEnabled: Boolean,
    dark: Boolean,
    onSettings: () -> Unit,
) {
    val foreground = if (dark) Color(0xFFF1F6FF) else Color(0xFF142C51)
    val secondary = if (dark) Color(0xFFB7C7E5) else Color(0xFF3D5274)
    val accent = if (dark) Color(0xFF7CE3E5) else Color(0xFF1556B3)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .glassCapsule(dark, DashboardCardShape)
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
                GlassTrafficChart(traffic?.recentRates.orEmpty(), accent, secondary)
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

@Composable
internal fun GlassServicesCard(
    services: HomeServices,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val foreground = if (dark) Color(0xFFF1F6FF) else Color(0xFF142C51)
    val secondary = if (dark) Color(0xFFB7C7E5) else Color(0xFF3D5274)
    val context = LocalContext.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .glassCapsule(dark, DashboardCardShape)
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.glass_services),
                    modifier = Modifier.weight(1f),
                    color = foreground,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                NextChevron(secondary)
            }
            if (services.apps.isEmpty()) {
                Text(
                    stringResource(
                        if (services.bypass) R.string.switch_bypass_apps_mode else R.string.glass_services_empty
                    ),
                    color = secondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val visibleApps = services.apps.take(5)
                    for (app in visibleApps) {
                        val model = remember(context, app.packageName) {
                            ImageRequest.Builder(context)
                                .data("appicon:${app.packageName}")
                                .fetcherFactory(AppIconFetcher.Factory(context))
                                .build()
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            AsyncImage(
                                model = model,
                                contentDescription = app.appName,
                                modifier = Modifier.size(32.dp),
                                error = painterResource(R.drawable.ic_image_24dp),
                            )
                        }
                    }
                    val remaining = services.apps.size - visibleApps.size
                    if (remaining > 0) {
                        Text(
                            stringResource(R.string.glass_services_more, remaining),
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                            color = secondary,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun GlassConnectionDock(
    server: ServerRowUiModel?,
    isRunning: Boolean,
    testText: String?,
    dark: Boolean,
    onServers: (() -> Unit)?,
    onTest: () -> Unit,
    onToggle: () -> Unit,
) {
    val toggleLabel = stringResource(if (isRunning) R.string.glass_disconnect else R.string.glass_connect)
    val foreground = if (dark) Color(0xFFF1F6FF) else Color(0xFF142C51)
    val secondary = if (dark) Color(0xFFB7C7E5) else Color(0xFF3D5274)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp)
                .glassCapsule(dark)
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
                        if (isRunning) Color(0xFF2FA876) else secondary, CircleShape
                    ),
                )
                GlassServerText(
                    server, foreground, secondary, Modifier.weight(1f),
                    supportingText = testText,
                )
            }
            if (isRunning) {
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
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(Color(0xFF276EDB), Color(0xFF1645AD))))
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
private fun GlassConnectionOrb(isRunning: Boolean, dark: Boolean) {
    val glow by animateFloatAsState(
        targetValue = if (isRunning) 1f else 0.45f,
        animationSpec = tween(240),
        label = "Connection glow",
    )
    Canvas(Modifier.size(96.dp)) {
        val radius = size.minDimension / 2f
        val rim = if (dark) Color(0xFF79DCFF) else Color(0xFF438CF4)
        val edgeWidth = 2.dp.toPx()
        drawCircle(
            Brush.radialGradient(
                listOf(
                    Color.White.copy(alpha = if (dark) 0.14f else 0.70f),
                    Color(0xFF478BF4).copy(alpha = 0.14f),
                    rim.copy(alpha = glow * 0.82f),
                ),
                center = center - Offset(radius * 0.30f, radius * 0.25f),
                radius = radius * 1.35f,
            ),
            radius = radius - edgeWidth,
        )
        drawCircle(
            Brush.sweepGradient(listOf(rim, Color.White, rim, Color(0xFF6183FD), rim)),
            radius = radius - edgeWidth,
            style = Stroke(width = edgeWidth),
            alpha = glow,
        )
        drawArc(
            color = Color.White.copy(alpha = if (dark) 0.58f else 0.88f),
            startAngle = 213f,
            sweepAngle = 76f,
            useCenter = false,
            topLeft = Offset(edgeWidth * 3, edgeWidth * 3),
            size = Size(size.width - edgeWidth * 6, size.height - edgeWidth * 6),
            style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round),
        )

        val symbolColor = if (dark) Color(0xFFE1F5FF) else Color(0xFF1B4F9D)
        drawPowerSymbol(symbolColor, radius * 0.31f, 3.dp.toPx())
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
    showServers: Boolean,
    dark: Boolean,
    onHome: () -> Unit,
    onServers: () -> Unit,
    onSubscriptions: () -> Unit,
    onLogs: () -> Unit,
    onSettings: () -> Unit,
) {
    val active = if (dark) Color(0xFFB1E4FF) else Color(0xFF103F9C)
    val inactive = if (dark) Color(0xFFD1DDF3) else Color(0xFF334F76)
    val shape = RoundedCornerShape(14.dp)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp)
    val textMeasurer = rememberTextMeasurer()
    val items = listOf(
        GlassTab(R.drawable.ic_nav_home_24dp, stringResource(R.string.glass_home), !showServers, onHome),
        GlassTab(R.drawable.ic_nav_servers_24dp, stringResource(R.string.glass_servers), showServers, onServers),
        GlassTab(R.drawable.ic_subscriptions_24dp, stringResource(R.string.glass_subscriptions), false, onSubscriptions),
        GlassTab(MainDestination.Logcat.iconRes, stringResource(R.string.glass_logs), false, onLogs),
        GlassTab(MainDestination.Settings.iconRes, stringResource(R.string.title_settings), false, onSettings),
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
                .background(if (dark) Color(0xE5172540) else Color(0xEBF2F7FE))
                .border(0.5.dp, if (dark) Color(0x745E89C2) else Color(0xB7A7BFE0), shape),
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

private fun Modifier.glassCapsule(dark: Boolean, shape: Shape = CircleShape): Modifier = clip(shape)
    .background(
        Brush.verticalGradient(
            if (dark) listOf(Color(0xAA263F66), Color(0xCC11223D))
            else listOf(Color(0xEFFFFFFF), Color(0xC4E7F1FF))
        )
    )
    .border(
        1.dp,
        Brush.linearGradient(
            listOf(Color.White.copy(alpha = if (dark) 0.38f else 0.95f), Color(0x6685B8FF))
        ),
        shape,
    )
