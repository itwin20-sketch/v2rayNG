package com.v2ray.ang.ui.mobile.main.component

import java.time.format.FormatStyle
import java.time.format.DateTimeFormatter
import java.time.ZoneOffset
import java.time.ZoneId
import java.time.LocalDate
import java.time.Instant
import java.io.File
import com.v2ray.ang.vm.selectJournalPeriod
import com.v2ray.ang.vm.localDate
import com.v2ray.ang.vm.journalText
import com.v2ray.ang.vm.JournalPeriod
import com.v2ray.ang.vm.JournalFilter
import com.v2ray.ang.BuildConfig
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePicker
import androidx.compose.foundation.layout.Box
import android.os.Build
import android.content.res.Resources
import android.content.IntentFilter
import android.content.Intent
import android.content.Context
import android.content.ClipData
import android.content.BroadcastReceiver
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.RelayAccent
import com.v2ray.ang.ui.mobile.compose.reorderableDragHandle
import com.v2ray.ang.ui.mobile.main.CatalogNetwork
import com.v2ray.ang.ui.mobile.main.TrustedWifiAction
import com.v2ray.ang.ui.mobile.main.SmartProbe
import com.v2ray.ang.vm.SmartConnectStatus
import com.v2ray.ang.vm.SmartJournal
import com.v2ray.ang.vm.SmartJournalEntry
import com.v2ray.ang.vm.checkStatusLabel
import com.v2ray.ang.vm.label
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.text.DateFormat
import java.util.Date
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
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.GlassPreferenceGroup
import com.v2ray.ang.ui.mobile.compose.SettingsMenuItem
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.main.ConnectionProfiles
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.profileMeasurementNetwork
import com.v2ray.ang.ui.mobile.main.SmartPhase
import com.v2ray.ang.ui.mobile.main.SmartEvent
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
    inlineEditor: Boolean = false,
    onClose: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }
    val settings = state.settings
    if (inlineEditor) {
        LaunchedEffect(viewModel) { viewModel.refreshServers() }
        var showJournal by rememberSaveable { mutableStateOf(false) }
        SettingsMenuItem(title = stringResource(R.string.relay_switch_journal), onClick = { showJournal = true })
        if (showJournal) SwitchJournalDialog(palette) { showJournal = false }
        if (settings != null) {
            ProfileEditor(settings, state, palette, viewModel, onAndroidSettings, onRequestWifiPermission,
                inlineEditor = true, onClose = onClose)
        }
        return
    }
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
    inlineEditor: Boolean = false,
    onClose: () -> Unit,
) {
    var draft by rememberSaveable(stateSaver = profilesSaver) { mutableStateOf(initial) }
    var protectionChoice by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var modeChoice by rememberSaveable { mutableStateOf<ProfileMode?>(null) }
    val requireLockdown = protectionChoice ?: state.settings?.requireLockdown ?: initial.requireLockdown
    var editing by rememberSaveable { mutableStateOf(ProfileMode.Wifi) }
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    var trustedInput by rememberSaveable { mutableStateOf("") }
    var renamingWifi by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val serverNames = remember(state.servers) { state.servers.associateBy(ProfileServer::guid) }
    val rules = draft.rules(editing)
    val dark = LocalDarkTheme.current
    val profileAccent = if (editing == ProfileMode.Wifi) RelayAccent.Blue else RelayAccent.Amber
    val profilePalette = palette.copy(surfaceTop = lerp(palette.surfaceTop, profileAccent.color(dark), 0.18f))
    val measurementNetwork = requireNotNull(profileMeasurementNetwork(editing))
    val canPing = state.link.network == measurementNetwork && state.pingProgress == null
    val assignedServers = (listOfNotNull(rules.primary) + rules.reserves).filter(serverNames::containsKey)
    val now = System.currentTimeMillis()
    val content: @Composable ColumnScope.() -> Unit = {
        var advanced by rememberSaveable { mutableStateOf(false) }
        LazyColumn(
            Modifier.fillMaxWidth().then(if (inlineEditor) Modifier.weight(1f) else Modifier.heightIn(max = 410.dp)),
            contentPadding = PaddingValues(bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (inlineEditor) item {
                SmartProfileOverview(state, palette, serverNames, onAndroidSettings)
                GlassPreferenceGroup(stringResource(R.string.relay_sc_safety)) {
                    Column(Modifier.selectableGroup()) {
                        for (protected in listOf(false, true)) {
                            val selected = requireLockdown == protected
                            Row(Modifier.fillMaxWidth().selectable(selected, enabled = !saving, role = Role.RadioButton,
                                onClick = { protectionChoice = protected }).padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                RadioButton(selected = selected, onClick = null, enabled = !saving)
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(if (protected) R.string.relay_sc_protected_choice else R.string.relay_sc_normal_choice),
                                        color = palette.foreground, style = MaterialTheme.typography.bodyMedium)
                                    Text(stringResource(if (protected) R.string.relay_sc_protected_description else R.string.relay_sc_normal_description),
                                        color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    if (requireLockdown && state.lockdown == false) {
                        Text(stringResource(R.string.relay_sc_lockdown_missing),
                            Modifier.padding(horizontal = 12.dp), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                        TextButton(enabled = !saving, onClick = { protectionChoice = false }) {
                            Text(stringResource(R.string.relay_sc_choose_normal))
                        }
                    } else if (!requireLockdown) {
                        Text(stringResource(R.string.relay_sc_normal_warning),
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (option in listOf(ProfileMode.Wifi, ProfileMode.Mobile)) {
                        val selectedProfile = editing == option
                        val tabPalette = if (selectedProfile) {
                            val accent = if (option == ProfileMode.Wifi) RelayAccent.Blue else RelayAccent.Amber
                            palette.copy(surfaceTop = lerp(palette.surfaceTop, accent.color(dark), 0.24f))
                        } else palette
                        TextButton(
                            onClick = { editing = option }, enabled = !saving,
                            modifier = Modifier.weight(1f).glassSurface(tabPalette, GlassCardShape)
                                .semantics { selected = selectedProfile },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = if (selectedProfile) palette.foreground else palette.secondary,
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(stringResource(option.title()), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            item {
                GlassPreferenceGroup(stringResource(R.string.profile_setup), profilePalette) {
                    SettingsSwitchItem(title = stringResource(R.string.profile_autoconnect), checked = rules.autoConnect,
                        onCheckedChange = { draft = draft.edit(editing, rules.copy(autoConnect = it)) })
                    SettingsSwitchItem(title = stringResource(R.string.relay_sc_auto_select), checked = rules.autoSelect,
                        onCheckedChange = { draft = draft.edit(editing, rules.copy(autoSelect = it)) })
                    SettingsSwitchItem(title = stringResource(R.string.profile_keep_country), checked = rules.keepCountry,
                        onCheckedChange = { draft = draft.edit(editing, rules.copy(keepCountry = it)) })
                    if (rules.lastCountry != null) SettingsMenuItem(
                        title = stringResource(R.string.profile_forget_country, rules.lastCountry),
                        onClick = { draft = draft.edit(editing, rules.copy(lastCountry = null)) },
                    )
                }
            }
            item {
                val smart = rules.smart
                fun updateSmart(next: SmartOptions) {
                    draft = draft.edit(editing, rules.copy(smart = next))
                }
                GlassPreferenceGroup(stringResource(R.string.relay_sc_recovery), profilePalette) {
                    SettingsSwitchItem(title = stringResource(R.string.relay_sc_recovery), checked = smart.enabled,
                        onCheckedChange = { updateSmart(smart.copy(enabled = it)) })
                    val intervals = listOf(15, 30, 45, 60, 90, 120, 180, 240, 300)
                    SmartSetting(
                        stringResource(R.string.smart_interval, smart.intervalSeconds), palette,
                        intervals.lastOrNull { it < smart.intervalSeconds },
                        intervals.firstOrNull { it > smart.intervalSeconds },
                    ) { updateSmart(smart.copy(intervalSeconds = it)) }
                    SmartSetting(
                        stringResource(R.string.smart_attempts, smart.maxAttempts), palette,
                        (smart.maxAttempts - 1).takeIf { it >= 1 }, (smart.maxAttempts + 1).takeIf { it <= com.v2ray.ang.ui.mobile.main.MAX_SMART_ATTEMPTS },
                    ) { updateSmart(smart.copy(maxAttempts = it)) }
                }
            }
            if (assignedServers.isNotEmpty() || state.pingProgress != null) item {
                Row(Modifier.fillMaxWidth().glassSurface(profilePalette, GlassCardShape),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(if (state.link.network != measurementNetwork) R.string.relay_sc_ping_network
                        else R.string.relay_sc_ping_profile, stringResource(measurementNetwork.title())),
                        Modifier.weight(1f).padding(start = 8.dp), color = palette.secondary,
                        style = MaterialTheme.typography.labelMedium)
                    TextButton(enabled = canPing && assignedServers.isNotEmpty(),
                        onClick = { viewModel.testProfileServers(editing, assignedServers) }) {
                        Text(state.pingProgress ?: stringResource(R.string.relay_sc_ping_action))
                    }
                }
            }
            item {
                GlassPreferenceGroup(stringResource(R.string.profile_primary), profilePalette) {
                    val primary = rules.primary
                    if (primary == null) {
                        SettingsMenuItem(title = stringResource(R.string.profile_choose_server), onClick = { picker = "primary" })
                    } else {
                        AssignedProfileServer(serverNames[primary], measurementNetwork, now, profilePalette,
                            canPing = canPing,
                            onPing = { viewModel.testProfileServers(editing, listOf(primary)) },
                            onSelect = { picker = "primary" },
                            onRemove = { draft = draft.edit(editing, rules.copy(primary = null)) })
                    }
                }
            }
            item {
                GlassPreferenceGroup(stringResource(R.string.profile_reserve), profilePalette) {
                    rules.reserves.forEach { guid ->
                        AssignedProfileServer(serverNames[guid], measurementNetwork, now, profilePalette,
                            canPing = canPing,
                            onPing = { viewModel.testProfileServers(editing, listOf(guid)) },
                            onRemove = { draft = draft.edit(editing, rules.copy(reserves = rules.reserves - guid)) })
                    }
                    SettingsMenuItem(title = stringResource(if (rules.reserves.isEmpty())
                        R.string.profile_add_server else R.string.profile_choose_server),
                        onClick = { picker = "reserve" })
                }
            }
            if (editing == ProfileMode.Wifi) {
                item {
                    GlassPreferenceGroup(stringResource(R.string.profile_wifi), profilePalette) {
                        SettingsSwitchItem(title = stringResource(R.string.profile_trusted), checked = draft.trustedEnabled,
                            onCheckedChange = { draft = draft.copy(trustedEnabled = it) })
                        Text(stringResource(R.string.profile_trusted_hint), color = palette.secondary,
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp))
                        if (draft.trustedEnabled) {
                            OutlinedTextField(
                                trustedInput, { trustedInput = it.take(32) }, label = { Text(stringResource(R.string.profile_ssid)) },
                                singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                            val entered = ConnectionProfilesStorage.normalizedSsid(trustedInput)
                            val current = state.link.ssid
                            val room = draft.trustedWifi.size < ConnectionProfilesStorage.MAX_TRUSTED
                            val oldName = renamingWifi
                            val validName = entered != null && entered !in draft.trustedWifi && (oldName != null || room)
                            TextButton(enabled = validName, onClick = {
                                if (entered != null) {
                                    draft = if (oldName == null) draft.copy(trustedWifi = draft.trustedWifi + entered)
                                        else draft.renameTrustedWifi(oldName, entered)
                                    renamingWifi = null
                                    trustedInput = ""
                                }
                            }) { Text(stringResource(if (oldName == null) R.string.svc_add_action else R.string.glass_home_save)) }
                            if (oldName != null) TextButton(onClick = {
                                renamingWifi = null
                                trustedInput = ""
                            }) { Text(stringResource(android.R.string.cancel)) }
                            if (current != null) {
                                TextButton(enabled = room, onClick = { draft = draft.copy(trustedWifi = draft.trustedWifi + current) }) {
                                    Text(stringResource(R.string.profile_use_wifi, current))
                                }
                            } else if (state.link.network == ProfileNetwork.Wifi) {
                                Text(stringResource(R.string.relay_sc_ssid_unavailable),
                                    Modifier.padding(horizontal = 12.dp), color = palette.secondary,
                                    style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = onWifiPermission) { Text(stringResource(R.string.profile_wifi_permission)) }
                            }
                        }
                    }
                }
                if (draft.trustedEnabled) items(draft.trustedWifi.sorted(), key = { "wifi-$it" }) { name ->
                    Row(Modifier.fillMaxWidth().glassSurface(profilePalette, GlassCardShape).padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(name, color = palette.foreground, style = MaterialTheme.typography.bodyMedium)
                            var actions by remember { mutableStateOf(false) }
                            val action = draft.trustedActions[name] ?: TrustedWifiAction.NoAutoConnect
                            TextButton(onClick = { actions = true }) { Text(stringResource(action.label())) }
                            DropdownMenu(actions, { actions = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.action_edit)) }, onClick = {
                                    renamingWifi = name
                                    trustedInput = name
                                    actions = false
                                })
                                TrustedWifiAction.entries.forEach { next ->
                                    DropdownMenuItem(text = { Text(stringResource(next.label())) }, onClick = {
                                        draft = draft.copy(trustedActions = draft.trustedActions + (name to next))
                                        actions = false
                                    })
                                }
                            }
                        }
                        TextButton(onClick = {
                            draft = draft.copy(trustedWifi = draft.trustedWifi - name, trustedActions = draft.trustedActions - name)
                            if (renamingWifi == name) {
                                renamingWifi = null
                                trustedInput = ""
                            }
                        }) {
                            Text(stringResource(R.string.acc_delete))
                        }
                    }
                }
            }
            item {
                GlassPreferenceGroup(stringResource(R.string.title_advanced), profilePalette) {
                    SettingsMenuItem(title = stringResource(R.string.profile_excluded_regions),
                        subtitle = rules.excludedRegions.takeIf { it.isNotEmpty() }
                            ?.map { stringResource(it.label()) }?.joinToString(" · "),
                        onClick = { picker = "regions" })
                    SettingsMenuItem(title = stringResource(R.string.title_advanced), onClick = { advanced = !advanced })
                    if (advanced) {
                        if (inlineEditor) ProfileModes(modeChoice ?: state.settings?.mode ?: initial.mode, palette) { mode ->
                            modeChoice = mode
                        }
                        SettingsMenuItem(title = stringResource(R.string.profile_excluded_countries),
                            subtitle = rules.excludedCountries.takeIf { it.isNotEmpty() }
                                ?.sorted()?.joinToString(" · ") { serverCountryFlag(it) + " " + it },
                            onClick = { picker = "countries" })
                        SettingsSwitchItem(title = stringResource(R.string.smart_battery), checked = rules.smart.saveBattery,
                            onCheckedChange = { draft = draft.edit(editing, rules.copy(smart = rules.smart.copy(saveBattery = it))) })
                    }
                    SettingsMenuItem(title = stringResource(R.string.title_system_vpn_settings),
                        subtitle = stringResource(if (state.lockdown == true) R.string.profile_protected else R.string.profile_protection_hint),
                        onClick = onAndroidSettings)
                }
            }
        }
        Row(Modifier.fillMaxWidth().then(if (inlineEditor) Modifier.navigationBarsPadding() else Modifier),
            horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onClose, enabled = !saving) { Text(stringResource(android.R.string.cancel)) }
            TextButton(onClick = {
                saving = true
                scope.launch {
                    try {
                        if (viewModel.save { current ->
                            draft.applyEditor(initial, current, protectionChoice, modeChoice)
                        }) onClose()
                    } finally { saving = false }
                }
            }, enabled = !saving) { Text(stringResource(R.string.glass_home_save)) }
        }
    }
    if (inlineEditor) {
        Column(Modifier.fillMaxHeight().fillMaxWidth().imePadding(), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    } else {
        ProfileDialog(stringResource(R.string.profile_setup), palette, { if (!saving) onClose() }, content)
    }
    when (picker) {
        "primary", "reserve" -> ProfileServerPicker(
            state.servers.filter { picker != "reserve" || it.guid != rules.primary },
            measurementNetwork,
            rules.reserves.takeIf { picker == "reserve" },
            palette, { picker = null },
        ) { selection ->
            val updated = if (picker == "primary") {
                val guid = selection.single()
                rules.copy(primary = guid, reserves = rules.reserves - guid)
            } else rules.copy(reserves = selection)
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
private fun AssignedProfileServer(
    server: ProfileServer?,
    network: ProfileNetwork,
    now: Long,
    palette: GlassPalette,
    onRemove: () -> Unit,
    canPing: Boolean,
    onPing: () -> Unit,
    onSelect: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp)
            .glassSurface(palette, GlassCardShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f).then(if (onSelect != null) Modifier.clickable(onClick = onSelect) else Modifier)
                .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            if (server == null) {
                Text(stringResource(R.string.profile_missing_server), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            } else {
                ProfileServerDetails(server, network, now, palette)
            }
        }
        if (server != null) IconButton(onClick = onPing, enabled = canPing) {
            Icon(painterResource(R.drawable.ic_relay_ping), stringResource(R.string.browser_ping_one), Modifier.size(18.dp),
                tint = if (canPing) palette.accent else palette.secondary)
        }
        IconButton(onClick = onRemove) {
            Icon(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.acc_delete),
                Modifier.size(18.dp), tint = palette.secondary)
        }
    }
}

@Composable
private fun ProfileServerDetails(server: ProfileServer, network: ProfileNetwork, now: Long, palette: GlassPalette) {
    val sample = server.measurement(network)
    val delay = sample?.lastValidDelay ?: sample?.delayMillis ?: 0L
    val stale = sample?.isStale(now) == true
    val flag = server.country?.let(::serverCountryFlag).orEmpty()
    val labelFlag = com.v2ray.ang.ui.mobile.main.countryFromProfileFlag(server.title)?.let(::serverCountryFlag).orEmpty()
    val title = server.title.trimStart().removePrefix(labelFlag).trimStart()
    Text(listOf(flag.ifBlank { labelFlag }, title).filter(String::isNotBlank).joinToString(" "),
        color = palette.foreground, style = MaterialTheme.typography.bodyMedium)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(server.subscriptionName ?: stringResource(R.string.relay_sc_ungrouped),
            Modifier.weight(1f), color = palette.secondary, style = MaterialTheme.typography.labelSmall)
        if (stale && delay > 0) Icon(painterResource(R.drawable.ic_relay_clock),
            stringResource(R.string.relay_ping_stale), Modifier.size(12.dp), tint = palette.secondary)
        Text(when {
            delay > 0 -> stringResource(R.string.server_test_delay_value, delay)
            delay < 0 -> stringResource(R.string.browser_unavailable)
            else -> "—"
        }, color = palette.secondary, style = MaterialTheme.typography.labelSmall)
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
    measurementNetwork: ProfileNetwork,
    reserves: List<String>?,
    palette: GlassPalette,
    onClose: () -> Unit,
    onSelect: (List<String>) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf(reserves.orEmpty()) }
    var subscription by rememberSaveable { mutableStateOf<String?>(null) }
    var network by rememberSaveable { mutableStateOf<CatalogNetwork?>(null) }
    var region by rememberSaveable { mutableStateOf<ServerRegion?>(null) }
    var favorites by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(false) }
    var groupMenu by remember { mutableStateOf(false) }
    var regionMenu by remember { mutableStateOf(false) }
    val names = remember(servers) { servers.associateBy(ProfileServer::guid) }
    val now = remember { System.currentTimeMillis() }
    val shown = remember(servers, query, subscription, network, region, favorites, sort) {
        servers.filter {
            (subscription == null || it.subscriptionId == subscription) &&
                (network == null || it.category == network || it.category == CatalogNetwork.Both) &&
                (region == null || it.country?.let(ServerRegion::forCountry) == region) &&
                (!favorites || it.favorite) &&
                (it.title.contains(query, true) || it.country?.contains(query, true) == true)
        }.let { rows ->
            if (sort) rows.sortedBy { it.freshDelay(measurementNetwork, now)?.takeIf { delay -> delay > 0 } ?: Long.MAX_VALUE }
            else rows
        }
    }
    val listState = rememberLazyListState()
    val drag = rememberReorderableLazyListState(listState) { from, to ->
        val a = selected.indexOf(from.key as? String)
        val b = selected.indexOf(to.key as? String)
        if (a >= 0 && b >= 0 && a != b) selected = selected.toMutableList().apply { add(b, removeAt(a)) }
    }
    ProfileDialog(stringResource(R.string.profile_choose_server), palette, onClose) {
        OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.menu_item_search)) },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { groupMenu = true }) {
                Text(servers.firstOrNull { it.subscriptionId == subscription }?.subscriptionName
                    ?: stringResource(R.string.relay_sc_subscriptions), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DropdownMenu(groupMenu, { groupMenu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.relay_sc_subscriptions)) }, onClick = {
                    subscription = null; groupMenu = false
                })
                servers.distinctBy(ProfileServer::subscriptionId).forEach { server ->
                    DropdownMenuItem(text = { Text(server.subscriptionName ?: stringResource(R.string.relay_sc_ungrouped)) },
                        onClick = { subscription = server.subscriptionId; groupMenu = false })
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            FilterChip(favorites, { favorites = !favorites }, { Text(stringResource(R.string.browser_favorites)) })
            FilterChip(network == CatalogNetwork.Wifi, { network = CatalogNetwork.Wifi.takeUnless { network == it } },
                { Text(stringResource(R.string.profile_wifi)) })
            FilterChip(network == CatalogNetwork.Mobile, { network = CatalogNetwork.Mobile.takeUnless { network == it } },
                { Text(stringResource(R.string.soft_lte)) })
            FilterChip(region != null, { regionMenu = true }, { Text(region?.let { stringResource(it.label()) }
                ?: stringResource(R.string.glass_home_regions)) })
            DropdownMenu(regionMenu, { regionMenu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.relay_sc_all_regions)) }, onClick = {
                    region = null; regionMenu = false
                })
                ServerRegion.entries.forEach { item ->
                    DropdownMenuItem(text = { Text(stringResource(item.label())) }, onClick = { region = item; regionMenu = false })
                }
            }
            FilterChip(sort, { sort = !sort }, { Text(stringResource(R.string.relay_sc_sort)) })
        }
        LazyColumn(Modifier.heightIn(max = 320.dp), state = listState) {
            if (reserves != null) {
                items(selected, key = { it }) { guid ->
                    ReorderableItem(drag, key = guid) { dragging ->
                        Row(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ic_menu_24dp), stringResource(R.string.browser_reorder),
                                reorderableDragHandle().padding(8.dp), tint = if (dragging) palette.accent else palette.secondary)
                            Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
                                val server = names[guid]
                                if (server != null) ProfileServerDetails(server, measurementNetwork, now, palette)
                                else Text(stringResource(R.string.profile_missing_server),
                                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                            Checkbox(true, onCheckedChange = { selected = selected - guid })
                        }
                    }
                }
            }
            items(shown.filter { reserves == null || it.guid !in selected }, key = { "candidate-${it.guid}" }) { server ->
                TextButton(onClick = {
                    if (reserves == null) onSelect(listOf(server.guid))
                    else if (selected.size < ConnectionProfilesStorage.MAX_RESERVES) selected = selected + server.guid
                }, enabled = reserves == null || selected.size < ConnectionProfilesStorage.MAX_RESERVES,
                    modifier = Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)) {
                    Column(Modifier.fillMaxWidth()) {
                        ProfileServerDetails(server, measurementNetwork, now, palette)
                    }
                }
            }
        }
        if (reserves != null) TextButton(onClick = { onSelect(selected) }) {
            Text(stringResource(R.string.relay_sc_confirm, selected.size))
        }
    }
}

@Composable
private fun SmartProfileOverview(
    state: ConnectionProfilesState, palette: GlassPalette, names: Map<String, ProfileServer>,
    onAndroidSettings: () -> Unit,
) {
    val phase by SmartConnectStatus.phase.collectAsStateWithLifecycle()
    val revision by SmartJournal.revision.collectAsStateWithLifecycle()
    val last by produceState<SmartJournalEntry?>(null, revision) {
        value = SmartJournal.read(limit = 1).firstOrNull()
    }
    Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape).padding(horizontal = 10.dp, vertical = 6.dp)) {
        Text(stringResource(R.string.profile_current_network, stringResource(state.link.network.title())),
            color = palette.foreground, style = MaterialTheme.typography.labelLarge)
        Text(stringResource(R.string.profile_active, state.applied?.let { stringResource(it.title()) }
            ?: stringResource(R.string.profile_no_active)), color = palette.secondary, style = MaterialTheme.typography.labelSmall)
        state.settings?.let { settings ->
            Text(stringResource(R.string.relay_sc_mode_status, stringResource(settings.mode.title())),
                color = palette.secondary, style = MaterialTheme.typography.labelSmall)
        }
        val rules = state.settings?.let { profiles ->
            profiles.effectiveProfile(state.link.network, state.link.ssid)?.let(profiles::rules)
        }
        val configured = state.settings?.let { settings ->
            listOf(settings.wifi, settings.mobile).any { it.configured || it.smart.enabled }
        } == true
        val status = when {
            state.paused || state.automationHeld -> R.string.relay_sc_paused
            !configured || (rules != null && !rules.configured && !rules.smart.enabled) -> R.string.relay_sc_off
            phase == SmartPhase.ProtectionRequired -> R.string.profile_protection_required
            phase == SmartPhase.Error -> R.string.profile_no_server
            phase == SmartPhase.CheckingPrimary -> R.string.relay_sc_check_primary
            phase == SmartPhase.Reserve -> R.string.smart_reserve
            phase == SmartPhase.Recovering -> when (last?.takeIf { it.event == SmartEvent.Attempt && it.reason == null }?.profile) {
                ProfileMode.Wifi -> R.string.relay_sc_switch_wifi
                ProfileMode.Mobile -> R.string.relay_sc_switch_mobile
                else -> R.string.smart_recovering
            }
            phase == SmartPhase.Unstable -> R.string.smart_unstable
            state.link.network == ProfileNetwork.Offline || phase == SmartPhase.NoInternet || (!state.link.validated && state.applied == null && rules?.hasAssignedServers != true) -> R.string.relay_sc_wait_network
            rules?.hasAssignedServers == true && rules.candidates(names).isEmpty() && names.isNotEmpty() ->
                R.string.profile_no_server
            state.running -> R.string.relay_vpn_tunnel_running
            else -> R.string.relay_sc_waiting
        }
        Text(stringResource(status), color = palette.secondary, style = MaterialTheme.typography.labelSmall)
        if (phase == SmartPhase.ProtectionRequired && !state.paused && !state.automationHeld) {
            Text(stringResource(R.string.profile_protection_hint), color = palette.secondary,
                style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onAndroidSettings) { Text(stringResource(R.string.title_system_vpn_settings)) }
        }
        last?.let { entry ->
            val reason = entry.networkChoice?.label() ?: when (entry.reason) {
                SmartProbe.Dns -> R.string.relay_sc_dns
                SmartProbe.Server -> R.string.relay_sc_server
                SmartProbe.Request -> R.string.relay_sc_request
                else -> entry.event.label()
            }
            Text(stringResource(entry.event.label()) + " · " + DateFormat.getDateTimeInstance().format(Date(entry.time)),
                color = palette.secondary, style = MaterialTheme.typography.labelSmall)
            entry.checkStatusLabel()?.let {
                Text(stringResource(it), color = palette.secondary, style = MaterialTheme.typography.labelSmall)
            }
            val route = listOfNotNull(
                entry.network?.let { stringResource(it.title()) },
                entry.profile?.let { stringResource(it.title()) },
            ).joinToString(" · ")
            if (route.isNotEmpty()) Text(route, color = palette.secondary, style = MaterialTheme.typography.labelSmall)
            if (entry.from != null || entry.to != null) {
                val previous = entry.from?.let(names::get)?.title ?: stringResource(R.string.profile_missing_server)
                val next = entry.to?.let(names::get)?.title ?: stringResource(R.string.profile_missing_server)
                Text(stringResource(reason) + " · $previous → $next", color = palette.secondary, style = MaterialTheme.typography.labelSmall, maxLines = 2)
            }
        }
    }
}

private fun TrustedWifiAction.label() = when (this) {
    TrustedWifiAction.Keep -> R.string.relay_sc_wifi_keep
    TrustedWifiAction.WifiProfile -> R.string.relay_sc_wifi_profile
    TrustedWifiAction.NoAutoConnect -> R.string.relay_sc_wifi_no_auto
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

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SwitchJournalDialog(palette: GlassPalette, onClose: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val revision by SmartJournal.revision.collectAsStateWithLifecycle()
    val entries by produceState(emptyList<SmartJournalEntry>(), revision) { value = SmartJournal.read() }
    var period by rememberSaveable { mutableStateOf(JournalPeriod.Today) }
    var filter by rememberSaveable { mutableStateOf(JournalFilter.All) }
    var selectedDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var chooseDate by rememberSaveable { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var calendar by remember { mutableStateOf(journalCalendar()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { calendar = journalCalendar() }
        }
        val events = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, events, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    val (zone, today) = calendar
    val date = selectedDay?.let(LocalDate::ofEpochDay)
    val periodEntries = remember(entries, period, date, calendar) {
        selectJournalPeriod(entries, period, today, date, zone)
    }
    val grouped = remember(periodEntries, filter, zone) {
        periodEntries.filter(filter::accepts).groupBy { it.localDate(zone) }
    }
    val aliases = remember(periodEntries) { journalAliases(periodEntries) }
    val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(resources.configuration.locales[0])
    val formatter = DateFormat.getDateTimeInstance()
    fun export(share: Boolean) {
        exporting = true
        scope.launch {
            try {
                val text = withContext(Dispatchers.Default) {
                    val header = resources.getString(R.string.relay_journal_export_header,
                        BuildConfig.VERSION_NAME, Build.MODEL.cleanJournalMetadata(), Build.VERSION.RELEASE.cleanJournalMetadata())
                    val exportFormatter = DateFormat.getDateTimeInstance()
                    journalText(header, periodEntries, zone, dateFormat::format) {
                        formatJournalEntry(resources, exportFormatter, aliases, it)
                    }
                }
                if (share) shareJournalFile(context, text)
                else com.v2ray.ang.util.Utils.setClipboard(context, text)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                android.widget.Toast.makeText(context, R.string.toast_failure, android.widget.Toast.LENGTH_SHORT).show()
            } finally {
                exporting = false
            }
        }
    }
    ProfileDialog(stringResource(R.string.relay_switch_journal), palette, onClose) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            JournalMenu(
                if (period == JournalPeriod.Date && date != null) dateFormat.format(date) else stringResource(period.label()),
                JournalPeriod.entries, { stringResource(it.label()) }, Modifier.weight(1f),
            ) {
                if (it == JournalPeriod.Date) chooseDate = true else period = it
            }
            JournalMenu(stringResource(filter.label()), JournalFilter.entries, { stringResource(it.label()) },
                Modifier.weight(1f)) { filter = it }
        }
        if (grouped.isEmpty()) {
            Text(stringResource(R.string.smart_history_empty), color = palette.foreground, style = MaterialTheme.typography.bodySmall)
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                grouped.forEach { (day, rows) ->
                    item { Text(dateFormat.format(day), color = palette.accent, style = MaterialTheme.typography.titleSmall) }
                    items(rows) { entry ->
                        Text(formatJournalEntry(resources, formatter, aliases, entry), color = palette.foreground,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        val canExport = periodEntries.isNotEmpty() && !exporting
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(enabled = canExport, onClick = { export(false) }, modifier = Modifier.weight(1f)) {
                Text(stringResource(android.R.string.copy))
            }
            TextButton(enabled = canExport, onClick = { export(true) }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.relay_journal_share))
            }
            TextButton(enabled = entries.isNotEmpty(), onClick = { confirmClear = true }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.action_clear))
            }
        }
    }
    if (chooseDate) {
        val picker = rememberDatePickerState(initialSelectedDateMillis =
            (date ?: today).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { chooseDate = false },
            confirmButton = {
                TextButton(enabled = picker.selectedDateMillis != null, onClick = {
                    selectedDay = picker.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() }
                    period = JournalPeriod.Date
                    chooseDate = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { chooseDate = false }) { Text(stringResource(android.R.string.cancel)) } },
        ) { DatePicker(picker) }
    }
    if (confirmClear) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.relay_journal_clear)) },
        confirmButton = { TextButton(onClick = { confirmClear = false; scope.launch { SmartJournal.clear() } }) {
            Text(stringResource(R.string.action_clear))
        } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) {
            Text(stringResource(android.R.string.cancel))
        } },
    )
}

@Composable
private fun <T> JournalMenu(
    title: String, options: List<T>, label: @Composable (T) -> String, modifier: Modifier, onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(onClick = { expanded = true }) { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(label(option)) }, onClick = { expanded = false; onSelect(option) })
            }
        }
    }
}

private fun JournalPeriod.label() = when (this) {
    JournalPeriod.Today -> R.string.relay_journal_today
    JournalPeriod.Yesterday -> R.string.relay_journal_yesterday
    JournalPeriod.Date -> R.string.relay_journal_date
    JournalPeriod.Week -> R.string.relay_journal_week
    JournalPeriod.All -> R.string.relay_journal_all_period
}

private fun JournalFilter.label() = when (this) {
    JournalFilter.All -> R.string.relay_journal_all_events
    JournalFilter.Networks -> R.string.relay_journal_filter_network
    JournalFilter.Reserves -> R.string.relay_journal_filter_reserve
    JournalFilter.Errors -> R.string.relay_journal_filter_error
    JournalFilter.Settings -> R.string.relay_journal_filter_settings
}

private fun journalCalendar(): Pair<ZoneId, LocalDate> =
    ZoneId.systemDefault().let { it to LocalDate.now(it) }

private fun String.cleanJournalMetadata(): String = filterNot(Char::isISOControl).take(100)

private fun journalAliases(entries: List<SmartJournalEntry>): Map<String, Int> = buildMap {
    entries.forEach { entry ->
        listOfNotNull(entry.from, entry.to, entry.actual).forEach { id ->
            if (id !in this) put(id, size + 1)
        }
    }
}

private suspend fun shareJournalFile(context: Context, text: String) {
    val uri = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "smart-journal").apply { mkdirs() }
        val file = File.createTempFile("RELAY-Smart-Journal-", ".txt", directory)
        try {
            file.writeText(text, Charsets.UTF_8)
            directory.listFiles()?.filter { it != file }?.sortedByDescending(File::lastModified)
                ?.drop(3)?.forEach { it.delete() }
            FileProvider.getUriForFile(context, "${context.packageName}.cache", file)
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }
    val title = context.getString(R.string.relay_journal_share)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newUri(context.contentResolver, title, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, title))
}

private fun formatJournalEntry(
    resources: Resources, formatter: DateFormat, aliases: Map<String, Int>, entry: SmartJournalEntry,
): String {
    fun server(id: String?) = id?.let(aliases::get)?.let { resources.getString(R.string.relay_journal_server, it) } ?: "—"
    val reason = entry.networkChoice?.label() ?: when (entry.reason) {
        SmartProbe.Dns -> R.string.relay_sc_dns
        SmartProbe.Server -> R.string.relay_sc_server
        SmartProbe.Request -> R.string.relay_sc_request
        else -> if (entry.to != null) R.string.relay_sc_handover else entry.event.label()
    }
    val refusal = when (entry.failure) {
        com.v2ray.ang.vm.SmartJournalFailure.ProbeListener -> R.string.relay_probe_probelistener
        com.v2ray.ang.vm.SmartJournalFailure.ProbeOutbound -> R.string.relay_probe_probeoutbound
        com.v2ray.ang.vm.SmartJournalFailure.ProbeRoute -> R.string.relay_probe_proberoute
        com.v2ray.ang.vm.SmartJournalFailure.ProbeInconclusive -> R.string.relay_probe_probeinconclusive
        com.v2ray.ang.vm.SmartJournalFailure.Protection -> R.string.profile_protection_required
        com.v2ray.ang.vm.SmartJournalFailure.Exhausted -> R.string.smart_event_exhausted
        com.v2ray.ang.vm.SmartJournalFailure.NoNetwork -> R.string.smart_no_internet
        com.v2ray.ang.vm.SmartJournalFailure.Launch -> R.string.relay_journal_launch_failure
        com.v2ray.ang.vm.SmartJournalFailure.Cancelled -> R.string.relay_journal_cancelled
        com.v2ray.ang.vm.SmartJournalFailure.Dns -> R.string.relay_sc_dns
        com.v2ray.ang.vm.SmartJournalFailure.Server -> R.string.relay_sc_server
        com.v2ray.ang.vm.SmartJournalFailure.Request -> R.string.relay_sc_request
        com.v2ray.ang.vm.SmartJournalFailure.Paused -> R.string.relay_journal_block_paused
        com.v2ray.ang.vm.SmartJournalFailure.ManualStop -> R.string.relay_journal_block_manual_stop
        com.v2ray.ang.vm.SmartJournalFailure.Superseded -> R.string.relay_journal_block_superseded
        com.v2ray.ang.vm.SmartJournalFailure.Stopping -> R.string.relay_journal_block_stopping
        com.v2ray.ang.vm.SmartJournalFailure.MissingTunnel -> R.string.relay_journal_block_missing_tunnel
        com.v2ray.ang.vm.SmartJournalFailure.ManualRestart -> R.string.relay_journal_block_manual_restart
        com.v2ray.ang.vm.SmartJournalFailure.NoEligibleServer -> R.string.relay_journal_block_no_eligible_server
        com.v2ray.ang.vm.SmartJournalFailure.TrustedWifi -> R.string.relay_journal_block_trusted_wifi
        com.v2ray.ang.vm.SmartJournalFailure.SettingsChanged -> R.string.relay_journal_block_settings_changed
        null -> null
    }
    val result = entry.checkStatusLabel() ?: entry.event.label()
    fun network(value: ProfileNetwork?) = value?.let { resources.getString(it.title()) } ?: "—"
    val validated = when (entry.validated) {
        true -> resources.getString(R.string.relay_journal_validated)
        false -> resources.getString(R.string.relay_journal_not_validated)
        null -> "—"
    }
    val audit = entry.audit?.let {
        fun status(value: Boolean?) = when (value) {
            true -> resources.getString(R.string.relay_journal_validated)
            false -> resources.getString(R.string.relay_journal_not_validated)
            null -> "—"
        }
        fun mode(value: Boolean?) = when (value) {
            true -> resources.getString(R.string.relay_journal_protected_mode)
            false -> resources.getString(R.string.relay_journal_normal_mode)
            null -> "—"
        }
        resources.getString(R.string.relay_journal_mode_sync, mode(it.savedProtectedMode), mode(it.protectedMode),
            status(it.alwaysOn), status(it.lockdown), status(it.allowed))
    }
    fun diagnostic(sample: com.v2ray.ang.vm.SmartProbeDiagnostic): String {
        val label = when (sample.stage) {
            com.v2ray.ang.vm.SmartProbeStage.Available -> R.string.relay_journal_verified
            com.v2ray.ang.vm.SmartProbeStage.RouteNotProven -> R.string.relay_probe_proberoute
            com.v2ray.ang.vm.SmartProbeStage.CoreNotReady -> R.string.relay_journal_block_missing_tunnel
            com.v2ray.ang.vm.SmartProbeStage.LocalProxy -> R.string.relay_journal_local_connect
            com.v2ray.ang.vm.SmartProbeStage.ProxyAuthentication -> R.string.relay_journal_proxy_auth
            com.v2ray.ang.vm.SmartProbeStage.ProxyRejected -> R.string.relay_journal_proxy_rejected
            com.v2ray.ang.vm.SmartProbeStage.Redirect -> R.string.relay_journal_https_redirect
            com.v2ray.ang.vm.SmartProbeStage.Dns -> R.string.relay_sc_dns
            com.v2ray.ang.vm.SmartProbeStage.Tcp -> R.string.doctor_cause_tcp
            com.v2ray.ang.vm.SmartProbeStage.Tls -> R.string.doctor_cause_tls
            com.v2ray.ang.vm.SmartProbeStage.Timeout -> R.string.relay_ping_failure_timeout
            com.v2ray.ang.vm.SmartProbeStage.Http -> R.string.relay_journal_http_status
            com.v2ray.ang.vm.SmartProbeStage.Transport -> R.string.relay_sc_request
        }
        val duration = sample.durationMs?.let { resources.getString(R.string.relay_journal_duration_ms, it) }
        return listOfNotNull(resources.getString(label), duration).joinToString(" · ")
    }
    val text = resources.getString(R.string.relay_journal_entry, formatter.format(Date(entry.time)),
        network(entry.previousNetwork), network(entry.network), network(entry.observedNetwork), validated,
        entry.mode?.let { resources.getString(it.title()) } ?: "—",
        server(entry.from), server(entry.to), server(entry.actual), resources.getString(reason),
        resources.getString(result), refusal?.let(resources::getString) ?: "—",
        entry.durationMs?.let { resources.getString(R.string.relay_journal_duration_ms, it) } ?: "—",
        entry.profile?.let { resources.getString(it.title()) } ?: "—")
    return listOfNotNull(
        text, audit,
        entry.previousMode?.let { resources.getString(R.string.relay_journal_previous_mode, resources.getString(it.title())) },
        entry.firstDiagnostic?.let { resources.getString(R.string.relay_journal_https_check, 1, diagnostic(it)) },
        entry.secondDiagnostic?.let { resources.getString(R.string.relay_journal_https_check, 2, diagnostic(it)) },
    ).joinToString("\n")
}

@Composable
private fun ProfileDialog(title: String, palette: GlassPalette, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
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
        Text(label, Modifier.weight(1f).padding(start = 12.dp), color = palette.foreground,
            style = MaterialTheme.typography.bodyMedium)
        TextButton(enabled = previous != null, onClick = { previous?.let(onSet) }) { Text("−") }
        TextButton(enabled = next != null, onClick = { next?.let(onSet) }) { Text("+") }
    }
}
