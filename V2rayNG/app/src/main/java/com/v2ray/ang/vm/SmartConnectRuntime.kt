package com.v2ray.ang.vm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.service.VpnPause
import com.v2ray.ang.ui.mobile.main.SmartProbe
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileRules
import com.v2ray.ang.ui.mobile.main.RecoveryAction
import com.v2ray.ang.ui.mobile.main.RecoveryBudget
import com.v2ray.ang.ui.mobile.main.SmartEvent
import com.v2ray.ang.ui.mobile.main.SmartPhase
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal object SmartConnectStatus {
    private val mutablePhase = MutableStateFlow<SmartPhase?>(null)
    val phase = mutablePhase.asStateFlow()
    private val cancelled = MutableStateFlow(0)
    val cancellations = cancelled.asStateFlow()
    fun set(phase: SmartPhase?) { mutablePhase.value = phase }
    fun cancel() {
        cancelled.value++
        set(null)
    }
    fun switching(): Boolean = phase.value == SmartPhase.Recovering || phase.value == SmartPhase.Reserve
}

internal data class SmartJournalEntry(
    val time: Long, val event: SmartEvent, val reason: SmartProbe? = null,
    val from: String? = null, val to: String? = null,
)

internal object SmartJournal {
    private val version = MutableStateFlow(0)
    private val storage = Mutex()
    val revision = version.asStateFlow()

    suspend fun read(): List<SmartJournalEntry> = withContext(Dispatchers.IO) { readStored() }

    suspend fun append(event: SmartEvent, reason: SmartProbe? = null, from: String? = null, to: String? = null) = withContext(Dispatchers.IO) {
        storage.withLock {
            val entry = SmartJournalEntry(System.currentTimeMillis(), event, reason, from, to)
            write((listOf(entry) + readStored()).take(60).joinToString("\n") { listOf(it.time, it.event.name, it.reason?.name.orEmpty(), it.from.orEmpty(), it.to.orEmpty()).joinToString("|") })
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) { storage.withLock { write("") } }

    private fun write(encoded: String) {
        if (MmkvManager.encodeSettings(AppConfig.PREF_SMART_JOURNAL, encoded)) {
            version.update { it + 1 }
        } else {
            LogUtil.w(AppConfig.TAG, "Failed to write Smart Connect journal")
        }
    }

    private fun readStored() = MmkvManager.decodeSettingsString(AppConfig.PREF_SMART_JOURNAL).orEmpty()
        .lineSequence().take(60).mapNotNull { row ->
            val time = row.substringBefore('|').toLongOrNull() ?: return@mapNotNull null
            val fields = row.split('|')
            val event = SmartEvent.entries.find { it.name == fields.getOrNull(1) } ?: return@mapNotNull null
            val reason = SmartProbe.entries.find { it.name == fields.getOrNull(2) }
            SmartJournalEntry(time, event, reason,
                fields.getOrNull(3)?.takeIf(String::isNotBlank), fields.getOrNull(4)?.takeIf(String::isNotBlank))
        }.filter { it.time >= System.currentTimeMillis() - com.v2ray.ang.ui.mobile.doctor.DOCTOR_RETENTION_MS }.toList()
}

/** Recovery scheduling belongs to the mobile task. Probes and guarded switching belong to the daemon. */
internal class SmartConnectRuntime(
    private val app: Context,
    private val vpn: MainViewModel,
    private val eligible: suspend (ProfileRules, ProfileNetwork) -> List<String>,
    private val protectionConfirmed: suspend () -> Boolean,
    private val restart: suspend (String) -> Boolean,
) {
    private val budgets = mutableMapOf<ProfileMode, RecoveryBudget>()
    private val armed = mutableSetOf<ProfileMode>()
    private var lastNetwork: Long? = null
    private var blocked = false
    private var manualStop = 0
    private var lastEvent: SmartEvent? = null

    fun manages(profile: ProfileMode): Boolean = profile in armed || blocked

    fun tracksRunningVpn(): Boolean = armed.isNotEmpty()

    suspend fun offline() {
        budgets.values.forEach(RecoveryBudget::offline)
        SmartConnectStatus.set(SmartPhase.NoInternet)
        record(SmartEvent.NoNetwork, notify = false)
    }

    fun explicitStart() { blocked = false }

    fun stop() {
        budgets.values.forEach(RecoveryBudget::stop)
        budgets.clear()
        armed.clear()
        blocked = true
        SmartConnectStatus.set(null)
        lastEvent = null
    }

    suspend fun run(profile: ProfileMode, rules: ProfileRules, link: ProfileLink) {
        val options = rules.smart
        val initial = vpn.uiState.value
        if (initial.profileManualStop != manualStop) {
            manualStop = initial.profileManualStop
            stop()
        }
        if (!options.enabled) {
            armed.remove(profile)
            budgets.remove(profile)
            SmartConnectStatus.set(null)
            return
        }
        if (blocked) {
            vpn.uiState.first { !it.isRunning }
            vpn.uiState.first { it.isRunning }
            blocked = false
        }
        if (profile !in armed) {
            vpn.uiState.first { it.isRunning }
            armed.add(profile)
        }
        val budget = budgets.getOrPut(profile, ::RecoveryBudget)
        if (lastNetwork != null && lastNetwork != link.handle) {
            budgets.values.forEach(RecoveryBudget::changedNetwork)
            SmartJournal.append(SmartEvent.Handover)
        }
        lastNetwork = link.handle

        if (!link.validated) {
            offline()
            return
        }
        val power = ContextCompat.getSystemService(app, PowerManager::class.java)
        var daemonMisses = 0
        while (!blocked) {
            if (withContext(Dispatchers.IO) { LauncherManager.automationHeld() || VpnPause.current() != null }) return
            val snapshot = vpn.uiState.value
            if (snapshot.profileManualStop != manualStop) {
                manualStop = snapshot.profileManualStop
                stop()
                return
            }
            if (snapshot.connectionTransition != null) {
                delay(1_000)
                continue
            }
            val probe = if (snapshot.isRunning) vpn.smartHealth() else if (protectionConfirmed()) SmartProbe.Server else null
            if (!snapshot.isRunning && probe == null) {
                // A fully stopped daemon cannot confirm lockdown. Android Always-on owns that restart.
                daemonMisses++
                val expired = daemonMisses > options.normalized().maxAttempts
                SmartConnectStatus.set(if (expired) SmartPhase.Error else SmartPhase.Recovering)
                record(if (expired) SmartEvent.Exhausted else SmartEvent.Outage, notify = !expired)
                delay(if (expired) options.intervalMillis(power?.isPowerSaveMode == true) else 5_000)
                continue
            }
            daemonMisses = 0
            when (probe) {
                null -> Unit // A missing or unverified probe provides no evidence about connectivity.
                SmartProbe.Healthy -> {
                    if (budget.healthy()) record(SmartEvent.Recovered, notify = true)
                    SmartConnectStatus.set(null)
                }
                SmartProbe.Dns, SmartProbe.Server, SmartProbe.Request -> {
                    val candidates = eligible(rules, link.network)
                    val authorized = protectionConfirmed()
                    when (val action = budget.unavailable(true, authorized, snapshot.selectedGuid, candidates, options, probe)) {
                        RecoveryAction.Offline -> SmartConnectStatus.set(SmartPhase.NoInternet)
                        RecoveryAction.Observe -> {
                            SmartConnectStatus.set(SmartPhase.Unstable)
                            record(SmartEvent.Outage, notify = true)
                            delay(if (power?.isPowerSaveMode == true) 5_000 else 2_000)
                            continue
                        }
                        RecoveryAction.ProtectionRequired -> {
                            SmartConnectStatus.set(SmartPhase.Error)
                            record(SmartEvent.Protection, notify = false)
                        }
                        RecoveryAction.Exhausted -> {
                            SmartConnectStatus.set(SmartPhase.Error)
                            record(SmartEvent.Exhausted, notify = false)
                        }
                        is RecoveryAction.Retry -> {
                            val reserve = action.guid != snapshot.selectedGuid
                            SmartConnectStatus.set(if (reserve) SmartPhase.Reserve else SmartPhase.Recovering)
                            record(SmartEvent.Outage, notify = true)
                            delay(action.waitMillis)
                            if (blocked || vpn.uiState.value.profileManualStop != manualStop) continue
                            if (withContext(Dispatchers.IO) { LauncherManager.automationHeld() || VpnPause.current() != null }) return
                            budget.attempted(action.guid)
                            val accepted = restart(action.guid)
                            if (accepted) {
                                val restart = withTimeoutOrNull(24_000) {
                                    vpn.uiState.first {
                                        (it.isRunning && it.selectedGuid == action.guid &&
                                            it.connectedAtElapsedMillis != snapshot.connectedAtElapsedMillis) ||
                                            it.connectionError || it.profileManualStop != manualStop
                                    }
                                }
                                val restored = restart?.isRunning == true && !restart.connectionError &&
                                    restart.selectedGuid == action.guid && restart.profileManualStop == manualStop
                                SmartJournal.append(if (restored) SmartEvent.Restored else SmartEvent.RetryFailed,
                                    probe, snapshot.selectedGuid, action.guid)
                                if (reserve && restart?.isRunning == true && !restart.connectionError &&
                                    restart.profileManualStop == manualStop) {
                                    record(SmartEvent.Reserve, notify = true)
                                }
                            } else {
                                SmartJournal.append(SmartEvent.RetryFailed, probe, snapshot.selectedGuid, action.guid)
                                SmartConnectStatus.set(SmartPhase.Error)
                                record(SmartEvent.Protection, notify = false)
                            }
                            continue
                        }
                    }
                }
            }
            delay(options.intervalMillis(power?.isPowerSaveMode == true))
        }
    }

    private suspend fun record(event: SmartEvent, notify: Boolean) {
        if (lastEvent == event) return
        lastEvent = event
        SmartJournal.append(event)
        if (!notify) return
        val messages = NotificationManagerCompat.from(app)
        if (!messages.areNotificationsEnabled()) return
        val system = ContextCompat.getSystemService(app, NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            system.createNotificationChannel(NotificationChannel(
                CHANNEL, app.getString(R.string.smart_title), NotificationManager.IMPORTANCE_LOW,
            ))
        }
        try {
            messages.notify(NOTIFICATION_ID, NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_relay_status)
                .setContentTitle(app.getString(R.string.smart_title))
                .setContentText(app.getString(event.label()))
                .setOnlyAlertOnce(false)
                .setAutoCancel(true)
                .build())
        } catch (error: SecurityException) {
            LogUtil.w(AppConfig.TAG, "Smart Connect notification permission unavailable", error)
        }
    }

    private companion object {
        const val CHANNEL = "smart_connection_events"
        const val NOTIFICATION_ID = 626
    }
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
}
