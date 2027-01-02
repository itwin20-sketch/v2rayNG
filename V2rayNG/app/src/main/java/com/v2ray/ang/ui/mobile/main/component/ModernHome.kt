package com.v2ray.ang.ui.mobile.main.component

import android.content.Intent
import android.text.format.Formatter
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.subscriptionDisplayName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModernHome(
    state: MainUiState, server: ServerRowUiModel?, subscription: String?, palette: GlassPalette,
    updates: CheckUpdateViewModel, onAction: (MainAction) -> Unit, details: () -> Unit,
    navigate: (MainSection) -> Unit, open: (MainDestination) -> Unit,
    quickPick: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val smart by SmartConnectStatus.phase.collectAsStateWithLifecycle()
    val update by SmartConnectStatus.update.collectAsStateWithLifecycle()
    val status = vpnStatusLabel(state, smart, update?.verificationFor(state.runningServerGuid, state.connectedAtElapsedMillis))
    val stopping = state.isRunning || smart == SmartPhase.Recovering || smart == SmartPhase.Reserve
    val action = stringResource(if (stopping) R.string.glass_disconnect else R.string.glass_connect)
    val color by animateColorAsState(
        if (status == R.string.relay_vpn_confirmed_connected) palette.connected else palette.accent,
        tween(320), label = "connection tint"
    )
    val scale by animateFloatAsState(when {
        state.connectionTransition != null -> .93f
        state.isRunning -> 1.04f
        else -> 1f
    }, tween(240), label = "power size")
    val chain = state.isRunning && server?.profile?.strictChainGuids != null
    val smartActive = !chain && (smart != null || state.isRunning &&
        update?.verificationFor(state.runningServerGuid, state.connectedAtElapsedMillis) != null)
    val subscriptionId = server?.profile?.subscriptionId
    var revision by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { revision++ }
    val account by produceState<com.v2ray.ang.dto.entities.SubscriptionItem?>(null, subscriptionId, revision, subscription) {
        value = null
        value = withContext(Dispatchers.IO) {
            subscriptionId?.takeIf { it.isNotBlank() }?.let(MmkvManager::decodeSubscription)
        }
    }
    var selectors by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    BackHandler(selectors) { selectors = false }
    Column(Modifier.fillMaxSize().statusBarsPadding().relayTabSwipe(relayGesturesEnabled() && !selectors) {
        if (it > 0) navigate(MainSection.Servers)
    }) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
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
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Image(painterResource(R.drawable.relay_logo), null, Modifier.size(34.dp))
                    Text("RELAY", Modifier.weight(1f), fontSize = 21.sp, letterSpacing = 2.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = palette.foreground)
                    Text(BuildConfig.VERSION_NAME, color = palette.secondary, style = MaterialTheme.typography.labelMedium)
                }
                RelayUpdateBanner(palette, updates)
                Text(stringResource(status), color = vpnStatusColor(status, palette), style = MaterialTheme.typography.titleMedium)
                val start = state.connectedAtElapsedMillis
                if (state.isRunning && start != null) ConnectionDuration(start, palette)
                else Text("00:00", color = palette.secondary)
                Box(Modifier.size(196.dp).background(Brush.radialGradient(listOf(color.copy(alpha = .36f), Color.Transparent))),
                    contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(142.dp).graphicsLayer { scaleX = scale; scaleY = scale }.then(if (palette.liquidOpacity != null) Modifier.glassSurface(palette, CircleShape, GlassTokens.Lens)
                            else Modifier.clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color.White.copy(alpha = .22f), color.copy(alpha = .25f), palette.surfaceBottom, color.copy(alpha = .18f))))
                        .border(1.dp, Brush.linearGradient(listOf(color, color.copy(alpha = .12f), color)), CircleShape))
                        .semantics { contentDescription = action }
                        .clickable(enabled = state.connectionTransition == null, role = Role.Button) {
                            relayHaptic(view)
                            onAction(MainAction.ToggleService)
                        }) {
                            if (palette.liquidOpacity == null) drawCircle(color.copy(alpha = .22f), size.minDimension * .43f,
                                style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                            drawPowerSymbol(color, 26.dp.toPx(), 4.dp.toPx())
                        }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    val actions = listOf(
                        R.drawable.ic_catalog_auto to "Smart Connect",
                        R.drawable.ic_routing_24dp to "Multihop",
                        R.drawable.ic_per_apps_24dp to stringResource(R.string.relay_selectors),
                        R.drawable.ic_more_vert_24dp to stringResource(R.string.relay_more_actions)
                    )
                    actions.forEachIndexed { index, (icon, label) ->
                        val active = when (index) {
                            0 -> smartActive
                            1 -> chain
                            2 -> selectors
                            else -> more
                        }
                        Column(Modifier.weight(1f).heightIn(min = 68.dp).glassSurface(if (active && palette.liquidOpacity != null) palette.copy(edgeShadow = palette.accent) else palette, GlassCardShape)
                            .then(if (active) Modifier.background(palette.accent.copy(alpha = .14f))
                                .then(if (palette.liquidOpacity == null) Modifier.border(1.dp, palette.accent, GlassCardShape) else Modifier) else Modifier)
                            .clickable(role = Role.Button) {
                            relayHaptic(view)
                            when (index) {
                                0 -> context.startActivity(Intent(context, SettingsActivity::class.java).putExtra("relay_open_smart", true))
                                1 -> open(MainDestination.Multihop)
                                2 -> selectors = true
                                else -> more = true
                            }
                        }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                            Icon(painterResource(icon), null, tint = palette.accent, modifier = Modifier.size(22.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 2,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = palette.foreground)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)) {
                    Row(Modifier.fillMaxWidth().clickable { navigate(MainSection.Servers) }.padding(start = 14.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_nav_servers_24dp), null, Modifier.padding(end = 10.dp).size(18.dp), tint = palette.accent)
                        Text(server?.remarks?.let(::compactLabel) ?: stringResource(R.string.glass_choose_server), Modifier.weight(1f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis, color = palette.foreground)
                        val ping = state.connectionTest?.delayMillis?.takeIf { state.isRunning && it > 0 }
                            ?: server?.testDelayMillis?.takeIf { it > 0 }
                        TextButton(onClick = { onAction(MainAction.TestCurrentServer) }, enabled = state.isRunning) {
                            Text(ping?.let { stringResource(R.string.server_test_delay_value, it) } ?: stringResource(R.string.relay_ping))
                        }
                        IconButton(onClick = quickPick) {
                            Icon(painterResource(R.drawable.ic_expand_more_24dp), stringResource(R.string.relay_recent_servers), Modifier.size(20.dp), tint = palette.secondary)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)) {
                    Row(Modifier.fillMaxWidth().clickable { navigate(MainSection.Subscriptions) }.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(painterResource(R.drawable.ic_subscriptions_24dp), null, Modifier.size(18.dp), tint = palette.accent)
                        Column(Modifier.weight(1f)) {
                            val title = account?.let(::subscriptionDisplayName) ?: subscription
                            Text(title?.let(::compactLabel) ?: stringResource(R.string.glass_subscriptions),
                                color = palette.foreground, style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            account?.usageInfo?.let { usage ->
                                val quota = usage.remainingBytes?.let {
                                    stringResource(R.string.relay_sub_traffic_remaining, Formatter.formatShortFileSize(context, it))
                                } ?: if (usage.total == 0L && usage.quotaReported == true) stringResource(R.string.sub_info_unlimited) else null
                                val expiry = usage.expire.takeIf { it in 1..253402300799L }?.let {
                                    val date = android.text.format.DateFormat.getDateFormat(context).format(java.util.Date(it * 1000))
                                    stringResource(if (it <= System.currentTimeMillis() / 1000) R.string.relay_sub_expired else R.string.relay_valid_until, date)
                                }
                                val summary = listOfNotNull(quota, expiry).joinToString(" · ")
                                if (summary.isNotBlank()) Text(summary, color = palette.secondary, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
        RelayNavigation(MainSection.Home, LocalDarkTheme.current, navigate)
    }
    if (more) ModalBottomSheet(onDismissRequest = { more = false },
        modifier = if (palette.liquidOpacity != null) Modifier.glassSurface(palette, BottomSheetDefaults.ExpandedShape, GlassTokens.Overlay) else Modifier,
        containerColor = if (palette.liquidOpacity != null) Color.Transparent else palette.surfaceTop) {
        val actions = listOf(MainDestination.Diagnostics, MainDestination.PerAppProxy, MainDestination.CheckUpdate)
        DropdownMenuItem(text = { Text(stringResource(R.string.glass_home_statistics)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_relay_ping), null, tint = palette.accent) },
            onClick = { more = false; details() })
        actions.forEach { destination ->
            DropdownMenuItem(text = { Text(stringResource(destination.labelRes)) },
                leadingIcon = { Icon(painterResource(destination.iconRes), null, tint = palette.accent) },
                onClick = { more = false; open(destination) })
        }
    }
}
