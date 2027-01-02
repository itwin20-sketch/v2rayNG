package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import com.v2ray.ang.ui.mobile.compose.relayTabSwipe
import com.v2ray.ang.ui.mobile.compose.relayGesturesEnabled
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.ui.mobile.compose.relayNoticeClearance
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.GlassNavigationShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.vm.SmartConnectStatus
import com.v2ray.ang.ui.mobile.main.SmartPhase
import com.v2ray.ang.ui.mobile.main.HomeTraffic
import com.v2ray.ang.ui.mobile.main.MainStatus
import com.v2ray.ang.ui.mobile.main.MainUiState
import com.v2ray.ang.vm.MainViewModel

enum class MainSection {
    Home, Servers, Subscriptions, Diagnostics, Settings;

    companion object {
        const val EXTRA = "com.v2ray.ang.MAIN_SECTION"
        const val GROUP_EXTRA = "com.v2ray.ang.CATALOG_GROUP"
    }
}

internal fun MainViewModel.connectionTestText(state: MainUiState): String? = when (val status = state.status) {
    MainStatus.Connected, MainStatus.Disconnected -> null
    is MainStatus.ConnectionTest -> state.connectionTest?.let { formatStatus(status) }
    else -> formatStatus(status)
}

@Composable
internal fun RelayCatalogDock(
    dark: Boolean,
    state: MainUiState,
    canPing: Boolean,
    subscriptionName: String?,
    panel: ControlPanel,
    preview: Boolean = false,
    canReconnect: Boolean = false,
    canPause: Boolean = false,
    paused: Boolean = false,
    onToggle: () -> Unit,
    onSideAction: (PanelAction) -> Unit,
    onPingMethod: () -> Unit,
    onNavigate: (MainSection) -> Unit,
) {
    val palette = glassPalette(dark)
    val liveSmart by SmartConnectStatus.phase.collectAsStateWithLifecycle()
    val smart = liveSmart.takeUnless { preview }
    val stopping = state.isRunning || smart == SmartPhase.Recovering || smart == SmartPhase.Reserve
    val update by SmartConnectStatus.update.collectAsStateWithLifecycle()
    val verified = update.takeUnless { preview }?.verificationFor(state.runningServerGuid, state.connectedAtElapsedMillis)
    val status = vpnStatusLabel(state, smart, verified)
    val statusText = stringResource(status)
    val action = if (stopping) R.string.glass_disconnect else R.string.glass_connect
    val side: @Composable (PanelAction, Modifier) -> Unit = { item, modifier ->
        if (item == PanelAction.Ping) {
            val progress = state.bulkPingProgress
            val canTapPing = canPing || progress != null
            val pingLabel = stringResource(if (progress == null) R.string.title_real_ping_all_server else R.string.relay_stop_ping)
            val methodLabel = stringResource(R.string.relay_ping_method)
            val tint = if (canTapPing) palette.accent else LocalContentColor.current
            Box(
                modifier.heightIn(min = 48.dp)
                    .then(if (palette.liquidOpacity != null) Modifier.glassSurface(palette, GlassNavigationShape)
                        else Modifier.clip(GlassNavigationShape).border(1.dp, palette.edgeShadow, GlassNavigationShape))
                    .combinedClickable(
                        enabled = canTapPing, role = Role.Button,
                        onClickLabel = pingLabel, onClick = { onSideAction(PanelAction.Ping) },
                        onLongClickLabel = methodLabel, onLongClick = onPingMethod.takeIf { progress == null },
                    ).padding(horizontal = 5.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (progress == null) {
                        Icon(painterResource(R.drawable.ic_relay_ping), null, Modifier.size(17.dp), tint = tint)
                    } else {
                        CircularProgressIndicator(Modifier.size(17.dp), color = tint, strokeWidth = 2.dp, trackColor = Color.Transparent)
                    }
                    Text(progress ?: stringResource(R.string.relay_ping), color = tint,
                        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            val label = stringResource(if (item == PanelAction.Pause && paused) R.string.relay_vpn_resume else item.label)
            RelayDockIcon(item.icon, label, if (item == PanelAction.Subscription) subscriptionName ?: label else label,
                preview || when (item) {
                    PanelAction.Reconnect -> canReconnect
                    PanelAction.Pause -> canPause
                    else -> true
                }, { onSideAction(item) }, modifier, palette)
        }
    }
    val tabGestures = relayGesturesEnabled()
    Column(Modifier.fillMaxWidth().then(if (preview) Modifier else relayNoticeClearance())
        .relayTabSwipe(!preview && tabGestures) { step -> if (step > 0) onNavigate(MainSection.Subscriptions) else if (com.v2ray.ang.ui.mobile.compose.RelayInterface.modern) onNavigate(MainSection.Home) }
        .background(if (palette.liquidOpacity != null) Color.Transparent else palette.navigationSurface), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val (left, right) = panel.sides
            val sideModifier = Modifier.weight(1f).fillMaxHeight()
            side(left, sideModifier)
            Button(
                onClick = onToggle,
                enabled = state.connectionTransition == null,
                shape = GlassNavigationShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (palette.liquidOpacity != null) Color.Transparent else palette.accent,
                    contentColor = if (palette.liquidOpacity != null) palette.foreground else if (dark) palette.backdropTop else Color.White,
                ),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                modifier = Modifier.weight(2f).fillMaxHeight().heightIn(min = 48.dp)
                    .then(if (palette.liquidOpacity != null) Modifier.glassSurface(
                        palette.copy(edgeShadow = palette.accent, surfaceTop = androidx.compose.ui.graphics.lerp(
                            palette.surfaceTop, palette.accent, 0.18f,
                        )),
                        GlassNavigationShape,
                    ) else Modifier)
                    .semantics { stateDescription = statusText },
            ) {
                Text(stringResource(if (state.connectionTransition != null) status else action),
                    textAlign = TextAlign.Center)
            }
            side(right, sideModifier)
        }
        if (!preview) RelayNavigation(MainSection.Servers, dark, onNavigate)
    }
}

@Composable
private fun RelayDockIcon(
    icon: Int,
    label: String,
    caption: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    palette: GlassPalette,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = GlassNavigationShape,
        border = if (palette.liquidOpacity != null) null else BorderStroke(1.dp, palette.edgeShadow),
        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 3.dp),
        modifier = modifier.heightIn(min = 48.dp).then(
            if (palette.liquidOpacity != null) Modifier.glassSurface(palette, GlassNavigationShape) else Modifier,
        ),
    ) {
        val tint = if (enabled) palette.accent else LocalContentColor.current
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(painterResource(icon), label, Modifier.size(17.dp), tint = tint)
            Text(
                caption,
                color = tint,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun RelayNavigation(section: MainSection, dark: Boolean, onNavigate: (MainSection) -> Unit) {
    val modern = com.v2ray.ang.ui.mobile.compose.RelayInterface.modern
    val sections = listOfNotNull(MainSection.Home.takeIf { modern }, MainSection.Servers, MainSection.Subscriptions, MainSection.Settings)
    val index = sections.indexOf(section)
    val next = sections.getOrNull(index + 1).takeIf { index >= 0 }
    val previous = sections.getOrNull(index - 1)
    val tabSwipes by com.v2ray.ang.handler.SettingsChangeManager.tabSwipes.collectAsStateWithLifecycle()
    val enabled = tabSwipes ?: com.v2ray.ang.handler.MmkvManager.decodeSettingsBool(com.v2ray.ang.AppConfig.PREF_RELAY_TAB_SWIPES, true)
    com.v2ray.ang.ui.mobile.compose.RelayRowSwipe(enabled && index >= 0, previous != null, glassPalette(dark),
        { next?.let(onNavigate) }, { previous?.let(onNavigate) },
        R.drawable.ic_nav_servers_24dp, R.drawable.ic_nav_servers_24dp, canSwipeLeft = next != null) {
    GlassHomeNavigation(
        section = section,
        dark = dark,
        onHome = if (modern) ({ onNavigate(MainSection.Home) }) else null,
        onServers = { onNavigate(MainSection.Servers) },
        onSubscriptions = { onNavigate(MainSection.Subscriptions) },
        onSettings = { onNavigate(MainSection.Settings) },
    )
    }
}
