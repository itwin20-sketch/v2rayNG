package com.v2ray.ang.vm

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.DoctorProbe
import com.v2ray.ang.dto.DoctorRequest
import com.v2ray.ang.dto.DoctorSample
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.doctor.DOCTOR_RETENTION_MS
import com.v2ray.ang.ui.mobile.doctor.DoctorHistory
import com.v2ray.ang.ui.mobile.doctor.DoctorHistoryEntry
import com.v2ray.ang.ui.mobile.doctor.DoctorObservation
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.ui.mobile.main.MainUiState
import com.v2ray.ang.ui.mobile.main.ProfileServer
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class DoctorLinkProperties(
    val ipv4: Boolean,
    val ipv6: Boolean,
    val defaultIpv4: Boolean,
    val defaultIpv6: Boolean,
    val dnsServers: Int,
    val mtu: Int?,
)

internal data class DoctorSnapshot(
    val at: Long,
    val physical: ProfileLink?,
    val link: DoctorLinkProperties?,
    val probe: DoctorProbe?,
)

internal data class DoctorState(
    val snapshot: DoctorSnapshot? = null,
    val scoreSamples: List<DoctorSample> = emptyList(),
    val scoreOutages: Int = 0,
    val running: DoctorRequest? = null,
    val monitor: Boolean = false,
    val history: List<DoctorHistoryEntry> = emptyList(),
    val journal: List<SmartJournalEntry> = emptyList(),
    val canRepair: Boolean = false,
    val repairResult: Boolean? = null,
    val reserves: List<ProfileServer>? = null,
)

internal class DoctorViewModel(private val app: Application, private val vpn: MainViewModel) : ViewModel() {
    private val model = MutableStateFlow(DoctorState())
    val state = model.asStateFlow()
    private val foreground = MutableStateFlow(false)
    private val physical = MutableStateFlow<ProfileLink?>(null)
    private var test: Job? = null
    private var repairJob: Job? = null
    private var lastAddress: Pair<String?, String?>? = null
    private var manualStop: Int? = null
    private var scoreSession: Triple<String?, Long?, Long?>? = null

    init {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { MmkvManager.decodeSettingsBool(AppConfig.PREF_DOCTOR_MONITOR) }
            refreshHistory()
            model.update { it.copy(monitor = saved) }
        }
        viewModelScope.launch {
            foreground.collectLatest { active ->
                if (active) observeLink(app).collect { physical.value = it }
                else physical.value = null
            }
        }
        viewModelScope.launch {
            combine(state.map { it.monitor }.distinctUntilChanged(), foreground,
                vpn.uiState.map { it.isRunning }.distinctUntilChanged(),
                physical.map { it?.validated == true }.distinctUntilChanged()) { enabled, visible, running, validated ->
                enabled && visible && running && validated
            }.collectLatest { active ->
                val power = ContextCompat.getSystemService(app, PowerManager::class.java)
                while (active && isActive) {
                    if (physical.value?.validated == true) run(DoctorRequest.Monitor)
                    delay(if (power?.isPowerSaveMode == true) 600_000L else 180_000L)
                }
            }
        }
        viewModelScope.launch {
            var connected: Pair<Long, ProfileNetwork>? = null
            var outagePending = false
            vpn.uiState.map { it.isRunning to it.profileManualStop }.distinctUntilChanged().collect { (running, stop) ->
                val previousStop = manualStop
                manualStop = stop
                if (previousStop == null && !running) return@collect
                val now = System.currentTimeMillis()
                val oldSession = connected
                val network = physical.value?.network ?: ProfileNetwork.Other
                if (running && oldSession == null) {
                    connected = SystemClock.elapsedRealtime() to network
                    if (outagePending) append(listOf(DoctorHistoryEntry(now, DoctorObservation.Reconnect, network)))
                    outagePending = false
                } else if (!running && oldSession != null) {
                    connected = null
                    val duration = (SystemClock.elapsedRealtime() - oldSession.first).coerceAtLeast(0)
                    val ended = DoctorHistoryEntry(now, DoctorObservation.Session, oldSession.second, duration)
                    // Count only observed automatic recovery signals as outages. A stop alone has no known cause.
                    outagePending = stop == previousStop && network == oldSession.second &&
                        network in setOf(ProfileNetwork.Wifi, ProfileNetwork.Mobile) && SmartConnectStatus.switching()
                    append(listOfNotNull(ended, DoctorHistoryEntry(now, DoctorObservation.Outage, network).takeIf { outagePending }))
                }
            }
        }
        viewModelScope.launch { SmartJournal.revision.collect { refreshJournal() } }
    }

    fun setForeground(active: Boolean) {
        foreground.value = active
        if (!active && state.value.running == DoctorRequest.Monitor) test?.cancel()
        if (active) viewModelScope.launch { refreshHistory() }
    }

    fun setMonitor(enabled: Boolean) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { MmkvManager.encodeSettings(AppConfig.PREF_DOCTOR_MONITOR, enabled) }
            if (saved) {
                if (!enabled && state.value.running == DoctorRequest.Monitor) test?.cancel()
                model.update { it.copy(monitor = enabled) }
                if (enabled && foreground.value && physical.value?.validated == true) run(DoctorRequest.Monitor)
            } else LogUtil.w(AppConfig.TAG, "Failed to save Doctor monitoring setting")
        }
    }

    fun run(mode: DoctorRequest) {
        if (test?.isActive == true) return
        test = viewModelScope.launch {
            model.update { it.copy(running = mode, repairResult = null) }
            try {
                val session = vpn.uiState.value
                val before = physical.value
                val link = withContext(Dispatchers.IO) { inspectAndroidVpn() }
                val measured = vpn.doctorProbe(mode)
                val latest = vpn.uiState.value
                val sameSession = sameConnection(session, latest) && before?.handle == physical.value?.handle
                val probe = measured.takeIf { sameSession }
                val snapshot = DoctorSnapshot(System.currentTimeMillis(), physical.value,
                    link.takeIf { probe?.tunnel == true }, probe)
                val network = before?.network ?: ProfileNetwork.Other
                val observations = probe?.samples.orEmpty().mapNotNull { sample ->
                    val kind = when {
                        sample.latency != null -> DoctorObservation.Success
                        sample.failure != null -> DoctorObservation.Failure
                        else -> return@mapNotNull null
                    }
                    DoctorHistoryEntry(sample.at, kind, network, sample.latency)
                }.toMutableList()
                probe?.egress?.let { egress ->
                    val previous = lastAddress
                    val difference = previous != null && (
                        (previous.first != null && egress.ipv4 != null && previous.first != egress.ipv4) ||
                            (previous.second != null && egress.ipv6 != null && previous.second != egress.ipv6)
                        )
                    if (difference) observations.add(DoctorHistoryEntry(snapshot.at, DoctorObservation.IpChange, network))
                    lastAddress = (egress.ipv4 ?: previous?.first) to (egress.ipv6 ?: previous?.second)
                }
                if (observations.isNotEmpty()) append(observations)
                val sessionKey = Triple(latest.selectedGuid, latest.connectedAtElapsedMillis, before?.handle)
                val oldSamples = state.value.scoreSamples.takeIf { scoreSession == sessionKey }.orEmpty()
                val window = (oldSamples + probe?.samples.orEmpty()).distinctBy(DoctorSample::at)
                    .filter { it.at in (snapshot.at - 15 * 60_000)..snapshot.at }.takeLast(12)
                scoreSession = sessionKey.takeIf { sameSession && latest.isRunning }
                model.update {
                    val replace = mode != DoctorRequest.Monitor || it.snapshot?.probe?.egress == null
                    it.copy(
                        snapshot = if (replace) snapshot else it.snapshot,
                        canRepair = probe?.lockdown == true,
                        scoreSamples = if (scoreSession == null) emptyList() else window,
                        scoreOutages = it.history.count { event -> event.network == network &&
                            event.type == DoctorObservation.Outage && event.at in
                            (snapshot.at - com.v2ray.ang.dto.PING_HISTORY_WINDOW)..snapshot.at },
                    )
                }
            } finally {
                model.update { it.copy(running = null) }
            }
        }
    }

    fun loadReserves() {
        model.update { it.copy(reserves = null) }
        viewModelScope.launch {
            val link = physical.value
            val selected = vpn.uiState.value.selectedGuid
            val candidates = eligibleRepairServers(link, selected, reserve = true)
            model.update { it.copy(reserves = candidates) }
        }
    }

    fun repair(reserveGuid: String? = null) {
        val snapshot = vpn.uiState.value
        if (repairJob?.isActive == true || snapshot.connectionTransition != null ||
            state.value.running != null || !state.value.canRepair
        ) return
        repairJob = viewModelScope.launch {
            val link = physical.value
            val eligible = eligibleRepairServers(link, snapshot.selectedGuid, reserve = reserveGuid != null)
            val target = eligible.firstOrNull { it.guid == (reserveGuid ?: snapshot.selectedGuid) }
            val accepted = target != null && sameConnection(snapshot, vpn.uiState.value) &&
                link?.handle == physical.value?.handle && !SmartConnectStatus.switching() &&
                requestProfileDaemon(app, AppConfig.MSG_PROFILE_RESTART, target.guid)
            model.update { it.copy(repairResult = accepted) }
        }
    }

    private suspend fun eligibleRepairServers(link: ProfileLink?, selected: String?, reserve: Boolean): List<ProfileServer> {
        if (link == null || !link.validated) return emptyList()
        val preferences = withContext(Dispatchers.IO) {
            ConnectionProfilesStorage.decode(MmkvManager.decodeSettingsString(AppConfig.PREF_CONNECTION_PROFILES))
        }
        val mode = preferences.profile(link.network) ?: return emptyList()
        val rules = preferences.rules(mode)
        val plan = if (reserve) rules.copy(primary = null) else rules.copy(primary = selected, reserves = emptyList())
        return plan.candidates(loadProfileServers(plan)).filter { !reserve || it.guid != selected }
    }

    fun clearHistory() {
        viewModelScope.launch {
            if (DoctorHistory.clear()) {
                lastAddress = null
                model.update { it.copy(history = emptyList()) }
            }
        }
    }

    fun clearJournal() { viewModelScope.launch { SmartJournal.clear() } }

    private suspend fun append(entries: List<DoctorHistoryEntry>) {
        val all = DoctorHistory.update(entries)
        model.update { it.copy(history = all) }
    }

    private suspend fun refreshHistory() {
        val saved = DoctorHistory.read()
        model.update { it.copy(history = saved) }
    }

    private suspend fun refreshJournal() {
        val saved = SmartJournal.read().filter { it.time >= System.currentTimeMillis() - DOCTOR_RETENTION_MS }
        model.update { it.copy(journal = saved) }
    }

    private fun inspectAndroidVpn(): DoctorLinkProperties? {
        val cm = ContextCompat.getSystemService(app, ConnectivityManager::class.java) ?: return null
        val network = cm.activeNetwork ?: return null
        if (cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) != true) return null
        val link = cm.getLinkProperties(network) ?: return null
        return DoctorLinkProperties(
            link.linkAddresses.any { it.address is java.net.Inet4Address },
            link.linkAddresses.any { it.address is java.net.Inet6Address },
            link.routes.any { it.isDefaultRoute && it.destination.address is java.net.Inet4Address },
            link.routes.any { it.isDefaultRoute && it.destination.address is java.net.Inet6Address },
            link.dnsServers.size,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) link.mtu.takeIf { it > 0 } else null,
        )
    }

    class Factory(private val app: Application, private val vpn: MainViewModel) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            require(modelClass == DoctorViewModel::class.java)
            @Suppress("UNCHECKED_CAST")
            return DoctorViewModel(app, vpn) as T
        }
    }
}

private fun sameConnection(a: MainUiState, b: MainUiState) = a.isRunning == b.isRunning &&
    a.selectedGuid == b.selectedGuid && a.connectedAtElapsedMillis == b.connectedAtElapsedMillis &&
    a.profileManualStop == b.profileManualStop && b.connectionTransition == null
