package com.v2ray.ang.ui.mobile.main.component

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.main.MainAction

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

private val DashboardCardShape = RoundedCornerShape(22.dp)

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
                Modifier.fillMaxWidth().glassCapsule(dark, DashboardCardShape).padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp),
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
                    .padding(horizontal = 14.dp, vertical = 10.dp),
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
                        .padding(horizontal = 14.dp, vertical = 8.dp),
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
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                        color = secondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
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
    Box(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 4.dp)
                .glassCapsule(dark),
        ) {
            val showLabels = maxWidth >= 320.dp && LocalDensity.current.fontScale <= 1.15f
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                GlassNavigationItem(
                    iconRes = R.drawable.ic_privacy_24dp,
                    label = stringResource(R.string.glass_vpn),
                    selected = !showServers,
                    showLabel = showLabels,
                    color = if (showServers) inactive else active,
                    onClick = onHome,
                    modifier = Modifier.weight(1f),
                )
                GlassNavigationItem(
                    iconRes = R.drawable.ic_routing_24dp,
                    label = stringResource(R.string.glass_servers),
                    selected = showServers,
                    showLabel = showLabels,
                    color = if (showServers) active else inactive,
                    onClick = onServers,
                    modifier = Modifier.weight(1f),
                )
                GlassNavigationItem(
                    iconRes = R.drawable.ic_subscriptions_24dp,
                    label = stringResource(R.string.glass_subscriptions),
                    showLabel = showLabels,
                    color = inactive,
                    onClick = onSubscriptions,
                    modifier = Modifier.weight(1f),
                )
                GlassNavigationItem(
                    iconRes = MainDestination.Logcat.iconRes,
                    label = stringResource(R.string.glass_logs),
                    showLabel = showLabels,
                    color = inactive,
                    onClick = onLogs,
                    modifier = Modifier.weight(1f),
                )
                GlassNavigationItem(
                    iconRes = MainDestination.Settings.iconRes,
                    label = stringResource(R.string.title_settings),
                    showLabel = showLabels,
                    color = inactive,
                    onClick = onSettings,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun GlassNavigationItem(
    iconRes: Int,
    label: String,
    showLabel: Boolean,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier,
    selected: Boolean = false,
) {
    Column(
        modifier
            .heightIn(min = 48.dp)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
    ) {
        Box(
            Modifier.background(
                if (selected) color.copy(alpha = 0.15f) else Color.Transparent,
                CircleShape,
            ).padding(horizontal = 9.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(iconRes),
                contentDescription = if (showLabel) null else label,
                modifier = Modifier.size(19.dp),
                tint = color,
            )
        }
        if (showLabel) {
            Text(
                label,
                color = color,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
