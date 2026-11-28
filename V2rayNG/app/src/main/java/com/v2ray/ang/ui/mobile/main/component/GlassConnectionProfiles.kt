package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.main.ConnectionProfiles
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.ProfileServer
import com.v2ray.ang.ui.mobile.main.ServerRegion
import com.v2ray.ang.ui.mobile.main.SmartOptions
import com.v2ray.ang.ui.mobile.main.serverCountryCodes
import com.v2ray.ang.ui.mobile.main.serverCountryFlag
import com.v2ray.ang.vm.ConnectionProfilesState
import com.v2ray.ang.vm.ConnectionProfilesViewModel
import com.v2ray.ang.vm.ProfileNotice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun ProfileMode.title() = when (this) {
    ProfileMode.Auto -> R.string.profile_auto
    ProfileMode.Wifi -> R.string.profile_wifi
    ProfileMode.Mobile -> R.string.profile_mobile
}

private fun ProfileNetwork.title() = when (this) {
    ProfileNetwork.Offline -> R.string.profile_offline
    ProfileNetwork.Wifi -> R.string.profile_wifi
    ProfileNetwork.Mobile -> R.string.profile_network_mobile
    ProfileNetwork.Other -> R.string.profile_network_other
}

@Composable
internal fun GlassConnectionProfiles(
    viewModel: ConnectionProfilesViewModel,
    palette: GlassPalette,
    onAndroidSettings: () -> Unit,
    onRequestWifiPermission: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }
    val settings = state.settings
    Column(
        Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape).padding(horizontal = 9.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        ProfileModes(settings?.mode, palette, viewModel::select)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.profile_current_network, stringResource(state.link.network.title())),
                    color = palette.foreground, style = MaterialTheme.typography.labelMedium)
                val active = state.applied?.let { stringResource(it.title()) } ?: stringResource(R.string.profile_no_active)
                Text(stringResource(R.string.profile_active, active), color = palette.secondary,
                    style = MaterialTheme.typography.labelSmall)
            }
            TextButton(onClick = { editing = true }, enabled = settings != null) {
                Text(stringResource(R.string.profile_setup))
            }
        }
        val notice = when (state.notice) {
            ProfileNotice.None -> null
            ProfileNotice.Switching -> R.string.dock_reconnecting
            ProfileNotice.NoServer -> R.string.profile_no_server
            ProfileNotice.ProtectionRequired -> R.string.profile_protection_required
            ProfileNotice.PermissionRequired -> R.string.profile_vpn_permission
            ProfileNotice.Failed -> R.string.profile_failed
        }
        if (notice != null) Text(stringResource(notice), color = palette.secondary,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 5.dp))
    }
    if (editing && settings != null) {
        LaunchedEffect(viewModel) { viewModel.refreshServers() }
        ProfileEditor(settings, state, palette, viewModel, onAndroidSettings, onRequestWifiPermission) { editing = false }
    }
}

@Composable
private fun ProfileModes(current: ProfileMode?, palette: GlassPalette, onSelect: (ProfileMode) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (mode in ProfileMode.entries) {
            val active = mode == current
            TextButton(
                onClick = { onSelect(mode) },
                enabled = current != null,
                modifier = Modifier.weight(1f).glassSurface(palette, GlassCardShape)
                    .background(palette.accent.copy(alpha = if (active) 0.19f else 0f))
                    .semantics { selected = active },
            ) {
                Text(stringResource(mode.title()), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private val profilesSaver = Saver<ConnectionProfiles, String>(
    save = { ConnectionProfilesStorage.encode(it) },
    restore = ConnectionProfilesStorage::decode,
)

@Composable
private fun ProfileEditor(
    initial: ConnectionProfiles,
    state: ConnectionProfilesState,
    palette: GlassPalette,
    viewModel: ConnectionProfilesViewModel,
    onAndroidSettings: () -> Unit,
    onWifiPermission: () -> Unit,
    onClose: () -> Unit,
) {
    var draft by rememberSaveable(stateSaver = profilesSaver) { mutableStateOf(initial) }
    var editing by rememberSaveable { mutableStateOf(ProfileMode.Wifi) }
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    var trustedInput by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val serverNames = remember(state.servers) { state.servers.associateBy(ProfileServer::guid) }
    val rules = draft.rules(editing)
    fun normalizedName(guid: String?): String? = guid?.let { serverNames[it]?.title }
    ProfileDialog(stringResource(R.string.profile_setup), palette, { if (!saving) onClose() }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (option in listOf(ProfileMode.Wifi, ProfileMode.Mobile)) {
                TextButton(onClick = { editing = option }, enabled = !saving,
                    modifier = Modifier.weight(1f).glassSurface(palette, GlassCardShape)
                        .background(palette.accent.copy(alpha = if (editing == option) 0.17f else 0f))) {
                    Text(stringResource(option.title()))
                }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 410.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            item {
                ProfileToggle(R.string.profile_autoconnect, rules.autoConnect, palette) { next ->
                    draft = draft.edit(editing, rules.copy(autoConnect = next))
                }
            }
            item {
                val smart = rules.smart
                fun updateSmart(next: SmartOptions) {
                    draft = draft.edit(editing, rules.copy(smart = next))
                }
                ProfileToggle(R.string.smart_title, smart.enabled, palette) { updateSmart(smart.copy(enabled = it)) }
                if (smart.enabled) {
                    val intervals = listOf(15, 30, 45, 60, 90, 120, 180, 240, 300)
                    SmartSetting(
                        stringResource(R.string.smart_interval, smart.intervalSeconds), palette,
                        intervals.lastOrNull { it < smart.intervalSeconds },
                        intervals.firstOrNull { it > smart.intervalSeconds },
                    ) { updateSmart(smart.copy(intervalSeconds = it)) }
                    SmartSetting(
                        stringResource(R.string.smart_attempts, smart.maxAttempts), palette,
                        (smart.maxAttempts - 1).takeIf { it >= 1 }, (smart.maxAttempts + 1).takeIf { it <= 8 },
                    ) { updateSmart(smart.copy(maxAttempts = it)) }
                    ProfileToggle(R.string.smart_battery, smart.saveBattery, palette) {
                        updateSmart(smart.copy(saveBattery = it))
                    }
                    Text(stringResource(R.string.smart_hint), color = palette.secondary,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                ProfileToggle(R.string.profile_keep_country, rules.keepCountry, palette) { next ->
                    draft = draft.edit(editing, rules.copy(keepCountry = next))
                }
                if (rules.lastCountry != null) {
                    TextButton(onClick = { draft = draft.edit(editing, rules.copy(lastCountry = null)) }) {
                        Text(stringResource(R.string.profile_forget_country, rules.lastCountry))
                    }
                }
            }
            item {
                Text(stringResource(R.string.profile_primary), color = palette.foreground,
                    style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { picker = "primary" }) {
                    Text(normalizedName(rules.primary) ?: stringResource(R.string.profile_choose_server))
                }
                if (rules.primary != null) TextButton(onClick = { draft = draft.edit(editing, rules.copy(primary = null)) }) {
                    Text(stringResource(R.string.acc_delete))
                }
            }
            item {
                Text(stringResource(R.string.profile_reserve), color = palette.foreground,
                    style = MaterialTheme.typography.titleSmall)
                TextButton(enabled = rules.reserves.size < ConnectionProfilesStorage.MAX_RESERVES,
                    onClick = { picker = "reserve" }) {
                    Text(stringResource(R.string.profile_add_server))
                }
            }
            items(rules.reserves, key = { "reserve-$it" }) { guid ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(normalizedName(guid) ?: stringResource(R.string.profile_missing_server),
                        Modifier.weight(1f), color = palette.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { draft = draft.edit(editing, rules.copy(reserves = rules.reserves - guid)) }) {
                        Text(stringResource(R.string.acc_delete))
                    }
                }
            }
            item {
                TextButton(onClick = { picker = "regions" }) { Text(stringResource(R.string.profile_excluded_regions)) }
                TextButton(onClick = { picker = "countries" }) { Text(stringResource(R.string.profile_excluded_countries)) }
                if (rules.excludedCountries.isNotEmpty()) {
                    Text(rules.excludedCountries.sorted().joinToString(" · ") { serverCountryFlag(it) + " " + it },
                        color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (editing == ProfileMode.Wifi) {
                item {
                    Text(stringResource(R.string.profile_trusted), color = palette.foreground,
                        style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.profile_trusted_hint), color = palette.secondary,
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        trustedInput, { trustedInput = it.take(32) }, label = { Text(stringResource(R.string.profile_ssid)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    val entered = ConnectionProfilesStorage.normalizedSsid(trustedInput)
                    val current = state.link.ssid
                    val room = draft.trustedWifi.size < ConnectionProfilesStorage.MAX_TRUSTED
                    TextButton(enabled = entered != null && room, onClick = {
                        if (entered != null) {
                            draft = draft.copy(trustedWifi = draft.trustedWifi + entered)
                            trustedInput = ""
                        }
                    }) { Text(stringResource(R.string.svc_add_action)) }
                    if (current != null) {
                        TextButton(enabled = room, onClick = { draft = draft.copy(trustedWifi = draft.trustedWifi + current) }) {
                            Text(stringResource(R.string.profile_use_wifi, current))
                        }
                    } else {
                        TextButton(onClick = onWifiPermission) { Text(stringResource(R.string.profile_wifi_permission)) }
                    }
                }
                items(draft.trustedWifi.sorted(), key = { "wifi-$it" }) { name ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f), color = palette.secondary)
                        TextButton(onClick = { draft = draft.copy(trustedWifi = draft.trustedWifi - name) }) {
                            Text(stringResource(R.string.acc_delete))
                        }
                    }
                }
            }
            item {
                Text(stringResource(if (state.lockdown == true) R.string.profile_protected else R.string.profile_protection_hint),
                    color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onAndroidSettings) { Text(stringResource(R.string.title_system_vpn_settings)) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onClose, enabled = !saving) { Text(stringResource(android.R.string.cancel)) }
            TextButton(onClick = {
                saving = true
                scope.launch {
                    try {
                        if (viewModel.save { current ->
                            draft.copy(mode = current.mode,
                                wifi = draft.wifi.copy(lastCountry =
                                    if (draft.wifi.lastCountry == initial.wifi.lastCountry) current.wifi.lastCountry
                                    else draft.wifi.lastCountry),
                                mobile = draft.mobile.copy(lastCountry =
                                    if (draft.mobile.lastCountry == initial.mobile.lastCountry) current.mobile.lastCountry
                                    else draft.mobile.lastCountry))
                        }) onClose()
                    } finally { saving = false }
                }
            }, enabled = !saving) { Text(stringResource(R.string.glass_home_save)) }
        }
    }
    when (picker) {
        "primary", "reserve" -> ProfileServerPicker(
            state.servers.filter { if (picker == "reserve") it.guid != rules.primary && it.guid !in rules.reserves else true },
            palette, { picker = null },
        ) { guid ->
            val updated = if (picker == "primary") rules.copy(primary = guid, reserves = rules.reserves - guid)
            else rules.copy(reserves = rules.reserves + guid)
            draft = draft.edit(editing, updated)
            picker = null
        }
        "regions" -> ProfileDialog(stringResource(R.string.profile_excluded_regions), palette, { picker = null }) {
            LazyColumn(Modifier.heightIn(max = 350.dp)) {
                items(ServerRegion.entries, key = { it.id }) { region ->
                    val excluded = region in rules.excludedRegions
                    ProfileToggle(region.label(), excluded, palette) { value ->
                        val regions = if (value) rules.excludedRegions + region else rules.excludedRegions - region
                        draft = draft.edit(editing, rules.copy(excludedRegions = regions))
                    }
                }
            }
            TextButton(onClick = { picker = null }) { Text(stringResource(R.string.browser_done)) }
        }
        "countries" -> ExcludedCountriesDialog(rules.excludedCountries, palette, { picker = null }) { code ->
            val updated = if (code in rules.excludedCountries) rules.excludedCountries - code else rules.excludedCountries + code
            draft = draft.edit(editing, rules.copy(excludedCountries = updated))
        }
    }
}

@Composable
private fun ProfileToggle(title: Int, checked: Boolean, palette: GlassPalette, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), Modifier.weight(1f), color = palette.foreground)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ProfileServerPicker(
    servers: List<ProfileServer>,
    palette: GlassPalette,
    onClose: () -> Unit,
    onSelect: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(servers, query) { servers.filter { it.title.contains(query, ignoreCase = true) } }
    ProfileDialog(stringResource(R.string.profile_choose_server), palette, onClose) {
        OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.menu_item_search)) },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.heightIn(max = 335.dp)) {
            items(shown, key = ProfileServer::guid) { server ->
                TextButton(onClick = { onSelect(server.guid) }, modifier = Modifier.fillMaxWidth()) {
                    val flag = server.country?.let(::serverCountryFlag).orEmpty()
                    Text("$flag ${server.title}", maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ExcludedCountriesDialog(
    excluded: Set<String>,
    palette: GlassPalette,
    onClose: () -> Unit,
    onToggle: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val countries by produceState(emptyList<Pair<String, String>>(), locale) {
        value = withContext(Dispatchers.Default) {
            serverCountryCodes.map { code -> code to java.util.Locale.Builder().setRegion(code).build().getDisplayCountry(locale) }
                .sortedBy { it.second }
        }
    }
    val shown = remember(query, countries) {
        countries.filter { (code, name) -> code.equals(query, true) || name.contains(query, true) }
    }
    ProfileDialog(stringResource(R.string.profile_excluded_countries), palette, onClose) {
        OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.menu_item_search)) },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.heightIn(max = 345.dp)) {
            items(shown, key = { it.first }) { (country, name) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${serverCountryFlag(country)} $name", Modifier.weight(1f), color = palette.foreground)
                    Switch(country in excluded, onCheckedChange = { onToggle(country) })
                }
            }
        }
        TextButton(onClick = onClose) { Text(stringResource(R.string.browser_done)) }
    }
}

@Composable
private fun ProfileDialog(title: String, palette: GlassPalette, onClose: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = palette.foreground, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun SmartSetting(label: String, palette: GlassPalette, previous: Int?, next: Int?, onSet: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = palette.foreground)
        TextButton(enabled = previous != null, onClick = { previous?.let(onSet) }) { Text("−") }
        TextButton(enabled = next != null, onClick = { next?.let(onSet) }) { Text("+") }
    }
}
