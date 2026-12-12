package com.v2ray.ang.vm

import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.service.PhysicalChoice
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.SmartEvent
import com.v2ray.ang.ui.mobile.main.SmartPhase
import com.v2ray.ang.ui.mobile.main.SmartProbe
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class SmartStatusUpdate(
    val phase: String?,
    val session: com.v2ray.ang.dto.VpnSession?,
    val verified: Boolean?,
) : java.io.Serializable {
    fun verificationFor(guid: String?, startedAt: Long?): Boolean? =
        verified.takeIf { session != null && session.serverGuid == guid && session.startedAtElapsedMillis == startedAt }
}

internal object SmartConnectStatus {
    private val mutablePhase = MutableStateFlow<SmartPhase?>(null)
    val phase = mutablePhase.asStateFlow()
    private val mutableUpdate = MutableStateFlow<SmartStatusUpdate?>(null)
    val update = mutableUpdate.asStateFlow()
    fun set(phase: SmartPhase?, update: SmartStatusUpdate? = null) {
        mutableUpdate.value = update
        mutablePhase.value = phase
    }
    fun cancel() {
        set(null)
    }
    fun switching(): Boolean = phase.value in setOf(SmartPhase.Recovering, SmartPhase.CheckingPrimary, SmartPhase.Reserve)
}

internal data class SmartJournalEntry(
    val time: Long, val event: SmartEvent, val reason: SmartProbe? = null,
    val from: String? = null, val to: String? = null,
    val network: ProfileNetwork? = null, val profile: ProfileMode? = null,
    val mode: ProfileMode? = null, val actual: String? = null,
    val verified: Boolean? = null, val failure: SmartJournalFailure? = null,
    val previousNetwork: ProfileNetwork? = null, val observedNetwork: ProfileNetwork? = null,
    val validated: Boolean? = null, val durationMs: Long? = null, val audit: SmartSwitchAudit? = null,
    val networkChoice: PhysicalChoice? = null,
    val firstDiagnostic: SmartProbeDiagnostic? = null,
    val secondDiagnostic: SmartProbeDiagnostic? = null,
    val previousMode: ProfileMode? = null,
)

internal enum class SmartProbeStage {
    Available, RouteNotProven, CoreNotReady, LocalProxy, ProxyAuthentication, ProxyRejected,
    Redirect, Dns, Tcp, Tls, Timeout, Http, Transport,
}

internal data class SmartProbeDiagnostic(val stage: SmartProbeStage, val durationMs: Long?)

internal data class SmartSwitchAudit(
    val protectedMode: Boolean?, val alwaysOn: Boolean?, val lockdown: Boolean?, val allowed: Boolean?,
    val savedProtectedMode: Boolean? = null,
)

internal enum class SmartJournalFailure {
    Protection, Exhausted, NoNetwork, Cancelled, Launch, Dns, Server, Request,
    ProbeListener, ProbeOutbound, ProbeRoute, ProbeInconclusive,
    Paused, ManualStop, Superseded, Stopping, MissingTunnel, ManualRestart, NoEligibleServer, TrustedWifi, SettingsChanged,
}

internal object SmartJournal {
    internal const val MAX_ENTRIES = 512
    private const val RETENTION_MS = 14 * 24 * 60 * 60 * 1000L
    private val version = MutableStateFlow(0)
    private val storage = Mutex()
    val revision = version.asStateFlow()
    fun refresh() { version.update { it + 1 } }

    suspend fun read(limit: Int = MAX_ENTRIES): List<SmartJournalEntry> = withContext(Dispatchers.IO) { readStored(limit) }

    suspend fun append(entry: SmartJournalEntry) = withContext(Dispatchers.IO) {
        storage.withLock {
            write { raw ->
                val now = System.currentTimeMillis()
                (sequenceOf(encodeEntry(entry)) + retainedRows(raw, now)).take(MAX_ENTRIES).joinToString("\n")
            }
        }
    }

    internal fun encodeEntry(entry: SmartJournalEntry): String = with(entry) {
        listOf(time, event.name, reason?.name, from, to, network?.name, profile?.name, mode?.name,
            actual, verified, failure?.name, previousNetwork?.name, observedNetwork?.name, validated, durationMs, audit?.protectedMode, audit?.alwaysOn, audit?.lockdown, audit?.allowed, audit?.savedProtectedMode, networkChoice?.name,
            firstDiagnostic?.stage?.name, firstDiagnostic?.durationMs,
            secondDiagnostic?.stage?.name, secondDiagnostic?.durationMs, previousMode?.name)
            .joinToString("|") { it?.toString().orEmpty() }
    }

    internal fun decodeEntry(row: String): SmartJournalEntry? {
        val fields = row.split('|')
        val time = fields[0].toLongOrNull() ?: return null
        val event = SmartEvent.entries.find { it.name == fields.getOrNull(1) } ?: return null
        fun network(index: Int) = ProfileNetwork.entries.firstOrNull { it.name == fields.getOrNull(index) }
        fun diagnostic(index: Int): SmartProbeDiagnostic? {
            val stage = SmartProbeStage.entries.firstOrNull { it.name == fields.getOrNull(index) } ?: return null
            return SmartProbeDiagnostic(stage, fields.getOrNull(index + 1)?.toLongOrNull()?.takeIf { it >= 0 })
        }
        return SmartJournalEntry(time, event, SmartProbe.entries.find { it.name == fields.getOrNull(2) },
            fields.getOrNull(3)?.takeIf(String::isNotBlank), fields.getOrNull(4)?.takeIf(String::isNotBlank),
            network(5), ProfileMode.entries.firstOrNull { it.name == fields.getOrNull(6) },
            ProfileMode.entries.firstOrNull { it.name == fields.getOrNull(7) },
            fields.getOrNull(8)?.takeIf(String::isNotBlank), fields.getOrNull(9)?.toBooleanStrictOrNull(),
            SmartJournalFailure.entries.firstOrNull { it.name == fields.getOrNull(10) }, network(11), network(12),
            fields.getOrNull(13)?.toBooleanStrictOrNull(), fields.getOrNull(14)?.toLongOrNull(),
            SmartSwitchAudit(fields.getOrNull(15)?.toBooleanStrictOrNull(), fields.getOrNull(16)?.toBooleanStrictOrNull(),
                fields.getOrNull(17)?.toBooleanStrictOrNull(), fields.getOrNull(18)?.toBooleanStrictOrNull(),
                fields.getOrNull(19)?.toBooleanStrictOrNull()).takeIf {
                it.protectedMode != null || it.savedProtectedMode != null
            }, PhysicalChoice.entries.firstOrNull { it.name == fields.getOrNull(20) },
            diagnostic(21), diagnostic(23), ProfileMode.entries.firstOrNull { it.name == fields.getOrNull(25) })
    }

    suspend fun clear() = withContext(Dispatchers.IO) { storage.withLock { write { "" } } }

    private fun write(update: (String) -> String) {
        if (MmkvManager.updateSmartJournal(update)) {
            version.update { it + 1 }
        } else {
            LogUtil.w(AppConfig.TAG, "Failed to write Smart Connect journal")
        }
    }

    private fun retainedRows(raw: String, now: Long) = raw.lineSequence().filter {
        it.substringBefore('|').toLongOrNull()?.let { time -> time >= now - RETENTION_MS } == true
    }

    internal fun decodeStored(raw: String, now: Long, limit: Int = MAX_ENTRIES): List<SmartJournalEntry> =
        retainedRows(raw, now).mapNotNull(::decodeEntry).take(limit.coerceIn(0, MAX_ENTRIES)).toList()

    private fun readStored(limit: Int) = decodeStored(
        MmkvManager.decodeSettingsString(AppConfig.PREF_SMART_JOURNAL).orEmpty(), System.currentTimeMillis(), limit,
    )
}

internal fun SmartJournalEntry.checkStatusLabel(): Int? = when {
    verified == true || (event == SmartEvent.Recovered && failure == null) -> R.string.relay_journal_verified
    verified == false -> R.string.relay_journal_check_failed
    (failure == null || failure in setOf(SmartJournalFailure.ProbeListener, SmartJournalFailure.ProbeOutbound,
        SmartJournalFailure.ProbeRoute, SmartJournalFailure.ProbeInconclusive)) &&
        actual != null && actual == to && when (event) {
        SmartEvent.SwitchedWifi, SmartEvent.SwitchedMobile, SmartEvent.ReserveConnected, SmartEvent.StartedUnverified -> true
        else -> false
    } -> R.string.relay_journal_unverified
    reason != null && event in setOf(SmartEvent.Attempt, SmartEvent.Reserve, SmartEvent.CheckingPrimary) ->
        R.string.smart_recovering
    else -> null
}

internal fun SmartEvent.label(): Int = when (this) {
    SmartEvent.Outage -> R.string.smart_event_outage
    SmartEvent.Recovered -> R.string.smart_event_recovered
    SmartEvent.Reserve -> R.string.smart_event_reserve
    SmartEvent.Protection -> R.string.profile_protection_required
    SmartEvent.Exhausted -> R.string.smart_event_exhausted
    SmartEvent.NoNetwork -> R.string.smart_no_internet
    SmartEvent.Handover -> R.string.relay_sc_handover
    SmartEvent.Restored -> R.string.smart_event_recovered
    SmartEvent.RetryFailed -> R.string.relay_sc_failed
    SmartEvent.Attempt -> R.string.dock_reconnecting
    SmartEvent.StartedUnverified -> R.string.relay_ping_unknown
    SmartEvent.CheckingPrimary -> R.string.relay_sc_check_primary
    SmartEvent.SwitchedWifi -> R.string.relay_sc_switched_wifi
    SmartEvent.SwitchedMobile -> R.string.relay_sc_switched_mobile
    SmartEvent.ReserveConnected -> R.string.smart_event_reserve
    SmartEvent.NetworkAvailable -> R.string.relay_journal_network_available
    SmartEvent.NetworkLost -> R.string.relay_journal_network_lost
    SmartEvent.NetworkCapabilities -> R.string.relay_journal_network_capabilities
    SmartEvent.NetworkMonitorFailed -> R.string.relay_journal_monitor_failed
    SmartEvent.SettingsReceived -> R.string.relay_journal_settings_received
    SmartEvent.ModeSaved -> R.string.relay_journal_mode_saved
    SmartEvent.SettingsApplied -> R.string.relay_journal_settings_applied
    SmartEvent.NetworkLosing -> R.string.relay_network_losing
    SmartEvent.NetworkChoice -> R.string.relay_network_choice
    SmartEvent.WifiHealthUnknown -> R.string.relay_network_probe_unknown
}

internal fun PhysicalChoice.label(): Int = when (this) {
    PhysicalChoice.NoNetwork -> R.string.smart_no_internet
    PhysicalChoice.PreferredWifi -> R.string.relay_network_preferred_wifi
    PhysicalChoice.PhysicalLoss -> R.string.relay_network_physical_loss
    PhysicalChoice.HoldingWifi -> R.string.relay_network_holding_wifi
    PhysicalChoice.WaitingMobile -> R.string.relay_network_waiting_mobile
    PhysicalChoice.WaitingWifiRecovery -> R.string.relay_network_wifi_recovery
    PhysicalChoice.StabilizingWifi -> R.string.relay_network_stabilizing_wifi
    PhysicalChoice.ConfirmedWifiFailure -> R.string.relay_network_wifi_failed
    PhysicalChoice.StableWifiReturn -> R.string.relay_network_wifi_return
    PhysicalChoice.WifiRejected -> R.string.relay_journal_wifi_rejected
    PhysicalChoice.WifiLosing -> R.string.relay_journal_wifi_losing
    PhysicalChoice.WifiUnvalidated -> R.string.relay_journal_wifi_unvalidated
    PhysicalChoice.WifiWeak -> R.string.relay_journal_wifi_weak
    PhysicalChoice.WifiSuspended -> R.string.relay_journal_wifi_suspended
    PhysicalChoice.ForcedMobile -> R.string.relay_journal_forced_mobile
    PhysicalChoice.AndroidDefaultsToMobile -> R.string.relay_network_android_mobile
}
