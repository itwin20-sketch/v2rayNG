package com.v2ray.ang.vm

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.v2ray.ang.service.VpnPause
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.ui.mobile.main.TrustedWifiAction
import com.v2ray.ang.ui.mobile.main.connectionProfileNetwork
import com.v2ray.ang.ui.mobile.main.ConnectionProfiles
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.ui.mobile.main.ConnectionTransition
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.ProfileNetworkAction
import com.v2ray.ang.ui.mobile.main.SmartEvent
import com.v2ray.ang.ui.mobile.main.ProfileRules
import com.v2ray.ang.ui.mobile.main.ProfileServer
import com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy
import com.v2ray.ang.ui.mobile.main.countryFromProfileFlag
import com.v2ray.ang.ui.mobile.main.profileNetworkAction
import com.v2ray.ang.ui.mobile.main.profileMeasurementNetwork
import com.v2ray.ang.handler.subscriptionDisplayName
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

internal enum class ProfileNotice { None, Switching, NoServer, ProtectionRequired, PermissionRequired, Failed }

internal data class ProfileLink(
    val network: ProfileNetwork = ProfileNetwork.Offline,
    val handle: Long = -1,
    val ssid: String? = null,
    val validated: Boolean = false,
    val physicalNetwork: Network? = null,
    val upstreamRevision: Long = 0,
    val wifiSuspect: Boolean = false,
) {
    fun sameUpstream(other: ProfileLink): Boolean =
        upstreamRevision == other.upstreamRevision && physicalNetwork == other.physicalNetwork &&
            handle == other.handle && network == other.network && ssid == other.ssid
}

internal data class ConnectionProfilesState(
    val settings: ConnectionProfiles? = null,
    val link: ProfileLink = ProfileLink(),
    val servers: List<ProfileServer> = emptyList(),
    val applied: ProfileMode? = null,
    val lockdown: Boolean? = null,
    val notice: ProfileNotice = ProfileNotice.None,
    val paused: Boolean = false,
    val running: Boolean = false,
    val automationHeld: Boolean = false,
    val pingProgress: String? = null,
)

internal sealed interface ProfileStart {
    data object Legacy : ProfileStart
    data object Blocked : ProfileStart
    data class Selected(val guid: String) : ProfileStart
}

/** Owns policy evaluation for the mobile task. The daemon still owns every connection. */
internal class ConnectionProfilesViewModel(
    application: Application,
    private val vpn: MainViewModel,
    private val editorOnly: Boolean,
) : BaseViewModel(application) {
    private val model = MutableStateFlow(ConnectionProfilesState())
    val state = model.asStateFlow()
    private val storageLock = Mutex()
    private val foreground = MutableStateFlow(false)
    private val networkRefresh = MutableStateFlow(0)
    private val requests = MutableStateFlow(0)
    private var pausedOn: Long? = null
    private var wanted = false
    private var observedStop = 0
    private var evaluationKey: EvaluationKey? = null
    private val attempted = mutableSetOf<String>()
    private var pending: Pending? = null
    init {
        refreshSettings()
        if (editorOnly) viewModelScope.launch {
            vpn.uiState.map { it.bulkPingProgress }.distinctUntilChanged().collect { progress ->
                val previous = model.value.pingProgress
                model.update { it.copy(pingProgress = progress) }
                if (previous != null && progress == null) refreshServers()
            }
        }
        viewModelScope.launch {
            networkRefresh.collectLatest { observeLink(application).collect { link -> model.update { it.copy(link = link) } } }
        }
        viewModelScope.launch {
            val inputs = state.map { it.settings to it.link }.distinctUntilChanged()
            val connection = vpn.uiState.map {
                VpnSnapshot(it.runningServerGuid ?: it.selectedGuid, it.isRunning, it.connectionError, it.connectionTransition, it.profileManualStop)
            }.distinctUntilChanged()
            combine(inputs, connection, foreground, requests) { pair, snapshot, resumed, _ ->
                Evaluation(pair.first, pair.second, snapshot, resumed)
            }.collectLatest { condition ->
                delay(850)
                val settings = condition.settings ?: return@collectLatest
                evaluate(settings, condition.link, condition.vpn, condition.foreground)
            }
        }
    }

    fun setForeground(value: Boolean) {
        foreground.value = value
        if (value) {
            refreshNetworks()
            MessageHelper.sendMsg2Service(app, AppConfig.MSG_PROFILE_SETTINGS_CHANGED, "")
        }
    }

    fun refreshSettings() {
        viewModelScope.launch {
            storageLock.withLock {
                val settings = withContext(Dispatchers.IO) {
                    ConnectionProfilesStorage.decode(MmkvManager.decodeSettingsString(AppConfig.PREF_CONNECTION_PROFILES))
                }
                model.update { it.copy(settings = settings) }
            }
        }
    }

    fun refreshNetworks() { networkRefresh.update { it + 1 } }

    fun refreshWifiIdentity() {
        refreshNetworks()
        MessageHelper.sendMsg2Service(app, AppConfig.MSG_PROFILE_WIFI_PERMISSION_CHANGED, "")
    }

    fun testProfileServers(profile: ProfileMode, guids: List<String>) {
        viewModelScope.launch {
            val method = withContext(Dispatchers.IO) { SettingsManager.getPingMethod() }
            val snapshot = state.value
            if (profileMeasurementNetwork(profile) != snapshot.link.network ||
                vpn.uiState.value.isTesting || guids.isEmpty()
            ) return@launch
            vpn.testServerDelays("", guids.distinct(), onlyTcp = method == com.v2ray.ang.dto.PingMethod.Tcp,
                rejectIfRunning = true)
        }
    }

    fun refreshServers() {
        viewModelScope.launch {
            val servers = loadProfileServers()
            model.update { it.copy(servers = servers.values.toList()) }
        }
    }

    fun select(mode: ProfileMode) {
        viewModelScope.launch {
            if (save { it.copy(mode = mode) }) {
                pausedOn = null
                attempted.clear()
                requests.update { it + 1 }
            }
        }
    }

    suspend fun save(update: (ConnectionProfiles) -> ConnectionProfiles): Boolean = storageLock.withLock {
        if (state.value.settings == null) return@withLock false
        var previousMode: ProfileMode? = null
        val saved = withContext(Dispatchers.IO) {
            MmkvManager.updateConnectionProfiles { raw ->
                val latest = ConnectionProfilesStorage.decode(raw)
                previousMode = latest.mode
                ConnectionProfilesStorage.encode(update(latest))
            }
        }
        if (saved != null) {
            val settings = ConnectionProfilesStorage.decode(saved)
            if (previousMode != settings.mode) {
                val link = state.value.link
                SmartJournal.append(SmartJournalEntry(System.currentTimeMillis(), SmartEvent.ModeSaved,
                    network = link.network, mode = settings.mode, previousMode = previousMode,
                    profile = settings.effectiveProfile(link.network, link.ssid)))
            }
            model.update { it.copy(settings = settings) }
            val acknowledged = requestProfileDaemon(app, AppConfig.MSG_PROFILE_SETTINGS_CHANGED, "${settings.requireLockdown}|${settings.mode.name}")
            if (!acknowledged && vpn.uiState.value.isRunning) {
                LogUtil.w(AppConfig.TAG, "Smart Connect settings saved without acknowledgement from the running VPN")
                toastError(R.string.relay_sc_saved_unconfirmed)
            }
        } else {
            LogUtil.w(AppConfig.TAG, "Failed to save network profiles")
            toastError(R.string.glass_home_save_error)
        }
        saved != null
    }

    fun pauseAutomation() {
        pausedOn = state.value.link.handle
        wanted = false
        pending = null
        requests.update { it + 1 }
    }

    suspend fun manualStart(): ProfileStart {
        val snapshot = state.value
        val settings = snapshot.settings ?: return ProfileStart.Legacy
        if (!withContext(Dispatchers.IO) { SettingsManager.isVpnMode() && !SettingsManager.isRootMode() }) {
            return ProfileStart.Legacy
        }
        if (snapshot.link.network == ProfileNetwork.Offline && (settings.wifi.configured || settings.mobile.configured)) {
            toastError(R.string.profile_offline)
            return ProfileStart.Blocked
        }
        val profile = settings.effectiveProfile(snapshot.link.network, snapshot.link.ssid) ?: return ProfileStart.Legacy
        val rules = settings.rules(profile)
        if (!rules.configured) return ProfileStart.Legacy
        val target = rules.ranked(loadProfileServers(rules), snapshot.link.network, System.currentTimeMillis()).firstOrNull()
        if (target == null) {
            model.update { it.copy(notice = ProfileNotice.NoServer) }
            toastError(R.string.profile_no_server)
            return ProfileStart.Blocked
        }
        pausedOn = null
        wanted = true
        attempted.clear()
        startAttempt(profile, target)
        return ProfileStart.Selected(target.guid)
    }

    private suspend fun evaluate(
        settings: ConnectionProfiles,
        link: ProfileLink,
        snapshot: VpnSnapshot,
        resumed: Boolean,
    ) {
        if (!withContext(Dispatchers.IO) {
                SettingsManager.isVpnMode() && !SettingsManager.isRootMode()
            }) return
        val (paused, held) = withContext(Dispatchers.IO) { (VpnPause.current() != null) to LauncherManager.automationHeld() }
        model.update { it.copy(paused = paused, automationHeld = held, running = snapshot.running,
            applied = if (paused) null else it.applied) }
        if (paused) return
        if (snapshot.manualStop != observedStop) {
            observedStop = snapshot.manualStop
            pausedOn = link.handle
            wanted = false
            pending = null
        }
        val profile = settings.effectiveProfile(link.network, link.ssid)
        val lockdown = if (snapshot.running && snapshot.transition == null) requestProfileDaemon(app, AppConfig.MSG_PROFILE_PROTECTION) else null
        model.update { it.copy(lockdown = lockdown) }
        if (editorOnly || snapshot.running) {
            if (snapshot.running) pending = null
            val rules = profile?.let(settings::rules)
            val matches = rules != null && snapshot.guid != null &&
                (snapshot.guid == rules.primary || snapshot.guid in rules.reserves)
            model.update { it.copy(applied = profile.takeIf { snapshot.running && matches }) }
            return
        }
        if (withContext(Dispatchers.IO) { LauncherManager.automationHeld() } ||
            settings.trustedAction(link.network, link.ssid) == TrustedWifiAction.Keep
        ) return
        if (!link.validated) return
        if (profile == null || snapshot.transition != null) return
        val rules = settings.rules(profile)
        if (!rules.configured) {
            model.update { it.copy(notice = ProfileNotice.None, applied = null) }
            return
        }
        val key = EvaluationKey(profile, link.handle, rules.copy(lastCountry = null))
        val newChoice = evaluationKey != key
        if (newChoice) {
            evaluationKey = key
            attempted.clear()
            model.update { it.copy(notice = ProfileNotice.None) }
        }
        val candidates = rules.ranked(loadProfileServers(rules), link.network, System.currentTimeMillis())
        val completed = pending
        if (completed != null && ((snapshot.error && snapshot.guid == completed.server.guid) ||
                SystemClock.elapsedRealtime() >= completed.deadline)
        ) {
            attempted.add(completed.server.guid)
            pending = null
        }
        model.update { it.copy(applied = null) }
        if (pausedOn != null || pending != null) return
        val target = candidates.firstOrNull { it.guid !in attempted }
        if (target == null) {
            model.update {
                it.copy(notice = if (candidates.isEmpty()) ProfileNotice.NoServer else ProfileNotice.Failed)
            }
            return
        }
        val action = profileNetworkAction(
            running = snapshot.running,
            lockdown = lockdown,
            foreground = resumed,
            wantsConnection = wanted || settings.canAutoConnect(profile, link.network, link.ssid),
            trusted = settings.isTrusted(link.network, link.ssid),
        )
        if (action != ProfileNetworkAction.Connect) return
        if (VpnService.prepare(app) != null) {
            model.update { it.copy(notice = ProfileNotice.PermissionRequired) }
            return
        }
        val stopToken = withContext(Dispatchers.IO) { LauncherManager.manualStopToken() }
        startAttempt(profile, target)
        if (!vpn.selectConfiguredServer(target.guid)) {
            pending = null
            model.update { it.copy(notice = ProfileNotice.Failed) }
            return
        }
        vpn.beginConnectionTransition(ConnectionTransition.Connecting)
        LauncherManager.startProfileAutomatically(app, stopToken)
    }

    private fun startAttempt(profile: ProfileMode, target: ProfileServer) {
        val wait = Pending(profile, target, SystemClock.elapsedRealtime() + 12_000L)
        pending = wait
        attempted.add(target.guid)
        viewModelScope.launch {
            delay(12_000)
            if (pending == wait) requests.update { it + 1 }
        }
    }

    private data class VpnSnapshot(
        val guid: String?, val running: Boolean, val error: Boolean,
        val transition: ConnectionTransition?, val manualStop: Int,
    )
    private data class Evaluation(val settings: ConnectionProfiles?, val link: ProfileLink, val vpn: VpnSnapshot, val foreground: Boolean)
    private data class EvaluationKey(val profile: ProfileMode, val networkHandle: Long, val rules: ProfileRules)
    private data class Pending(val profile: ProfileMode, val server: ProfileServer, val deadline: Long)

    override fun onCleared() {
        super.onCleared()
    }

    class Factory(
        private val application: Application,
        private val vpn: MainViewModel,
        private val editorOnly: Boolean = false,
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            require(modelClass == ConnectionProfilesViewModel::class.java)
            @Suppress("UNCHECKED_CAST")
            return ConnectionProfilesViewModel(application, vpn, editorOnly) as T
        }
    }
}

internal fun observeLink(context: Context) = callbackFlow<ProfileLink> {
    val manager = ContextCompat.getSystemService(context, ConnectivityManager::class.java)
    if (manager == null) {
        trySend(ProfileLink())
        close()
        return@callbackFlow
    }
    fun publish(network: Network?, capabilities: NetworkCapabilities?) {
        val type = when {
            network == null || capabilities == null -> ProfileNetwork.Offline
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> ProfileNetwork.Wifi
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ProfileNetwork.Mobile
            else -> ProfileNetwork.Other
        }
        val name = if (type == ProfileNetwork.Wifi) readWifiName(context, capabilities) else null
        val validated = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        trySend(ProfileLink(type, network?.networkHandle ?: -1, name, validated, network))
    }
    val initial = manager.activeNetwork
    val capabilities = initial?.let(manager::getNetworkCapabilities)
    if (capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) == true) {
        publish(initial, capabilities)
    }

    var upstream: Network? = null
    fun changed(network: Network, capabilities: NetworkCapabilities) {
        if (network == upstream) publish(network, capabilities)
    }
    fun lost(network: Network) {
        if (network == upstream) {
            upstream = null
            publish(null, null)
        }
    }
    val callback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        object : ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
            override fun onAvailable(network: Network) { upstream = network }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                changed(network, capabilities)
            }
            override fun onLost(network: Network) { lost(network) }
        }
    } else {
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { upstream = network }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                changed(network, capabilities)
            }
            override fun onLost(network: Network) { lost(network) }
        }
    }
    // The application's default network can be the tunnel. Observe its physical carrier separately.
    val request = NetworkRequest.Builder()
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        .build()
    val registered = runCatching { manager.requestNetwork(request, callback) }
        .onFailure { LogUtil.w(AppConfig.TAG, "Failed to observe the connection profile network", it) }.isSuccess
    awaitClose {
        if (registered) runCatching { manager.unregisterNetworkCallback(callback) }
            .onFailure { LogUtil.w(AppConfig.TAG, "Failed to release the profile network callback", it) }
    }
}

internal fun readWifiName(context: Context, capabilities: NetworkCapabilities?): String? {
    val info = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) capabilities?.transportInfo as? WifiInfo
        else legacyWifiInfo(context)
    } catch (_: SecurityException) {
        null
    }
    return info?.ssid?.let(ConnectionProfilesStorage::normalizedSsid)
}

/** Before Android 12 the callback lacks location access. Remove when minSdk reaches 31. */
@Suppress("DEPRECATION")
private fun legacyWifiInfo(context: Context): WifiInfo? =
    ContextCompat.getSystemService(context.applicationContext, WifiManager::class.java)?.connectionInfo

internal suspend fun requestProfileDaemon(app: Context, command: Int, content: String = ""): Boolean =
    kotlinx.coroutines.withTimeoutOrNull(4_000L) {
        suspendCancellableCoroutine { continuation ->
            val stopToken = if (command == AppConfig.MSG_PROFILE_RESTART) LauncherManager.manualStopToken() else null
            MessageHelper.sendMsg2ServiceForResult(app, command, content, stopToken) { accepted ->
                if (continuation.isActive) continuation.resume(accepted)
            }
        }
    } ?: false

internal suspend fun loadProfileServers(rules: ProfileRules? = null): Map<String, ProfileServer> = withContext(Dispatchers.IO) {
    val policy = ServerBrowserPolicy.decode(MmkvManager.decodeSettingsString(AppConfig.PREF_SERVER_BROWSER))
    val subscriptions = if (rules == null) MmkvManager.decodeSubscriptions().associate { it.guid to subscriptionDisplayName(it.subscription) }
        else emptyMap()
    val assigned = rules?.takeUnless { it.autoSelect && !it.hasAssignedServers }
        ?.let { listOfNotNull(it.primary) + it.reserves }
    MmkvManager.readCatalogIndex("", assigned).mapNotNull { (guid, stored) ->
        val profile = stored?.takeUnless { it.strictChainGuids != null } ?: return@mapNotNull null
        val sub = profile.subscriptionId.orEmpty()
        ProfileServer(guid, profile.remarks, policy.countries[guid] ?: countryFromProfileFlag(profile.remarks),
            sub, connectionProfileNetwork(profile.remarks, policy.networks[guid]), guid in policy.favorites,
            MmkvManager.decodeServerAffiliationInfo(guid)?.pingMeasurements.orEmpty(), subscriptions[sub])
    }.associateBy(ProfileServer::guid)
}
