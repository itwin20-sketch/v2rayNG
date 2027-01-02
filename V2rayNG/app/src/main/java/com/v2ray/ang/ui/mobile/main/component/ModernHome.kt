package com.v2ray.ang.ui.mobile.main.component

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.SettingsActivity
import com.v2ray.ang.ui.mobile.compose.*
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainUiState
import com.v2ray.ang.ui.mobile.main.SmartPhase
import com.v2ray.ang.vm.CheckUpdateViewModel
import com.v2ray.ang.vm.SmartConnectStatus

@Composable
internal fun ModernHome(
    state: MainUiState, server: ServerRowUiModel?, subscription: String?, palette: GlassPalette,
    updates: CheckUpdateViewModel, onAction: (MainAction) -> Unit, details: () -> Unit,
    navigate: (MainSection) -> Unit, open: (MainDestination) -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val smart by SmartConnectStatus.phase.collectAsStateWithLifecycle()
    val update by SmartConnectStatus.update.collectAsStateWithLifecycle()
    val status = vpnStatusLabel(state, smart, update?.verificationFor(state.runningServerGuid, state.connectedAtElapsedMillis))
    val stopping = state.isRunning || smart == SmartPhase.Recovering || smart == SmartPhase.Reserve
    val action = stringResource(if (stopping) R.string.glass_disconnect else R.string.glass_connect)
    val color = if (status == R.string.relay_vpn_confirmed_connected) palette.connected else palette.accent
    var selectors by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    BackHandler(selectors) { selectors = false }
    Column(Modifier.fillMaxSize().statusBarsPadding().relayTabSwipe(relayGesturesEnabled() && !selectors) {
        if (it > 0) navigate(MainSection.Servers)
    }) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
            if (selectors) {
                TextButton(onClick = { selectors = false }) { Text("‹  " + stringResource(R.string.relay_home_tab)) }
                Text(stringResource(R.string.relay_selectors), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.relay_selectors_info), color = palette.secondary)
                Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)) {
                    listOf("YouTube", "AI", stringResource(R.string.relay_games), stringResource(R.string.relay_custom_apps)).forEach {
                        Text(it, Modifier.padding(16.dp), color = palette.foreground)
                    }
                }
            } else {
                Text("RELAY", style = MaterialTheme.typography.titleLarge, letterSpacing = 4.sp, color = palette.foreground)
                RelayUpdateBanner(palette, updates)
                Text(stringResource(status), color = vpnStatusColor(status, palette), style = MaterialTheme.typography.titleMedium)
                val start = state.connectedAtElapsedMillis
                if (state.isRunning && start != null) ConnectionDuration(start, palette)
                else Text("00:00", color = palette.secondary)
                Box(Modifier.size(174.dp).background(Brush.radialGradient(listOf(color.copy(alpha = .24f), Color.Transparent))),
                    contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(136.dp).clip(CircleShape)
                        .background(Brush.linearGradient(listOf(color.copy(alpha = .28f), palette.surfaceBottom, color.copy(alpha = .12f))))
                        .border(1.dp, Brush.linearGradient(listOf(color, color.copy(alpha = .12f), color)), CircleShape)
                        .semantics { contentDescription = action }
                        .clickable(enabled = state.connectionTransition == null, role = Role.Button) {
                            relayHaptic(view)
                            onAction(MainAction.ToggleService)
                        }) { drawPowerSymbol(color, 24.dp.toPx(), 4.dp.toPx()) }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val actions = listOf(
                        R.drawable.ic_catalog_auto to "Smart Connect",
                        R.drawable.ic_routing_24dp to "Multihop",
                        R.drawable.ic_per_apps_24dp to stringResource(R.string.relay_selectors),
                        R.drawable.ic_more_vert_24dp to stringResource(R.string.relay_more_actions)
                    )
                    actions.forEachIndexed { index, (icon, label) ->
                        Column(Modifier.weight(1f).heightIn(min = 56.dp).clickable(role = Role.Button) {
                            relayHaptic(view)
                            when (index) {
                                0 -> context.startActivity(Intent(context, SettingsActivity::class.java).putExtra("relay_open_smart", true))
                                1 -> open(MainDestination.Multihop)
                                2 -> selectors = true
                                else -> more = true
                            }
                        }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(painterResource(icon), null, tint = palette.accent, modifier = Modifier.size(22.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 2,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = palette.foreground)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)) {
                    Row(Modifier.fillMaxWidth().clickable { navigate(MainSection.Servers) }.padding(start = 14.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(server?.remarks ?: stringResource(R.string.glass_choose_server), Modifier.weight(1f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis, color = palette.foreground)
                        val ping = state.connectionTest?.delayMillis?.takeIf { state.isRunning && it > 0 }
                            ?: server?.testDelayMillis?.takeIf { it > 0 }
                        TextButton(onClick = { onAction(MainAction.TestCurrentServer) }, enabled = state.isRunning) {
                            Text(ping?.let { stringResource(R.string.server_test_delay_value, it) } ?: stringResource(R.string.relay_ping))
                        }
                    }
                    HorizontalDivider(color = palette.edgeShadow.copy(alpha = .35f))
                    Row(Modifier.fillMaxWidth().clickable { navigate(MainSection.Subscriptions) }.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(painterResource(R.drawable.ic_subscriptions_24dp), null, Modifier.size(18.dp), tint = palette.accent)
                        Text(subscription ?: stringResource(R.string.glass_subscriptions), color = palette.secondary,
                            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        RelayNavigation(MainSection.Home, LocalDarkTheme.current, navigate)
    }
    if (more) AlertDialog(onDismissRequest = { more = false }, confirmButton = {}, text = {
        Column {
            TextButton(onClick = { more = false; details() }) { Text(stringResource(R.string.glass_home_statistics)) }
            for (destination in listOf(MainDestination.Diagnostics, MainDestination.PerAppProxy, MainDestination.CheckUpdate)) {
                TextButton(onClick = { more = false; open(destination) }) { Text(stringResource(destination.labelRes)) }
            }
        }
    })
}
