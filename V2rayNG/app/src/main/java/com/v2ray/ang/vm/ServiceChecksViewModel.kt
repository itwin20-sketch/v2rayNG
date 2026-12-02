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
import com.v2ray.ang.dto.DoctorRequest
import com.v2ray.ang.dto.DoctorServiceRequest
import com.v2ray.ang.handler.InternetService
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.ServiceCheckResult
import com.v2ray.ang.handler.ServiceLayout
import com.v2ray.ang.handler.ServiceLayoutStorage
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CoroutineStart
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class ServiceConnection { Disconnected, Waiting, Unavailable, CustomUnavailable, Ready }

internal data class ServiceChecksState(
    val layout: ServiceLayout? = null,
    val results: Map<String, ServiceCheckResult> = emptyMap(),
    val running: Set<String> = emptySet(),
    val connection: ServiceConnection = ServiceConnection.Disconnected,
)

/** Mobile-only owner for observations and tests, independent of whether the home block is visible. */
internal class ServiceChecksViewModel(
    application: Application,
    private val vpn: MainViewModel,
) : BaseViewModel(application) {
    private val model = MutableStateFlow(ServiceChecksState())
    val state = model.asStateFlow()
    private val layoutLock = Mutex()
    private val pending = linkedSetOf<String>()
    private var checkJob: Job? = null
    private var activeGuid: String? = null

    init {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                ServiceLayoutStorage.decode(MmkvManager.decodeSettingsString(AppConfig.PREF_SERVICE_LAYOUT))
            }
            model.update { it.copy(layout = saved) }
        }
        viewModelScope.launch {
            val connection = vpn.uiState.map { status ->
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
                val probe = vpn.doctorProbe(DoctorRequest.Services, DoctorServiceRequest(session.guid, emptySet()))
                val status = when {
                    probe?.transportAvailable == true -> ServiceConnection.Ready
                    probe?.customConfiguration == true -> ServiceConnection.CustomUnavailable
                    else -> ServiceConnection.Unavailable
                }
                model.update { it.copy(connection = status) }
                if (status == ServiceConnection.Ready) {
                    activeGuid = session.guid
                    val layout = model.map { it.layout }.filterNotNull().first()
                    check(layout.visible)
                }
            }
        }
    }

    fun check(services: List<InternetService>) {
        val guid = activeGuid ?: return
        val ids = services.map(InternetService::id).filterNot(model.value.running::contains)
        if (ids.isEmpty()) return
        pending.addAll(ids)
        model.update { it.copy(running = it.running + ids) }
        if (checkJob?.isActive == true) return
        checkJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                while (pending.isNotEmpty()) {
                    val batch = pending.take(12).toSet()
                    pending.removeAll(batch)
                    val result = vpn.doctorProbe(DoctorRequest.Services, DoctorServiceRequest(guid, batch))
                    if (result?.transportAvailable != true) {
                        activeGuid = null
                        pending.clear()
                        model.update { it.copy(connection = if (result?.customConfiguration == true) {
                            ServiceConnection.CustomUnavailable
                        } else ServiceConnection.Unavailable) }
                        break
                    }
                    model.update { it.copy(results = it.results + result.services, running = it.running - batch) }
                }
            } finally {
                if (checkJob === coroutineContext[Job]) {
                    checkJob = null
                    model.update { it.copy(running = emptySet()) }
                }
            }
        }
        checkJob?.start()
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
        activeGuid = null
        val running = checkJob
        checkJob = null
        running?.cancel()
        pending.clear()
        model.update { it.copy(running = emptySet()) }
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
        private val vpn: MainViewModel,
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            require(modelClass == ServiceChecksViewModel::class.java)
            @Suppress("UNCHECKED_CAST")
            return ServiceChecksViewModel(application, vpn) as T
        }
    }

    private companion object {
        const val SETTLE_MS = 2200L
    }
}
