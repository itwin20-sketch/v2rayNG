package com.v2ray.ang.ui.mobile

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.SelectListDialog
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.rememberReducedGlassEffects
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.component.GlassConnectionProfiles
import com.v2ray.ang.ui.mobile.main.component.GlassServiceChecks
import com.v2ray.ang.ui.mobile.main.component.ImportMenuAction
import com.v2ray.ang.vm.ConnectionProfilesViewModel
import com.v2ray.ang.vm.ServiceChecksViewModel
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.AppConfig.VPN
import com.v2ray.ang.R
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.MmkvManager.rememberMmkvBool
import com.v2ray.ang.handler.MmkvManager.rememberMmkvString
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.root.RootManager
import com.v2ray.ang.ui.mobile.base.DockedSectionActivity
import com.v2ray.ang.ui.mobile.main.component.MainSection
import com.v2ray.ang.ui.mobile.compose.GlassPreferenceGroup
import com.v2ray.ang.ui.mobile.compose.GlassSectionControls
import com.v2ray.ang.ui.mobile.compose.GlassSectionHeader
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.SettingsEditItem
import com.v2ray.ang.ui.mobile.compose.SettingsListItem
import com.v2ray.ang.ui.mobile.compose.SettingsMenuItem
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.ThemeManager
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.ui.mobile.compose.relayHaptic
import com.v2ray.ang.handler.AppNotificationManager
import com.v2ray.ang.handler.AppNotificationType
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.SettingsViewModel
import kotlinx.coroutines.launch

internal enum class RelaySettingsCategory(
    val label: Int, val icon: Int, val lightTint: Long, val darkTint: Long,
    val browserUrl: String? = null,
) {
    Privacy(R.string.relay_lock_privacy, R.drawable.ic_privacy_24dp, 0xFF116B65, 0xFF82C9BD),
    ControlPanel(R.string.relay_control_panel, R.drawable.ic_outline_filter_alt_24, 0xFF2B5786, 0xFF9BBCE1),
    FontSize(R.string.relay_font_size, R.drawable.ic_settings_24dp, 0xFF2B5786, 0xFF9BBCE1),
    Density(R.string.relay_catalog_density, R.drawable.ic_nav_servers_24dp, 0xFF2B5786, 0xFF9BBCE1),
    Gestures(R.string.relay_appearance_gestures_widgets, R.drawable.ic_settings_24dp, 0xFF2B5786, 0xFF9BBCE1),
    Doctor(R.string.doctor_title, R.drawable.ic_stopwatch_24dp, 0xFF286378, 0xFF93C5D6),
    Interface(R.string.relay_appearance_theme_colors, R.drawable.ic_settings_24dp, 0xFF2B5786, 0xFF9BBCE1),
    Vpn(R.string.relay_vpn, R.drawable.ic_privacy_24dp, 0xFF116B65, 0xFF82C9BD),
    Routing(R.string.relay_routing, R.drawable.ic_routing_24dp, 0xFF5D4D8C, 0xFFBEB1E0),
    Apps(R.string.relay_apps, R.drawable.ic_per_apps_24dp, 0xFF356747, 0xFFA1C8AA),
    Ping(R.string.relay_ping_settings, R.drawable.ic_relay_ping, 0xFF286378, 0xFF93C5D6),
    Smart(R.string.relay_smart_connect, R.drawable.ic_catalog_auto, 0xFF885919, 0xFFD9B981),
    Core(R.string.relay_xray, R.drawable.ic_source_code_24dp, 0xFF3D5596, 0xFFA5B8E9),
    Advanced(R.string.title_advanced, R.drawable.ic_outline_filter_alt_24, 0xFF465F71, 0xFFA3BAC8),
    Backup(R.string.relay_backup, R.drawable.ic_backup_24dp, 0xFF825367, 0xFFD2A6BE),
    Update(R.string.relay_update, R.drawable.ic_check_update_24dp, 0xFF286378, 0xFF93C5D6),
    Battery(R.string.relay_battery, R.drawable.ic_relay_battery, 0xFF356747, 0xFFA1C8AA),
    About(R.string.title_about, R.drawable.ic_about_24dp, 0xFF626239, 0xFFC3C69A),
    Speedtest(R.string.relay_tool_speedtest, R.drawable.ic_relay_ping, 0xFF286378, 0xFF93C5D6, "https://www.speedtest.net/"),
    ConnectionCheck(R.string.relay_tool_connection, R.drawable.ic_relay_globe, 0xFF116B65, 0xFF82C9BD, "https://www.google.com/"),
    MyIp(R.string.relay_tool_my_ip, R.drawable.ic_privacy_24dp, 0xFF5D4D8C, 0xFFBEB1E0, "https://2ip.io/"),
    DnsCheck(R.string.relay_tool_dns, R.drawable.ic_source_code_24dp, 0xFF3D5596, 0xFFA5B8E9, "https://www.dnsleaktest.com/"),
}

class SettingsActivity : DockedSectionActivity() {
    override val mainSection = MainSection.Settings

    private val viewModel: SettingsViewModel by viewModels()
    private val profiles by viewModels<ConnectionProfilesViewModel> {
        ConnectionProfilesViewModel.Factory(application, connectionViewModel, editorOnly = true)
    }
    private val services by viewModels<ServiceChecksViewModel> {
        ServiceChecksViewModel.Factory(application, connectionViewModel)
    }
    private val wifiPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        profiles.refreshWifiIdentity()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.refreshSystemVpnSettingsAvailability()
            }
        }
    }

    @Composable
    override fun SectionContent() {
        var category by rememberSaveable { mutableStateOf<RelaySettingsCategory?>(null) }
        var showDiagnosticsTools by rememberSaveable { mutableStateOf(false) }
        var showServices by rememberSaveable { mutableStateOf(false) }
        var showSubscriptionOptions by rememberSaveable { mutableStateOf(false) }
        var showManualAdd by rememberSaveable { mutableStateOf(false) }
        val goBack = {
            when {
                showServices -> showServices = false
                showDiagnosticsTools -> showDiagnosticsTools = false
                else -> category = null
            }
        }
        BackHandler(category != null, onBack = goBack)
        GlassSectionControls {
            val palette = glassPalette(LocalDarkTheme.current)
            when (val selected = category) {
                null -> RelaySettingsGrid(onBack = ::finish) { item ->
                    val url = item.browserUrl
                    if (url != null) {
                        openQuickTool(url)
                        return@RelaySettingsGrid
                    }
                    val activity = when (item) {
                        RelaySettingsCategory.Doctor -> DiagnosticsActivity::class.java
                        RelaySettingsCategory.Routing -> RoutingSettingActivity::class.java
                        RelaySettingsCategory.Apps -> PerAppProxyActivity::class.java
                        RelaySettingsCategory.Backup -> BackupActivity::class.java
                        RelaySettingsCategory.Battery -> BatterySettingsActivity::class.java
                        RelaySettingsCategory.Update -> CheckUpdateActivity::class.java
                        RelaySettingsCategory.About -> AboutActivity::class.java
                        else -> null
                    }
                    if (activity != null) startActivity(Intent(this, activity)) else category = item
                }
                RelaySettingsCategory.Privacy -> {
                    val timeout by com.v2ray.ang.ui.mobile.base.SmartLock.timeout.collectAsStateWithLifecycle()
                    Column(Modifier.fillMaxSize()) {
                        GlassSectionHeader(stringResource(selected.label), goBack)
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                            GlassPreferenceGroup(stringResource(R.string.relay_lock_title)) {
                                val intervals = listOf(-1) + com.v2ray.ang.ui.mobile.base.SmartLock.intervals
                                SettingsListItem(
                                    title = stringResource(R.string.relay_lock_timeout),
                                    entries = listOf(R.string.relay_lock_off, R.string.relay_lock_immediate, R.string.relay_lock_one,
                                        R.string.relay_vpn_pause_five, R.string.relay_vpn_pause_fifteen).map { stringResource(it) },
                                    values = intervals.map(Int::toString),
                                    selectedValue = timeout.toString(),
                                    onSelected = { value ->
                                        authenticateSmartLock {
                                            com.v2ray.ang.ui.mobile.base.SmartLock.save(value.toInt())
                                            com.v2ray.ang.ui.mobile.base.SmartLock.unlock()
                                            com.v2ray.ang.AngApplication.application.refreshScreenProtection()
                                        }
                                    },
                                )
                                SettingsMenuItem(title = stringResource(R.string.relay_lock_now),
                                    onClick = { com.v2ray.ang.ui.mobile.base.SmartLock.lock() })
                                Text(stringResource(R.string.relay_lock_description), Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            GlassPreferenceGroup(stringResource(R.string.relay_privacy)) {
                                var secure by remember { mutableStateOf(MmkvManager.decodeSettingsBool(AppConfig.PREF_RELAY_SECURE_SCREEN, false)) }
                                SettingsSwitchItem(title = stringResource(R.string.relay_secure_screen), checked = secure,
                                    onCheckedChange = {
                                        com.v2ray.ang.AngApplication.application.setScreenProtection(it)
                                        secure = MmkvManager.decodeSettingsBool(AppConfig.PREF_RELAY_SECURE_SCREEN, false)
                                    })
                            }
                            NavigationBarsSpacer()
                        }
                    }
                }
                RelaySettingsCategory.Smart -> {
                    Column(Modifier.fillMaxSize()) {
                        GlassSectionHeader(stringResource(selected.label), goBack)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            GlassConnectionProfiles(profiles, palette,
                                onAndroidSettings = { viewModel.openSystemVpnSettings(this@SettingsActivity) },
                                onRequestWifiPermission = {
                                    wifiPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                                },
                                inlineEditor = true, onClose = goBack)
                        }
                    }
                }
                else -> {
                    if (showServices) {
                        Column(Modifier.fillMaxSize()) {
                            GlassSectionHeader(stringResource(R.string.glass_services), goBack)
                            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                                GlassServiceChecks(services, palette, 8.dp, rememberReducedGlassEffects())
                            }
                        }
                    } else if (showDiagnosticsTools) {
                        Column(Modifier.fillMaxSize()) {
                            GlassSectionHeader(stringResource(R.string.relay_diagnostics), goBack)
                            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                                GlassPreferenceGroup(stringResource(R.string.relay_diagnostics)) {
                                    SettingsMenuItem(title = stringResource(R.string.doctor_title),
                                        onClick = { startActivity(Intent(this@SettingsActivity, DiagnosticsActivity::class.java)) })
                                    SettingsMenuItem(title = stringResource(R.string.glass_services), onClick = { showServices = true })
                                    SettingsMenuItem(title = stringResource(R.string.title_logcat),
                                        onClick = { startActivity(Intent(this@SettingsActivity, LogcatActivity::class.java)) })
                                }
                                NavigationBarsSpacer()
                            }
                        }
                    } else SettingsScreen(
                        category = selected,
                        viewModel = viewModel,
                        onBackClick = goBack,
                        onModeHelpClicked = { viewModel.openModeHelp(this) },
                        onSystemVpnSettingsClicked = { viewModel.openSystemVpnSettings(this) },
                        onNotifications = {
                            val intent = if (Build.VERSION.SDK_INT >= 26) {
                                Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                            } else {
                                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.fromParts("package", packageName, null))
                            }
                            startActivity(intent)
                        },
                        onCoreAssets = { startActivity(Intent(this, UserAssetActivity::class.java)) },
                        advancedActions = {
                            SettingsMenuItem(title = stringResource(R.string.relay_subscription_settings),
                                onClick = { showSubscriptionOptions = true })
                            SettingsMenuItem(title = stringResource(R.string.relay_manual_add), onClick = { showManualAdd = true })
                            SettingsMenuItem(title = stringResource(R.string.title_service_restart), onClick = { returnAction(RESTART) })
                            SettingsMenuItem(title = stringResource(R.string.title_export_all), onClick = { returnAction(EXPORT) })
                            SettingsMenuItem(title = stringResource(R.string.relay_diagnostics),
                                onClick = { showDiagnosticsTools = true })
                        },
                    )
                }
            }
        }
        if (showSubscriptionOptions) RelaySubscriptionUpdateOptions { showSubscriptionOptions = false }
        if (showManualAdd) SelectListDialog(
            options = ImportMenuAction.entries.filter { it.action is MainAction.ImportManually },
            optionText = { stringResource(it.labelRes) },
            onSelected = { returnAction(it.name) },
            onDismiss = { showManualAdd = false },
        )
    }

    private fun openQuickTool(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            selector = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            AppNotificationManager.show(getString(R.string.relay_tool_no_browser), AppNotificationType.ERROR)
        }
    }

    private fun returnAction(action: String) {
        setResult(RESULT_OK, Intent().putExtra(ACTION, action))
        finish()
    }

    companion object {
        internal const val ACTION = "relay_settings_action"
        internal const val RESTART = "restart"
        internal const val EXPORT = "export"
    }
}

@Composable
private fun RelaySettingsGrid(onBack: () -> Unit, onSelect: (RelaySettingsCategory) -> Unit) {
    val view = LocalView.current
    val dark = LocalDarkTheme.current
    val palette = glassPalette(dark)
    val groups = listOf(
        R.string.relay_settings_main_group to listOf(RelaySettingsCategory.Vpn, RelaySettingsCategory.Smart, RelaySettingsCategory.Apps, RelaySettingsCategory.Routing),
        R.string.relay_settings_appearance_group to listOf(RelaySettingsCategory.Interface, RelaySettingsCategory.FontSize, RelaySettingsCategory.Density, RelaySettingsCategory.ControlPanel, RelaySettingsCategory.Gestures),
        R.string.relay_settings_tools_group to listOf(RelaySettingsCategory.Ping, RelaySettingsCategory.Doctor, RelaySettingsCategory.Speedtest, RelaySettingsCategory.ConnectionCheck, RelaySettingsCategory.MyIp, RelaySettingsCategory.DnsCheck),
        R.string.relay_settings_system_group to listOf(RelaySettingsCategory.Backup, RelaySettingsCategory.Privacy, RelaySettingsCategory.Battery, RelaySettingsCategory.Update, RelaySettingsCategory.Core, RelaySettingsCategory.Advanced, RelaySettingsCategory.About),
    )
    Column(Modifier.fillMaxSize()) {
        GlassSectionHeader(stringResource(R.string.title_settings), onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            groups.forEach { (label, items) ->
                GlassPreferenceGroup(stringResource(label)) {
                    items.forEach { category ->
                        Row(
                            Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                if (category.browserUrl != null) relayHaptic(view)
                                onSelect(category)
                            }.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(painterResource(category.icon), null, Modifier.size(20.dp),
                                tint = Color(if (dark) category.darkTint else category.lightTint))
                            Text(stringResource(category.label), Modifier.weight(1f), color = palette.foreground,
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (label == R.string.relay_settings_tools_group) Text(stringResource(R.string.relay_tool_browser_route),
                        Modifier.padding(horizontal = 12.dp, vertical = 5.dp), color = palette.secondary,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            NavigationBarsSpacer()
        }
    }
}

@Composable
internal fun SettingsScreen(
    category: RelaySettingsCategory,
    viewModel: SettingsViewModel,
    onBackClick: () -> Unit,
    onModeHelpClicked: () -> Unit,
    onSystemVpnSettingsClicked: () -> Unit,
    onNotifications: () -> Unit,
    onCoreAssets: () -> Unit,
    advancedActions: @Composable () -> Unit,
) {
    val scrollState = rememberScrollState()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val systemVpnSettingsAvailable by viewModel.systemVpnSettingsAvailable.collectAsStateWithLifecycle()

    var localDns by rememberMmkvBool(AppConfig.PREF_LOCAL_DNS_ENABLED, false)
    var fakeDns by rememberMmkvBool(AppConfig.PREF_FAKE_DNS_ENABLED, false)
    var appendHttpProxy by rememberMmkvBool(AppConfig.PREF_APPEND_HTTP_PROXY, false)
    var vpnDns by rememberMmkvString(AppConfig.PREF_VPN_DNS, "")
    var vpnBypassLan by rememberMmkvString(AppConfig.PREF_VPN_BYPASS_LAN, AppConfig.DEFAULT_VPN_BYPASS_LAN)
    var vpnInterfaceAddress by rememberMmkvString(AppConfig.PREF_VPN_INTERFACE_ADDRESS_CONFIG_INDEX, "0")
    var vpnMtu by rememberMmkvString(AppConfig.PREF_VPN_MTU, "")

    var mux by rememberMmkvBool(AppConfig.PREF_MUX_ENABLED, false)
    var muxConcurrency by rememberMmkvString(AppConfig.PREF_MUX_CONCURRENCY, "8")
    var muxXudpConcurrency by rememberMmkvString(AppConfig.PREF_MUX_XUDP_CONCURRENCY, AppConfig.DEFAULT_MUX_XUDP_CONCURRENCY)
    var muxXudpQuic by rememberMmkvString(AppConfig.PREF_MUX_XUDP_QUIC, "reject")

    var fragment by rememberMmkvBool(AppConfig.PREF_FRAGMENT_ENABLED, false)
    var fragmentPackets by rememberMmkvString(AppConfig.PREF_FRAGMENT_PACKETS, "tlshello")
    var fragmentLength by rememberMmkvString(AppConfig.PREF_FRAGMENT_LENGTH, "50-100")
    var fragmentInterval by rememberMmkvString(AppConfig.PREF_FRAGMENT_INTERVAL, "10-20")
    var fragmentMaxSplit by rememberMmkvString(AppConfig.PREF_FRAGMENT_MAXSPLIT, "10")
    var hysteriaPortHoppingInterval by rememberMmkvString(AppConfig.PREF_HYSTERIA_PORT_HOPPING_INTERVAL, "30")
    var observatoryLeastPingInterval by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_PING_INTERVAL, AppConfig.OBSERVATORY_LEAST_PING_INTERVAL)
    var observatoryLeastLoadInterval by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_LOAD_INTERVAL, AppConfig.OBSERVATORY_LEAST_LOAD_INTERVAL)
    var observatoryLeastLoadMethod by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_LOAD_METHOD, AppConfig.OBSERVATORY_LEAST_LOAD_METHOD)
    var observatoryLeastLoadSampling by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_LOAD_SAMPLING, AppConfig.OBSERVATORY_LEAST_LOAD_SAMPLING)
    var observatoryLeastLoadTimeout by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_LOAD_TIMEOUT, AppConfig.OBSERVATORY_LEAST_LOAD_TIMEOUT)

    var mode by rememberMmkvString(AppConfig.PREF_MODE, VPN)
    var enableRootMode by rememberMmkvBool(AppConfig.PREF_ROOT_MODE_ENABLE, false)
    var lanSharing by rememberMmkvBool(AppConfig.PREF_ROOT_LAN_SHARING, false)

    var hevTunLogLevel by rememberMmkvString(AppConfig.PREF_HEV_TUNNEL_LOGLEVEL, AppConfig.DEFAULT_HEV_TUNNEL_LOGLEVEL)
    var hevTunRwTimeout by rememberMmkvString(AppConfig.PREF_HEV_TUNNEL_RW_TIMEOUT, "")
    var useHevTun by rememberMmkvBool(AppConfig.PREF_USE_HEV_TUNNEL, true)

    var enableLocalProxy by rememberMmkvBool(AppConfig.PREF_ENABLE_LOCAL_PROXY, true)
    var socksPort by rememberMmkvString(AppConfig.PREF_SOCKS_PORT, "")
    var dynamicSocksPort by rememberMmkvBool(AppConfig.PREF_DYNAMIC_SOCKS_PORT, false)
    var socksUsername by rememberMmkvString(AppConfig.PREF_SOCKS_USERNAME, "")
    var socksPassword by rememberMmkvString(AppConfig.PREF_SOCKS_PASSWORD, "")
    var socksEnableUdp by rememberMmkvBool(AppConfig.PREF_SOCKS_ENABLE_UDP, AppConfig.DEFAULT_SOCKS_ENABLE_UDP)
    var proxySharing by rememberMmkvBool(AppConfig.PREF_PROXY_SHARING, false)

    var speedEnabled by rememberMmkvBool(AppConfig.PREF_SPEED_ENABLED, false)
    var confirmRemove by rememberMmkvBool(AppConfig.PREF_CONFIRM_REMOVE, false)
    var groupAllDisplay by rememberMmkvBool(AppConfig.PREF_GROUP_ALL_DISPLAY, false)
    var language by remember {
        mutableStateOf(
            MmkvManager.decodeSettingsString(AppConfig.PREF_LANGUAGE, "auto")
                ?.takeIf { it in setOf("auto", "ru", "en") } ?: "auto"
        )
    }
    var uiModeNight by rememberMmkvString(AppConfig.PREF_UI_MODE_NIGHT, "0")

    var ipv6Enabled by rememberMmkvBool(AppConfig.PREF_IPV6_ENABLED, false)
    var preferIpv6 by rememberMmkvBool(AppConfig.PREF_PREFER_IPV6, false)
    var sniffingEnabled by rememberMmkvBool(AppConfig.PREF_SNIFFING_ENABLED, true)
    var routeOnlyEnabled by rememberMmkvBool(AppConfig.PREF_ROUTE_ONLY_ENABLED, false)
    var remoteDns by rememberMmkvString(AppConfig.PREF_REMOTE_DNS, "")
    var domesticDns by rememberMmkvString(AppConfig.PREF_DOMESTIC_DNS, "")
    var dnsParallelQuery by rememberMmkvBool(AppConfig.PREF_DNS_PARALLEL_QUERY, false)
    var dnsServeStale by rememberMmkvBool(AppConfig.PREF_DNS_SERVE_STALE, false)
    var validateRegion by rememberMmkvBool(AppConfig.PREF_DNS_VALIDATE_REGION, true)
    var dnsHosts by rememberMmkvString(AppConfig.PREF_DNS_HOSTS, "")
    var coreLogLevel by rememberMmkvString(AppConfig.PREF_LOGLEVEL, "warning")
    var outboundResolveMethod by rememberMmkvString(AppConfig.PREF_OUTBOUND_DOMAIN_RESOLVE_METHOD, AppConfig.DEFAULT_OUTBOUND_DOMAIN_RESOLVE_METHOD)

    var isBooted by rememberMmkvBool(AppConfig.PREF_IS_BOOTED, false)
    var realPingConcurrency by rememberMmkvString(AppConfig.PREF_REAL_PING_CONCURRENCY, "16")
    var ipApiUrl by rememberMmkvString(AppConfig.PREF_IP_API_URL, "")

    val isVpn = mode == VPN
    val hevTunEnabled = isVpn && useHevTun
    val localProxyForced = hevTunEnabled
    val effectiveLocalProxy = enableLocalProxy || localProxyForced
    val muxXudpConcurrencyInt = muxXudpConcurrency.toIntOrNull() ?: AppConfig.DEFAULT_MUX_XUDP_CONCURRENCY.toInt()

    val languageEntries = stringArrayResource(R.array.language_select).toList()
    val languageValues = stringArrayResource(R.array.language_select_value).toList()
    val uiModeNightEntries = stringArrayResource(R.array.ui_mode_night).toList()
    val uiModeNightValues = stringArrayResource(R.array.ui_mode_night_value).toList()
    val bypassLanEntries = stringArrayResource(R.array.vpn_bypass_lan).toList()
    val bypassLanValues = stringArrayResource(R.array.vpn_bypass_lan_value).toList()
    val interfaceAddrEntries = stringArrayResource(R.array.vpn_interface_address).toList()
    val interfaceAddrValues = stringArrayResource(R.array.vpn_interface_address_value).toList()
    val hevLogEntries = stringArrayResource(R.array.hev_tunnel_loglevel).toList()
    val hevLogValues = stringArrayResource(R.array.hev_tunnel_loglevel).toList()
    val coreLogLevelEntries = stringArrayResource(R.array.core_loglevel).toList()
    val coreLogLevelValues = stringArrayResource(R.array.core_loglevel).toList()
    val outboundResolveEntries = stringArrayResource(R.array.outbound_domain_resolve_method).toList()
    val outboundResolveValues = stringArrayResource(R.array.outbound_domain_resolve_method_value).toList()
    val xudpQuicEntries = stringArrayResource(R.array.mux_xudp_quic_entries).toList()
    val xudpQuicValues = stringArrayResource(R.array.mux_xudp_quic_value).toList()
    val fragmentPacketsEntries = stringArrayResource(R.array.fragment_packets).toList()
    val fragmentPacketsValues = stringArrayResource(R.array.fragment_packets).toList()
    val observatoryLeastLoadMethodEntries = stringArrayResource(R.array.observatory_least_load_method).toList()
    val observatoryLeastLoadMethodValues = stringArrayResource(R.array.observatory_least_load_method).toList()
    val modeEntries = stringArrayResource(R.array.mode_entries).toList()
    val modeValues = stringArrayResource(R.array.mode_value).toList()

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = Color.Transparent,
        topBar = {
            GlassSectionHeader(
                title = stringResource(category.label),
                onBack = onBackClick,
                loading = isLoading
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScrollbar(scrollState)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            if (category == RelaySettingsCategory.Ping) {
                var method by rememberMmkvString(AppConfig.PREF_PING_METHOD, "Real")
                var timeout by rememberMmkvString(AppConfig.PREF_PING_TIMEOUT, "")
                var endpoint by rememberMmkvString(AppConfig.PREF_SMART_PING_ENDPOINT, "Google")
                var customUrl by rememberMmkvString(AppConfig.PREF_SMART_PING_CUSTOM_URL, "")
                var activeTestUrl by rememberMmkvString(AppConfig.PREF_DELAY_TEST_URL, "")
                var unavailableLast by rememberMmkvBool(AppConfig.PREF_PING_UNAVAILABLE_LAST, true)
                var storedPolicy by rememberMmkvString(AppConfig.PREF_SERVER_BROWSER, "")
                val browser = com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy.decode(
                    storedPolicy, MmkvManager.decodeSettingsStringSet(AppConfig.PREF_FAVORITE_SERVERS).orEmpty(),
                )
                GlassPreferenceGroup(title = stringResource(R.string.relay_ping_settings)) {
                    SettingsListItem(
                        title = stringResource(R.string.relay_ping_method),
                        entries = listOf(stringResource(R.string.relay_ping_automatic), stringResource(R.string.relay_ping_tcp)),
                        values = listOf("Real", "Tcp"),
                        selectedValue = method,
                        onSelected = { method = it },
                    )
                    SettingsEditItem(
                        title = stringResource(R.string.relay_ping_timeout),
                        value = timeout,
                        keyboardNumber = true,
                        onValueChanged = { timeout = it },
                    )
                    Text(stringResource(R.string.relay_ping_2_timeout_description), style = MaterialTheme.typography.bodySmall)
                    SettingsListItem(
                        title = stringResource(R.string.relay_ping_endpoint),
                        entries = listOf("Google", "Cloudflare", "Microsoft", stringResource(R.string.relay_ping_custom_endpoint)),
                        values = listOf("Google", "Cloudflare", "Microsoft", "Custom"),
                        selectedValue = endpoint,
                        onSelected = { endpoint = it },
                    )
                    if (endpoint == "Custom") {
                        SettingsEditItem(
                            title = stringResource(R.string.relay_ping_custom_endpoint),
                            value = customUrl,
                            onValueChanged = { customUrl = it },
                        )
                        if (com.v2ray.ang.dto.validPingUrl(customUrl) == null) {
                            Text(stringResource(R.string.relay_ping_invalid_endpoint), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    SettingsEditItem(
                        title = stringResource(R.string.title_pref_delay_test_url),
                        value = activeTestUrl,
                        onValueChanged = { activeTestUrl = it },
                    )
                    SettingsEditItem(
                        title = stringResource(R.string.title_pref_real_ping_concurrency),
                        value = realPingConcurrency,
                        keyboardNumber = true,
                        onValueChanged = { realPingConcurrency = it }
                    )
                    SettingsSwitchItem(title = stringResource(R.string.relay_ping_unavailable_last),
                        checked = unavailableLast, onCheckedChange = { unavailableLast = it })
                    SettingsSwitchItem(title = stringResource(R.string.browser_sort_ping),
                        checked = browser.sortByDelay, onCheckedChange = { storedPolicy = browser.copy(sortByDelay = it).encode() })
                    SettingsSwitchItem(title = stringResource(R.string.browser_hide_unavailable),
                        checked = browser.hideUnavailable, onCheckedChange = { storedPolicy = browser.copy(hideUnavailable = it).encode() })
                }
            }
            if (category == RelaySettingsCategory.FontSize) {
                GlassPreferenceGroup(stringResource(R.string.relay_font_preview)) {
                    com.v2ray.ang.ui.mobile.compose.RelayFontSizePicker()
                }
            }
            if (category == RelaySettingsCategory.ControlPanel) {
                GlassPreferenceGroup(stringResource(R.string.relay_control_panel)) {
                    com.v2ray.ang.ui.mobile.main.component.ControlPanelPreference()
                }
            }
            if (category == RelaySettingsCategory.Density) GlassPreferenceGroup(stringResource(R.string.relay_catalog_density)) {
                var compactCatalog by rememberMmkvBool(AppConfig.PREF_RELAY_COMPACT_CATALOG)
                SettingsListItem(
                    title = stringResource(R.string.relay_catalog_density),
                    entries = listOf(stringResource(R.string.relay_density_standard), stringResource(R.string.relay_density_compact)),
                    values = listOf("standard", "compact"),
                    selectedValue = if (compactCatalog) "compact" else "standard",
                    onSelected = { compactCatalog = it == "compact" },
                )
            }
            if (category == RelaySettingsCategory.Gestures) GlassPreferenceGroup(stringResource(R.string.relay_appearance_gestures_widgets)) {
                val tabSwipes by SettingsChangeManager.tabSwipes.collectAsStateWithLifecycle()
                SettingsSwitchItem(title = stringResource(R.string.relay_tab_swipes), checked = tabSwipes ?: MmkvManager.decodeSettingsBool(AppConfig.PREF_RELAY_TAB_SWIPES, true),
                    onCheckedChange = SettingsChangeManager::setTabSwipes)
                var gestures by rememberMmkvBool(AppConfig.PREF_RELAY_GESTURES, true)
                SettingsSwitchItem(title = stringResource(R.string.relay_gestures), checked = gestures,
                    onCheckedChange = { gestures = it })
                var haptics by rememberMmkvBool(AppConfig.PREF_RELAY_HAPTICS, true)
                SettingsSwitchItem(title = stringResource(R.string.relay_haptics),
                    checked = haptics, onCheckedChange = { haptics = it })
                Text(stringResource(R.string.relay_settings_widget_hint), Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (category == RelaySettingsCategory.Interface) GlassPreferenceGroup(
                title = stringResource(R.string.title_ui_settings)
            ) {
                com.v2ray.ang.ui.mobile.compose.AccentPicker()
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_speed_enabled),
                    summary = stringResource(R.string.summary_pref_speed_enabled),
                    checked = speedEnabled,
                    onCheckedChange = { speedEnabled = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_confirm_remove),
                    summary = stringResource(R.string.summary_pref_confirm_remove),
                    checked = confirmRemove,
                    onCheckedChange = { confirmRemove = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_group_all_display),
                    summary = stringResource(R.string.summary_pref_group_all_display),
                    checked = groupAllDisplay,
                    onCheckedChange = {
                        groupAllDisplay = it
                        SettingsChangeManager.makeSetupGroupTab()
                    }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_language),
                    entries = languageEntries,
                    values = languageValues,
                    selectedValue = language,
                    onSelected = {
                        language = it
                        AppLocaleManager.setApplicationLanguage(it)
                    }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_pref_ui_mode_night),
                    entries = uiModeNightEntries,
                    values = uiModeNightValues,
                    selectedValue = uiModeNight,
                    onSelected = {
                        uiModeNight = it
                        ThemeManager.setThemeMode(it)
                    }
                )
                SettingsMenuItem(title = stringResource(R.string.relay_notification_settings), onClick = onNotifications)
            }

            if (category == RelaySettingsCategory.Vpn) GlassPreferenceGroup(
                title = stringResource(R.string.title_vpn_settings)
            ) {
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_ipv6_enabled),
                    summary = stringResource(R.string.summary_pref_ipv6_enabled),
                    checked = ipv6Enabled,
                    onCheckedChange = { ipv6Enabled = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_prefer_ipv6),
                    summary = stringResource(R.string.summary_pref_prefer_ipv6),
                    checked = preferIpv6,
                    onCheckedChange = { preferIpv6 = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_local_dns_enabled),
                    summary = stringResource(R.string.summary_pref_local_dns_enabled),
                    checked = localDns,
                    enabled = isVpn,
                    onCheckedChange = { localDns = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_fake_dns_enabled),
                    summary = stringResource(R.string.summary_pref_fake_dns_enabled),
                    checked = fakeDns,
                    enabled = isVpn && localDns,
                    onCheckedChange = { fakeDns = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_vpn_dns),
                    value = vpnDns,
                    enabled = isVpn && !localDns,
                    onValueChanged = { vpnDns = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_append_http_proxy),
                    summary = stringResource(R.string.summary_pref_append_http_proxy),
                    checked = appendHttpProxy,
                    enabled = effectiveLocalProxy,
                    onCheckedChange = { appendHttpProxy = it }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_pref_vpn_bypass_lan),
                    entries = bypassLanEntries,
                    values = bypassLanValues,
                    selectedValue = vpnBypassLan,
                    enabled = isVpn,
                    onSelected = { vpnBypassLan = it }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_pref_vpn_interface_address),
                    entries = interfaceAddrEntries,
                    values = interfaceAddrValues,
                    selectedValue = vpnInterfaceAddress,
                    enabled = isVpn,
                    onSelected = { vpnInterfaceAddress = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_vpn_mtu),
                    value = vpnMtu,
                    enabled = isVpn,
                    keyboardNumber = true,
                    onValueChanged = { vpnMtu = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_use_hev_tunnel),
                    summary = stringResource(R.string.summary_pref_use_hev_tunnel),
                    checked = useHevTun,
                    enabled = isVpn,
                    onCheckedChange = {
                        useHevTun = it
                        if (it && !enableLocalProxy) {
                            enableLocalProxy = true
                        }
                    }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_pref_hev_tunnel_loglevel),
                    entries = hevLogEntries,
                    values = hevLogValues,
                    selectedValue = hevTunLogLevel,
                    enabled = hevTunEnabled,
                    onSelected = { hevTunLogLevel = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_hev_tunnel_rw_timeout),
                    value = hevTunRwTimeout,
                    enabled = hevTunEnabled,
                    keyboardNumber = true,
                    onValueChanged = { hevTunRwTimeout = it }
                )
            }

            if (category == RelaySettingsCategory.Core) GlassPreferenceGroup(
                title = stringResource(R.string.title_core_settings)
            ) {
                SettingsMenuItem(title = stringResource(R.string.title_user_asset_setting), onClick = onCoreAssets)
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_sniffing_enabled),
                    summary = stringResource(R.string.summary_pref_sniffing_enabled),
                    checked = sniffingEnabled,
                    onCheckedChange = { sniffingEnabled = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_route_only_enabled),
                    summary = stringResource(R.string.summary_pref_route_only_enabled),
                    checked = routeOnlyEnabled,
                    onCheckedChange = { routeOnlyEnabled = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_enable_local_proxy),
                    summary = stringResource(R.string.summary_pref_enable_local_proxy),
                    checked = enableLocalProxy,
                    enabled = !localProxyForced,
                    onCheckedChange = {
                        if (!localProxyForced) {
                            enableLocalProxy = it
                            if (!it && appendHttpProxy) {
                                appendHttpProxy = false
                            }
                        }
                    }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_proxy_sharing_enabled),
                    summary = stringResource(R.string.summary_pref_proxy_sharing_enabled),
                    checked = proxySharing,
                    enabled = effectiveLocalProxy,
                    onCheckedChange = { proxySharing = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_dynamic_socks_port),
                    summary = stringResource(R.string.summary_pref_dynamic_socks_port),
                    checked = dynamicSocksPort,
                    enabled = effectiveLocalProxy,
                    onCheckedChange = { dynamicSocksPort = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_socks_port),
                    value = socksPort,
                    enabled = effectiveLocalProxy && !dynamicSocksPort,
                    keyboardNumber = true,
                    onValueChanged = { socksPort = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_socks_username),
                    value = socksUsername,
                    enabled = effectiveLocalProxy,
                    onValueChanged = { socksUsername = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_socks_password),
                    value = socksPassword,
                    enabled = effectiveLocalProxy,
                    isPassword = true,
                    onValueChanged = { socksPassword = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_socks_enable_udp),
                    summary = stringResource(R.string.summary_pref_socks_enable_udp),
                    checked = socksEnableUdp,
                    enabled = effectiveLocalProxy,
                    onCheckedChange = { socksEnableUdp = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_remote_dns),
                    value = remoteDns,
                    onValueChanged = { remoteDns = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_domestic_dns),
                    value = domesticDns,
                    onValueChanged = { domesticDns = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_dns_parallel_query),
                    summary = stringResource(R.string.summary_dns_parallel_query),
                    checked = dnsParallelQuery,
                    onCheckedChange = { dnsParallelQuery = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_dns_serve_stale),
                    summary = stringResource(R.string.summary_dns_serve_stale),
                    checked = dnsServeStale,
                    onCheckedChange = { dnsServeStale = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_dns_validate_region),
                    summary = stringResource(R.string.summary_pref_dns_validate_region),
                    checked = validateRegion,
                    onCheckedChange = { validateRegion = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_dns_hosts),
                    value = dnsHosts,
                    onValueChanged = { dnsHosts = it }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_core_loglevel),
                    entries = coreLogLevelEntries,
                    values = coreLogLevelValues,
                    selectedValue = coreLogLevel,
                    onSelected = { coreLogLevel = it }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_outbound_domain_resolve_method),
                    entries = outboundResolveEntries,
                    values = outboundResolveValues,
                    selectedValue = outboundResolveMethod,
                    onSelected = { outboundResolveMethod = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_hysteria_port_hopping_interval),
                    value = hysteriaPortHoppingInterval,
                    onValueChanged = { hysteriaPortHoppingInterval = it }
                )
            }

            if (category == RelaySettingsCategory.Core) GlassPreferenceGroup(
                title = stringResource(R.string.title_mux_settings)
            ) {
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_mux_enabled),
                    summary = stringResource(R.string.summary_pref_mux_enabled),
                    checked = mux,
                    onCheckedChange = { mux = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_mux_concurrency),
                    value = muxConcurrency,
                    enabled = mux,
                    keyboardNumber = true,
                    onValueChanged = { muxConcurrency = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_mux_xudp_concurrency),
                    value = muxXudpConcurrency,
                    enabled = mux,
                    keyboardNumber = true,
                    onValueChanged = { muxXudpConcurrency = it }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_pref_mux_xudp_quic),
                    entries = xudpQuicEntries,
                    values = xudpQuicValues,
                    selectedValue = muxXudpQuic,
                    enabled = mux && muxXudpConcurrencyInt >= 0,
                    onSelected = { muxXudpQuic = it }
                )
            }

            if (category == RelaySettingsCategory.Core) GlassPreferenceGroup(
                title = stringResource(R.string.title_fragment_settings)
            ) {
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_fragment_enabled),
                    checked = fragment,
                    onCheckedChange = { fragment = it }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_pref_fragment_packets),
                    entries = fragmentPacketsEntries,
                    values = fragmentPacketsValues,
                    selectedValue = fragmentPackets,
                    enabled = fragment,
                    onSelected = { fragmentPackets = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_fragment_length),
                    value = fragmentLength,
                    enabled = fragment,
                    onValueChanged = { fragmentLength = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_fragment_interval),
                    value = fragmentInterval,
                    enabled = fragment,
                    onValueChanged = { fragmentInterval = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_fragment_maxsplit),
                    value = fragmentMaxSplit,
                    enabled = fragment,
                    keyboardNumber = true,
                    onValueChanged = { fragmentMaxSplit = it }
                )
            }

            if (category == RelaySettingsCategory.Core) GlassPreferenceGroup(
                title = stringResource(R.string.title_observatory_settings)
            ) {
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_observatory_least_ping_interval),
                    value = observatoryLeastPingInterval,
                    onValueChanged = {
                        viewModel.validateObservatoryDuration(it)?.let { value ->
                            observatoryLeastPingInterval = value
                        }
                    }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_observatory_least_load_interval),
                    value = observatoryLeastLoadInterval,
                    onValueChanged = {
                        viewModel.validateObservatoryDuration(it)?.let { value ->
                            observatoryLeastLoadInterval = value
                        }
                    }
                )
                SettingsListItem(
                    title = stringResource(R.string.title_pref_observatory_least_load_method),
                    entries = observatoryLeastLoadMethodEntries,
                    values = observatoryLeastLoadMethodValues,
                    selectedValue = observatoryLeastLoadMethod,
                    onSelected = { observatoryLeastLoadMethod = it }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_observatory_least_load_sampling),
                    value = observatoryLeastLoadSampling,
                    keyboardNumber = true,
                    onValueChanged = {
                        viewModel.validateObservatorySampling(it)?.let { value ->
                            observatoryLeastLoadSampling = value
                        }
                    }
                )
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_observatory_least_load_timeout),
                    value = observatoryLeastLoadTimeout,
                    onValueChanged = {
                        viewModel.validateObservatoryDuration(it)?.let { value ->
                            observatoryLeastLoadTimeout = value
                        }
                    }
                )
            }

            if (category == RelaySettingsCategory.Advanced) GlassPreferenceGroup(
                title = stringResource(R.string.title_advanced)
            ) {
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_is_booted),
                    summary = stringResource(R.string.summary_pref_is_booted),
                    checked = isBooted,
                    onCheckedChange = { isBooted = it }
                )
                if (systemVpnSettingsAvailable) {
                    SettingsMenuItem(
                        title = stringResource(R.string.title_system_vpn_settings),
                        subtitle = stringResource(R.string.summary_system_vpn_settings),
                        onClick = onSystemVpnSettingsClicked
                    )
                }
                SettingsEditItem(
                    title = stringResource(R.string.title_pref_ip_api_url),
                    value = ipApiUrl,
                    onValueChanged = { ipApiUrl = it }
                )
                advancedActions()
            }

            if (category == RelaySettingsCategory.Advanced) GlassPreferenceGroup(
                title = stringResource(R.string.title_mode_settings)
            ) {
                SettingsListItem(
                    title = stringResource(R.string.title_mode),
                    entries = modeEntries,
                    values = modeValues,
                    selectedValue = mode,
                    onSelected = { mode = it }
                )
                SettingsMenuItem(
                    title = stringResource(R.string.title_mode_help),
                    onClick = onModeHelpClicked
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_root_mode_enabled),
                    summary = stringResource(R.string.summary_root_mode_enabled),
                    checked = enableRootMode,
                    onCheckedChange = { newValue ->
                        if (newValue && !RootManager.cachedRoot()) {
                            viewModel.checkAndRequestRoot {
                                enableRootMode = true
                            }
                        } else {
                            enableRootMode = newValue
                        }
                    }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_root_lan_sharing),
                    summary = stringResource(R.string.summary_root_lan_sharing),
                    checked = lanSharing,
                    onCheckedChange = { newValue ->
                        if (newValue && !RootManager.cachedRoot()) {
                            viewModel.checkAndRequestRoot {
                                lanSharing = true
                            }
                        } else {
                            lanSharing = newValue
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            NavigationBarsSpacer()
        }
    }
}
