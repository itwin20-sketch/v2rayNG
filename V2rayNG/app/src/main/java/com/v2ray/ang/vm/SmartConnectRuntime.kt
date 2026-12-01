package com.v2ray.ang.vm

import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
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

internal object SmartConnectStatus {
    private val mutablePhase = MutableStateFlow<SmartPhase?>(null)
    val phase = mutablePhase.asStateFlow()
    fun set(phase: SmartPhase?) { mutablePhase.value = phase }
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
)

internal enum class SmartJournalFailure { Protection, Exhausted, NoNetwork, Cancelled, Launch, Dns, Server, Request }

internal object SmartJournal {
    private val version = MutableStateFlow(0)
    private val storage = Mutex()
    val revision = version.asStateFlow()
    fun refresh() { version.update { it + 1 } }

    suspend fun read(): List<SmartJournalEntry> = withContext(Dispatchers.IO) { readStored() }

    suspend fun append(event: SmartEvent, reason: SmartProbe? = null, from: String? = null, to: String? = null,
        network: ProfileNetwork? = null, profile: ProfileMode? = null,
        mode: ProfileMode? = null, actual: String? = null, verified: Boolean? = null,
        failure: SmartJournalFailure? = null) = withContext(Dispatchers.IO) {
        storage.withLock {
            val entry = SmartJournalEntry(System.currentTimeMillis(), event, reason, from, to, network, profile, mode, actual, verified, failure)
            write { raw -> (listOf(entry) + readStored(raw)).take(60).joinToString("\n") { listOf(it.time, it.event.name, it.reason?.name.orEmpty(), it.from.orEmpty(), it.to.orEmpty(), it.network?.name.orEmpty(), it.profile?.name.orEmpty(), it.mode?.name.orEmpty(), it.actual.orEmpty(), it.verified?.toString().orEmpty(), it.failure?.name.orEmpty()).joinToString("|") } }
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) { storage.withLock { write { "" } } }

    private fun write(update: (String) -> String) {
        if (MmkvManager.updateSmartJournal(update)) {
            version.update { it + 1 }
        } else {
            LogUtil.w(AppConfig.TAG, "Failed to write Smart Connect journal")
        }
    }

    private fun readStored(raw: String = MmkvManager.decodeSettingsString(AppConfig.PREF_SMART_JOURNAL).orEmpty()) = raw
        .lineSequence().take(60).mapNotNull { row ->
            val time = row.substringBefore('|').toLongOrNull() ?: return@mapNotNull null
            val fields = row.split('|')
            val event = SmartEvent.entries.find { it.name == fields.getOrNull(1) } ?: return@mapNotNull null
            val reason = SmartProbe.entries.find { it.name == fields.getOrNull(2) }
            SmartJournalEntry(time, event, reason,
                fields.getOrNull(3)?.takeIf(String::isNotBlank), fields.getOrNull(4)?.takeIf(String::isNotBlank),
                ProfileNetwork.entries.firstOrNull { it.name == fields.getOrNull(5) },
                ProfileMode.entries.firstOrNull { it.name == fields.getOrNull(6) },
                ProfileMode.entries.firstOrNull { it.name == fields.getOrNull(7) },
                fields.getOrNull(8)?.takeIf(String::isNotBlank),
                fields.getOrNull(9)?.toBooleanStrictOrNull(),
                SmartJournalFailure.entries.firstOrNull { it.name == fields.getOrNull(10) })
        }.filter { it.time >= System.currentTimeMillis() - com.v2ray.ang.ui.mobile.doctor.DOCTOR_RETENTION_MS }.toList()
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
}
