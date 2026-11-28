package com.v2ray.ang.vm

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.handler.InternetService
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.ServiceAvailability
import com.v2ray.ang.handler.ServiceCheckResult
import com.v2ray.ang.handler.ServiceCheckTransport
import com.v2ray.ang.handler.ServiceIssue
import com.v2ray.ang.handler.ServiceLayout
import com.v2ray.ang.handler.ServiceLayoutStorage
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.mobile.main.MainUiState
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import kotlin.coroutines.cancellation.CancellationException

internal enum class ServiceConnection { Disconnected, Waiting, Unavailable, Ready }

internal data class ServiceChecksState(
    val layout: ServiceLayout? = null,
    val results: Map<String, ServiceCheckResult> = emptyMap(),
    val running: Set<String> = emptySet(),
    val connection: ServiceConnection = ServiceConnection.Disconnected,
)

/** Mobile-only owner for observations and tests, independent of whether the home block is visible. */
internal class ServiceChecksViewModel(
    application: Application,
    vpnState: StateFlow<MainUiState>,
) : BaseViewModel(application) {
    private val model = MutableStateFlow(ServiceChecksState())
    val state = model.asStateFlow()
    private val layoutLock = Mutex()
    private val workers = Semaphore(3)
    private val checks = mutableMapOf<String, Job>()
    private var transport: ServiceCheckTransport? = null

    init {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                ServiceLayoutStorage.decode(MmkvManager.decodeSettingsString(AppConfig.PREF_SERVICE_LAYOUT))
            }
            model.update { it.copy(layout = saved) }
        }
        viewModelScope.launch {
            val connection = vpnState.map { status ->
                if (status.isRunning && status.connectionTransition == null && !status.connectionError) {
                    status.selectedGuid?.let { Session(it, status.connectedAtElapsedMillis) }
                } else null
            }.distinctUntilChanged()
            var previous: Session? = null
            combine(connection, networkChanges(application)) { session, _ -> session }.collectLatest { session ->
                stopChecks()
                val changed = session != null && session != previous
                previous = session
                model.update {
                    it.copy(
                        connection = if (session == null) ServiceConnection.Disconnected else ServiceConnection.Waiting,
                        results = if (changed) emptyMap() else it.results,
                    )
                }
                if (session == null) return@collectLatest
                delay(SETTLE_MS)
                val next = withContext(Dispatchers.IO) { buildTransport(session.guid) }
                transport = next
                model.update {
                    it.copy(connection = if (next == null) ServiceConnection.Unavailable else ServiceConnection.Ready)
                }
                if (next != null) {
                    val layout = state.map(ServiceChecksState::layout).filterNotNull().first()
                    check(layout.visible)
                }
            }
        }
    }

    fun check(services: List<InternetService>) {
        val client = transport ?: return
        for (item in services) {
            if (item.id in checks) continue
            model.update { it.copy(running = it.running + item.id) }
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                try {
                    val result = workers.withPermit { client.check(item) }
                    if (transport === client) model.update { it.copy(results = it.results + (item.id to result)) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // Exception messages may contain a private site URL. Log only the stable ID and type.
                    LogUtil.w(AppConfig.TAG, "Service check error ${item.id}: ${error.javaClass.simpleName}")
                    if (transport === client) model.update {
                        val failure = ServiceCheckResult(ServiceAvailability.Unavailable, System.currentTimeMillis(),
                            issue = ServiceIssue.Transport)
                        it.copy(results = it.results + (item.id to failure))
                    }
                } finally {
                    if (transport === client) {
                        checks.remove(item.id)
                        model.update { it.copy(running = it.running - item.id) }
                    }
                }
            }.also { job ->
                checks[item.id] = job
                job.start()
            }
        }
    }

    suspend fun save(layout: ServiceLayout): Boolean {
        val settings = layout.normalized()
        val saved = layoutLock.withLock {
            val didSave = withContext(Dispatchers.IO) {
                MmkvManager.encodeSettings(AppConfig.PREF_SERVICE_LAYOUT, ServiceLayoutStorage.encode(settings))
            }
            if (didSave) model.update {
                val ids = settings.order.toSet()
                it.copy(layout = settings, results = it.results.filterKeys(ids::contains))
            }
            didSave
        }
        if (!saved) {
            LogUtil.w(AppConfig.TAG, "Failed to save service layout")
            toastError(R.string.glass_home_save_error)
        }
        return saved
    }

    private fun stopChecks() {
        transport = null
        checks.values.forEach(Job::cancel)
        checks.clear()
        model.update { it.copy(running = emptySet()) }
    }

    private fun buildTransport(guid: String): ServiceCheckTransport? {
        if (!SettingsManager.isVpnMode() || MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_SOCKS_PORT)) return null
        val profile = MmkvManager.decodeServerConfig(guid) ?: return null
        if (profile.configType == EConfigType.CUSTOM) return null
        if (!MmkvManager.decodeSettingsBool(AppConfig.PREF_ENABLE_LOCAL_PROXY, true) &&
            !SettingsManager.isUsingHevTun() && !MmkvManager.decodeSettingsBool(AppConfig.PREF_ROOT_LAN_SHARING)
        ) return null
        val port = SettingsManager.getHttpPort()
        if (port !in 1..65535) return null
        val user = SettingsManager.getSocksUsername()
        val password = SettingsManager.getSocksPassword()
        val auth = if (Utils.isXray() && user != null && password != null) Credentials.basic(user, password) else null
        return ServiceCheckTransport(port, auth)
    }

    private data class Session(val guid: String, val startedAt: Long?)

    private fun networkChanges(application: Application) = callbackFlow {
        trySend(Unit)
        val manager = ContextCompat.getSystemService(application, ConnectivityManager::class.java)
        if (manager == null) {
            close()
            return@callbackFlow
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        fun observer() = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(Unit) }
            override fun onLost(network: Network) { trySend(Unit) }
        }
        val defaultObserver = observer()
        val upstreamObserver = observer()
        val registered = mutableListOf<ConnectivityManager.NetworkCallback>()
        runCatching { manager.registerDefaultNetworkCallback(defaultObserver) }
            .onSuccess { registered.add(defaultObserver) }
            .onFailure { LogUtil.w(AppConfig.TAG, "Failed to observe the default network for service checks", it) }
        // Some Android builds report the VPN interface as default throughout a handover.
        runCatching { manager.registerNetworkCallback(request, upstreamObserver) }
            .onSuccess { registered.add(upstreamObserver) }
            .onFailure { LogUtil.w(AppConfig.TAG, "Failed to observe upstream networks for service checks", it) }
        awaitClose {
            registered.forEach { callback ->
                runCatching { manager.unregisterNetworkCallback(callback) }
                    .onFailure { LogUtil.w(AppConfig.TAG, "Failed to unregister service checks network observer", it) }
            }
        }
    }

    class Factory(
        private val application: Application,
        private val vpnState: StateFlow<MainUiState>,
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            require(modelClass == ServiceChecksViewModel::class.java)
            @Suppress("UNCHECKED_CAST")
            return ServiceChecksViewModel(application, vpnState) as T
        }
    }

    private companion object {
        const val SETTLE_MS = 2200L
    }
}
