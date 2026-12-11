package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.handler.BatteryStatus
import com.v2ray.ang.handler.BatteryVpnStatus
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.GlassPreferenceGroup
import com.v2ray.ang.ui.mobile.compose.SettingsMenuItem
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.main.updateBatteryChoices
import com.v2ray.ang.vm.ConnectionProfilesViewModel
import kotlinx.coroutines.launch

@Composable
internal fun SmartConnectProtectionSettings(
    viewModel: ConnectionProfilesViewModel, palette: GlassPalette, onAndroidSettings: (() -> Unit)?,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var vpn by remember { mutableStateOf<BatteryVpnStatus?>(null) }
    LaunchedEffect(lifecycle, context) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            vpn = BatteryStatus.readVpn(context)
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var choice by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val saved = state.settings?.requireLockdown
    val selected = choice ?: saved
    GlassPreferenceGroup(stringResource(R.string.relay_sc_safety)) {
        Column(Modifier.selectableGroup()) {
            for (protected in listOf(false, true)) {
                Row(Modifier.fillMaxWidth().selectable(selected == protected, enabled = saved != null && !saving,
                    role = Role.RadioButton, onClick = { choice = protected }).padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected == protected, onClick = null, enabled = saved != null && !saving,
                        modifier = Modifier.width(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(if (protected) R.string.relay_sc_protected_choice else R.string.relay_sc_normal_choice),
                            color = palette.foreground, style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(if (protected) R.string.relay_sc_protected_description else R.string.relay_sc_normal_description),
                            color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        val lockdown = vpn?.lockdown ?: state.lockdown
        val warning = when {
            selected == true && lockdown == false -> R.string.relay_sc_lockdown_missing
            selected == false -> R.string.relay_sc_normal_warning
            else -> null
        }
        warning?.let {
            Text(stringResource(it), Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                color = palette.secondary, style = MaterialTheme.typography.bodySmall)
        }
        if (choice != null && choice != saved) {
            SmartSettingsActions(saving, onCancel = { choice = null }) {
                val value = choice ?: return@SmartSettingsActions
                saving = true
                scope.launch {
                    try {
                        if (viewModel.save { it.copy(requireLockdown = value) }) choice = null
                    } finally {
                        saving = false
                    }
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)) {
        SystemProtectionStatus(R.string.relay_battery_always, vpn?.alwaysOn,
            if (vpn == null) R.string.relay_battery_vpn_unknown else R.string.relay_battery_always_info, palette)
        SystemProtectionStatus(R.string.relay_battery_lockdown, vpn?.lockdown ?: state.lockdown,
            R.string.relay_battery_lockdown_info, palette)
        onAndroidSettings?.let { open ->
            SettingsMenuItem(title = stringResource(R.string.title_system_vpn_settings),
                subtitle = stringResource(R.string.summary_system_vpn_settings), onClick = open)
        }
    }
}

@Composable
private fun SystemProtectionStatus(title: Int, enabled: Boolean?, info: Int, palette: GlassPalette) {
    val status = when (enabled) {
        true -> R.string.relay_battery_enabled
        false -> R.string.relay_battery_disabled
        null -> R.string.relay_battery_unknown
    }
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text(listOf(stringResource(title), stringResource(status)).joinToString(" · "),
            color = palette.foreground, style = MaterialTheme.typography.labelLarge)
        Text(stringResource(info), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun SmartConnectBatterySettings(viewModel: ConnectionProfilesViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val saved = state.settings ?: return
    var wifi by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var mobile by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    GlassPreferenceGroup(stringResource(R.string.relay_sc_battery_profiles)) {
        SettingsSwitchItem(title = stringResource(R.string.profile_wifi),
            checked = wifi ?: saved.wifi.smart.saveBattery, onCheckedChange = { wifi = it.takeUnless { value -> value == saved.wifi.smart.saveBattery } }, enabled = !saving)
        SettingsSwitchItem(title = stringResource(R.string.soft_lte),
            checked = mobile ?: saved.mobile.smart.saveBattery, onCheckedChange = { mobile = it.takeUnless { value -> value == saved.mobile.smart.saveBattery } }, enabled = !saving)
        if (wifi != null || mobile != null) {
            SmartSettingsActions(saving, onCancel = { wifi = null; mobile = null }) {
                val wifiChoice = wifi
                val mobileChoice = mobile
                saving = true
                scope.launch {
                    try {
                        if (viewModel.save { it.updateBatteryChoices(wifiChoice, mobileChoice) }) {
                            wifi = null
                            mobile = null
                        }
                    } finally {
                        saving = false
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartSettingsActions(saving: Boolean, onCancel: () -> Unit, onSave: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onCancel, enabled = !saving) { Text(stringResource(android.R.string.cancel)) }
        TextButton(onClick = onSave, enabled = !saving) { Text(stringResource(R.string.glass_home_save)) }
    }
}
