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
import com.v2ray.ang.ui.mobile.main.relayCatalogNetwork
import com.v2ray.ang.ui.mobile.main.ConnectionProfiles
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.ui.mobile.main.ConnectionTransition
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.ProfileNetworkAction
import com.v2ray.ang.ui.mobile.main.ProfileRules
import com.v2ray.ang.ui.mobile.main.ProfileServer
import com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy
import com.v2ray.ang.ui.mobile.main.SmartPhase
import com.v2ray.ang.ui.mobile.main.countryFromProfileFlag
import com.v2ray.ang.ui.mobile.main.profileNetworkAction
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
)

internal data class ConnectionProfilesState(
    val settings: ConnectionProfiles? = null,
    val link: ProfileLink = ProfileLink(),
    val servers: List<ProfileServer> = emptyList(),
    val applied: ProfileMode? = null,
    val lockdown: Boolean? = null,
    val notice: ProfileNotice = ProfileNotice.None,
    val paused: Boolean = false,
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
    private var lastRejected: String? = null
    private var pending: Pending? = null
    private val recovery = SmartConnectRuntime(
        application, vpn,
        eligible = { rules, network ->
            val plan = if (rules.configured) rules else rules.copy(primary = vpn.uiState.value.selectedGuid)
            plan.ranked(loadProfileServers(plan), network, System.currentTimeMillis()).map(ProfileServer::guid)
        },
        protectionConfirmed = { requestProfileDaemon(app, AppConfig.MSG_PROFILE_PROTECTION) },
        restart = { guid -> requestProfileDaemon(app, AppConfig.MSG_PROFILE_RESTART, guid) },
    )

    init {
        refreshSettings()
        viewModelScope.launch {
            networkRefresh.collectLatest { observeLink(application).collect { link -> model.update { it.copy(link = link) } } }
        }
        viewModelScope.launch {
            val inputs = state.map { it.settings to it.link }.distinctUntilChanged()
            val connection = vpn.uiState.map {
                VpnSnapshot(it.selectedGuid, it.isRunning, it.connectionError, it.connectionTransition, it.profileManualStop)
            }.distinctUntilChanged()
            combine(inputs, connection, foreground, requests) { pair, snapshot, resumed, _ ->
                Evaluation(pair.first, pair.second, snapshot, resumed)
            }.collectLatest { condition ->
                delay(850)
                val settings = condition.settings ?: return@collectLatest
                evaluate(settings, condition.link, condition.vpn, condition.foreground)
            }
        }
        if (!editorOnly) observeRecovery()
    }

    private data class RecoveryInputs(
        val mode: ProfileMode?,
        val rules: ProfileRules?,
        val link: ProfileLink,
        val cancelSignal: Int,
        val resumeSignal: Int,
    )

    private fun observeRecovery() {
        viewModelScope.launch {
            val profileSettings = state.map { it.settings to it.link }.distinctUntilChanged()
            val stops = vpn.uiState.map { it.profileManualStop }.distinctUntilChanged()
            var localCancel = 0
            var localResume = 0
            combine(profileSettings, stops, SmartConnectStatus.cancellations, vpn.vpnResumes) { (settings, link), _, signal, resume ->
                val mode = settings?.effectiveProfile(link.network, link.ssid)
                    ?.takeUnless { settings.trustedAction(link.network, link.ssid) == TrustedWifiAction.Keep }
                RecoveryInputs(mode, mode?.let { settings.rules(it) }, link, signal, resume)
            }.collectLatest { input ->
                if (input.cancelSignal != localCancel) {
                    localCancel = input.cancelSignal
                    pauseAutomation()
                }
                if (withContext(Dispatchers.IO) { VpnPause.current() != null }) {
                    recovery.stop()
                    return@collectLatest
                }
                if (input.resumeSignal != localResume) {
                    localResume = input.resumeSignal
                    recovery.explicitStart()
                    pausedOn = null
                }
                if (input.mode != null && input.rules != null &&
                    withContext(Dispatchers.IO) { SettingsManager.isVpnMode() && !SettingsManager.isRootMode() }
                ) {
                    recovery.run(input.mode, input.rules, input.link)
                } else if (input.link.network == ProfileNetwork.Offline && recovery.tracksRunningVpn() &&
                    vpn.uiState.value.isRunning
                ) {
                    recovery.offline()
                } else {
                    SmartConnectStatus.set(null)
                }
            }
        }
    }

    fun setForeground(value: Boolean) {
        foreground.value = value
        if (value) refreshNetworks()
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
                lastRejected = null
                attempted.clear()
                requests.update { it + 1 }
            }
        }
    }

    suspend fun save(update: (ConnectionProfiles) -> ConnectionProfiles): Boolean = storageLock.withLock {
        val previous = state.value.settings ?: return@withLock false
        val updated = update(previous)
        if (updated == previous) return@withLock true
        val saved = withContext(Dispatchers.IO) {
            MmkvManager.encodeSettings(AppConfig.PREF_CONNECTION_PROFILES, ConnectionProfilesStorage.encode(updated))
        }
        if (saved) model.update { it.copy(settings = updated) }
        else {
            LogUtil.w(AppConfig.TAG, "Failed to save network profiles")
            toastError(R.string.glass_home_save_error)
        }
        saved
    }

    fun pauseAutomation(stopRecovery: Boolean = true) {
        if (stopRecovery) recovery.stop()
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
        recovery.explicitStart()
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
        val paused = withContext(Dispatchers.IO) { VpnPause.current() != null }
        model.update { it.copy(paused = paused, applied = if (paused) null else it.applied) }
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
        if (editorOnly) {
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
        val previousKey = evaluationKey
        if (previousKey != null && previousKey.networkHandle == link.handle && previousKey != key) {
            evaluationKey = key
            return
        }
        val newChoice = evaluationKey != key
        if (newChoice) {
            evaluationKey = key
            attempted.clear()
            lastRejected = null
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
        val active = if (snapshot.running) candidates.firstOrNull { it.guid == snapshot.guid } else null
        if (active != null && ((model.value.applied == profile && !newChoice) || active == candidates.firstOrNull() ||
                completed?.let { it.profile == profile && it.server == active } == true)
        ) {
            wanted = true
            pausedOn = null
            pending = null
            attempted.clear()
            model.update { it.copy(applied = profile, notice = ProfileNotice.None) }
            if (rules.keepCountry && active.country != null && active.country != rules.lastCountry) {
                save { current ->
                    current.edit(profile, current.rules(profile).copy(lastCountry = active.country))
                }
            }
            return
        }
        if (!snapshot.running) model.update { it.copy(applied = null) }
        if (pausedOn != null || pending != null) return
        if (rules.smart.enabled && (SmartConnectStatus.phase.value in setOf(
                SmartPhase.Recovering, SmartPhase.Reserve,
            ) || (!snapshot.running && recovery.manages(profile)))
        ) return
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
        if (action == ProfileNetworkAction.RequireProtection) {
            wanted = true
            model.update { it.copy(notice = ProfileNotice.ProtectionRequired) }
            return
        }
        if (action == ProfileNetworkAction.ProtectedSwitch) {
            wanted = true
            if (lastRejected == target.guid) return
            lastRejected = target.guid
            model.update { it.copy(notice = ProfileNotice.Switching) }
            startAttempt(profile, target)
            // The ordered daemon command checks lockdown again before it changes the live connection.
            val sent = requestProfileDaemon(app, AppConfig.MSG_PROFILE_RESTART, target.guid)
            if (!sent) {
                pending = null
                model.update { it.copy(notice = ProfileNotice.ProtectionRequired) }
            }
            return
        }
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
        if (!editorOnly) recovery.stop()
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

private fun readWifiName(context: Context, capabilities: NetworkCapabilities?): String? {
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
    val subscriptions = if (rules == null) MmkvManager.decodeSubscriptions().associate { it.guid to it.subscription.remarks }
        else emptyMap()
    val guids = if (rules == null || (rules.autoSelect && !rules.hasAssignedServers)) MmkvManager.decodeAllServerList() else listOfNotNull(rules.primary) + rules.reserves
    val existing = if (rules != null) MmkvManager.decodeAllServerList().toHashSet() else emptySet()
    guids.distinct().mapNotNull { guid ->
        val profile = MmkvManager.decodeServerConfig(guid) ?: return@mapNotNull null
        if (rules != null && guid !in existing) return@mapNotNull null
        val sub = profile.subscriptionId.orEmpty()
        ProfileServer(guid, profile.remarks, policy.countries[guid] ?: countryFromProfileFlag(profile.remarks),
            sub, relayCatalogNetwork(profile.remarks, policy.networks[guid]), guid in policy.favorites,
            MmkvManager.decodeServerAffiliationInfo(guid)?.pingMeasurements.orEmpty(), subscriptions[sub])
    }.associateBy(ProfileServer::guid)
}
