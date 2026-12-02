package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.SettingsListItem
import com.v2ray.ang.ui.mobile.main.MainUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class PanelAction(val label: Int, val icon: Int) {
    Subscription(R.string.soft_subscription, R.drawable.ic_subscriptions_24dp),
    Ping(R.string.relay_ping, R.drawable.ic_relay_ping),
    Search(R.string.relay_search_server, R.drawable.ic_search_24dp),
    Favorites(R.string.browser_favorites, R.drawable.ic_relay_star),
    Recent(R.string.relay_recent_servers, R.drawable.ic_relay_clock),
    Reconnect(R.string.relay_vpn_reconnect, R.drawable.ic_refresh_24dp),
    Doctor(R.string.doctor_title, R.drawable.ic_stopwatch_24dp),
    Pause(R.string.relay_vpn_pause, R.drawable.ic_relay_pause),
}

internal enum class PanelMode(val label: Int) {
    Standard(R.string.relay_panel_standard), Mirrored(R.string.relay_panel_mirror), Custom(R.string.relay_panel_custom),
}

internal data class ControlPanel(
    val mode: PanelMode = PanelMode.Standard,
    val left: PanelAction = PanelAction.Subscription,
    val right: PanelAction = PanelAction.Ping,
) {
    val sides get() = when (mode) {
        PanelMode.Standard -> PanelAction.Subscription to PanelAction.Ping
        PanelMode.Mirrored -> PanelAction.Ping to PanelAction.Subscription
        PanelMode.Custom -> left to right
    }

    fun encode() = "${mode.name}:${left.name}:${right.name}"

    companion object {
        fun decode(value: String?): ControlPanel {
            val fields = value?.split(':', limit = 3) ?: return ControlPanel()
            val mode = PanelMode.entries.find { it.name == fields.getOrNull(0) } ?: return ControlPanel()
            return ControlPanel(mode,
                PanelAction.entries.find { it.name == fields.getOrNull(1) } ?: PanelAction.Subscription,
                PanelAction.entries.find { it.name == fields.getOrNull(2) } ?: PanelAction.Ping)
        }
    }
}

internal object ControlPanelSettings {
    private val current = MutableStateFlow(read())
    val state = current.asStateFlow()

    fun refresh() { current.value = read() }

    fun save(panel: ControlPanel) {
        if (MmkvManager.encodeSettings(AppConfig.PREF_RELAY_CONTROL_PANEL, panel.encode())) current.value = panel
    }

    private fun read() = ControlPanel.decode(MmkvManager.decodeSettingsString(AppConfig.PREF_RELAY_CONTROL_PANEL))
}

@Composable
internal fun ControlPanelPreference() {
    val panel by ControlPanelSettings.state.collectAsStateWithLifecycle()
    SettingsListItem(
        title = stringResource(R.string.relay_control_panel),
        entries = PanelMode.entries.map { stringResource(it.label) },
        values = PanelMode.entries.map { it.name },
        selectedValue = panel.mode.name,
        onSelected = { ControlPanelSettings.save(panel.copy(mode = PanelMode.valueOf(it))) },
    )
    if (panel.mode == PanelMode.Custom) {
        listOf(R.string.relay_panel_left to panel.left, R.string.relay_panel_right to panel.right).forEach { (label, action) ->
            SettingsListItem(
                title = stringResource(label),
                entries = PanelAction.entries.map { stringResource(it.label) },
                values = PanelAction.entries.map { it.name },
                selectedValue = action.name,
                onSelected = { value ->
                    val selected = PanelAction.valueOf(value)
                    ControlPanelSettings.save(if (label == R.string.relay_panel_left) panel.copy(left = selected) else panel.copy(right = selected))
                },
            )
        }
    }
    Text(stringResource(R.string.relay_panel_preview), color =
        com.v2ray.ang.ui.mobile.compose.glassPalette(LocalDarkTheme.current).foreground)
    RelayCatalogDock(
        dark = LocalDarkTheme.current, state = MainUiState(), panel = panel, preview = true,
        canPing = true, subscriptionName = null, onToggle = {}, onSideAction = {},
        onPingMethod = {}, onNavigate = {},
    )
    TextButton(onClick = { ControlPanelSettings.save(ControlPanel()) }) {
        Text(stringResource(R.string.relay_panel_reset))
    }
}
