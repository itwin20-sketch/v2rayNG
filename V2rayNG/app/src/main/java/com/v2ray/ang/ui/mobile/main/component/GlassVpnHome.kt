package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.vm.MainViewModel

internal fun glassHomeBackground(dark: Boolean): Brush = Brush.linearGradient(
    if (dark) {
        listOf(Color(0xFF071029), Color(0xFF102E63), Color(0xFF080F24), Color(0xFF123C56))
    } else {
        listOf(Color(0xFFF4F8FF), Color(0xFFC8DBFF), Color(0xFFE5EDFF), Color(0xFFCFEFF7))
    }
)

@Composable
internal fun GlassVpnHome(
    mainViewModel: MainViewModel,
    selectedGuid: String?,
    isRunning: Boolean,
    testText: String?,
    dark: Boolean,
    onAction: (MainAction) -> Unit,
    onServers: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val loadedServer by produceState<ServerRowUiModel?>(null, mainViewModel, selectedGuid) {
        value = selectedGuid?.let { mainViewModel.loadHomeServer(it) }
    }
    val server = loadedServer?.takeIf { it.guid == selectedGuid }
    val foreground = if (dark) Color(0xFFF2F7FF) else Color(0xFF10264A)
    val secondary = if (dark) Color(0xFFCAD8F4) else Color(0xFF334F76)
    val accent = if (dark) Color(0xFF8BDCFF) else Color(0xFF1254C3)
    val actionLabel = stringResource(if (isRunning) R.string.glass_disconnect else R.string.glass_connect)

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.glass_vpn),
                    color = foreground,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(onClick = onSettings, modifier = Modifier.glassCapsule(dark)) {
                    Icon(
                        painterResource(R.drawable.ic_settings_24dp),
                        contentDescription = stringResource(R.string.title_settings),
                        tint = foreground,
                    )
                }
            }

            GlassConnectionOrb(isRunning, dark)
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(10.dp)
                        .background(if (isRunning) accent else secondary, CircleShape)
                )
                Text(
                    stringResource(
                        if (isRunning) R.string.connection_connected_tv else R.string.connection_not_connected
                    ),
                    color = foreground,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .glassCapsule(dark)
                    .clickable(role = Role.Button, onClick = onServers)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_routing_24dp), null, tint = accent)
                Column(Modifier.weight(1f)) {
                    Text(
                        server?.remarks?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.glass_choose_server),
                        color = foreground,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (server != null) {
                        Text(
                            server.typeDescription,
                            color = secondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (server != null && server.testDelayMillis > 0) {
                    Text(
                        stringResource(R.string.server_test_delay_value, server.testDelayMillis),
                        color = secondary,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF2464CA), Color(0xFF103C9E), Color(0xFF214FC2))
                        )
                    )
                    .border(1.dp, Color(0xFF86B8FF), CircleShape)
                    .clickable(role = Role.Button) { onAction(MainAction.ToggleService) }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    actionLabel,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
            }

            if (isRunning) {
                TextButton(onClick = { onAction(MainAction.TestCurrentServer) }) {
                    Text(
                        stringResource(R.string.connection_test_pending),
                        color = accent,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (testText != null) {
                Text(testText, color = secondary, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun GlassConnectionOrb(isRunning: Boolean, dark: Boolean) {
    val glow by animateFloatAsState(
        targetValue = if (isRunning) 1f else 0.45f,
        animationSpec = tween(240),
        label = "Connection glow",
    )
    Canvas(Modifier.size(184.dp)) {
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
        drawOval(
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.70f), Color.Transparent)),
            topLeft = Offset(radius * 0.53f, radius * 0.28f),
            size = Size(radius * 0.94f, radius * 0.49f),
        )

        val symbolColor = if (dark) Color(0xFFE1F5FF) else Color(0xFF1B4F9D)
        val iconRadius = radius * 0.31f
        val strokeWidth = 3.dp.toPx()
        drawArc(
            color = symbolColor,
            startAngle = -49f,
            sweepAngle = 278f,
            useCenter = false,
            topLeft = center - Offset(iconRadius, iconRadius) + Offset(0f, radius * 0.06f),
            size = Size(iconRadius * 2f, iconRadius * 2f),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )
        drawLine(
            symbolColor,
            start = center - Offset(0f, radius * 0.38f),
            end = center,
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
internal fun GlassHomeNavigation(
    showServers: Boolean,
    dark: Boolean,
    onHome: () -> Unit,
    onServers: () -> Unit,
    onSubscriptions: () -> Unit,
) {
    val selected = if (dark) Color(0xFFB1E4FF) else Color(0xFF103F9C)
    val unselected = if (dark) Color(0xFFD1DDF3) else Color(0xFF334F76)
    val colors = NavigationBarItemDefaults.colors(
        selectedIconColor = selected,
        selectedTextColor = selected,
        unselectedIconColor = unselected,
        unselectedTextColor = unselected,
        indicatorColor = selected.copy(alpha = 0.12f),
    )
    Box(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars),
        contentAlignment = Alignment.Center,
    ) {
        NavigationBar(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
                .glassCapsule(dark),
            containerColor = Color.Transparent,
            tonalElevation = 0.dp,
            windowInsets = WindowInsets(0, 0, 0, 0),
        ) {
            NavigationBarItem(
                selected = !showServers,
                onClick = onHome,
                icon = { Icon(painterResource(R.drawable.ic_privacy_24dp), null) },
                label = { Text(stringResource(R.string.glass_vpn)) },
                colors = colors,
            )
            NavigationBarItem(
                selected = showServers,
                onClick = onServers,
                icon = { Icon(painterResource(R.drawable.ic_routing_24dp), null) },
                label = { Text(stringResource(R.string.glass_servers), maxLines = 1) },
                colors = colors,
            )
            NavigationBarItem(
                selected = false,
                onClick = onSubscriptions,
                icon = { Icon(painterResource(R.drawable.ic_subscriptions_24dp), null) },
                label = { Text(stringResource(R.string.glass_subscriptions), maxLines = 1) },
                colors = colors,
            )
        }
    }
}

private fun Modifier.glassCapsule(dark: Boolean): Modifier = clip(CircleShape)
    .background(
        Brush.verticalGradient(
            if (dark) listOf(Color(0xCC284573), Color(0xE5122447))
            else listOf(Color(0xEFFFFFFF), Color(0xBBEDF5FF))
        )
    )
    .border(
        1.dp,
        Brush.linearGradient(
            listOf(Color.White.copy(alpha = if (dark) 0.38f else 0.95f), Color(0x6685B8FF))
        ),
        CircleShape,
    )
