package com.v2ray.ang.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import android.os.PowerManager
import android.os.SystemClock
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.helper.NotificationHelper
import com.v2ray.ang.ui.mobile.main.ConnectionProfiles
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.ProfileRules
import com.v2ray.ang.ui.mobile.main.ProfileServer
import com.v2ray.ang.ui.mobile.main.SmartEvent
import com.v2ray.ang.ui.mobile.main.SmartPhase
import com.v2ray.ang.ui.mobile.main.SmartProbe
import com.v2ray.ang.ui.mobile.main.TrustedWifiAction
import com.v2ray.ang.vm.ProfileLink
import com.v2ray.ang.vm.SmartJournal
import com.v2ray.ang.vm.SmartJournalEntry
import com.v2ray.ang.vm.SmartJournalFailure
import com.v2ray.ang.vm.SmartSwitchAudit
import com.v2ray.ang.vm.loadProfileServers
import com.v2ray.ang.vm.label
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal sealed interface SmartSwitchResult {
    data object Started : SmartSwitchResult
    data object Failed : SmartSwitchResult
    data class Blocked(val reason: SmartJournalFailure) : SmartSwitchResult
}

internal data class VpnProtection(val alwaysOn: Boolean?, val lockdown: Boolean?) {
    fun permits(requireLockdown: Boolean) = !requireLockdown || lockdown == true
}

internal fun smartSwitchBlock(
    held: Boolean, paused: Boolean, requireLockdown: Boolean, protection: VpnProtection,
    current: Boolean, stopping: Boolean = false, hasTunnel: Boolean = true, restarting: Boolean = false, savedProtectionMode: Boolean = requireLockdown,
    expectedMode: ProfileMode? = null, savedMode: ProfileMode? = expectedMode,
): SmartJournalFailure? = when {
    paused -> SmartJournalFailure.Paused
    held -> SmartJournalFailure.ManualStop
    savedProtectionMode != requireLockdown || savedMode != expectedMode -> SmartJournalFailure.SettingsChanged
    !current -> SmartJournalFailure.Superseded
    stopping -> SmartJournalFailure.Stopping
    !hasTunnel -> SmartJournalFailure.MissingTunnel
    restarting -> SmartJournalFailure.ManualRestart
    !protection.permits(requireLockdown) -> SmartJournalFailure.Protection
    else -> null
}

internal fun exhaustedRecoveryDelay(round: Int): Long = (120_000L shl round.coerceIn(0, 3)).coerceAtMost(900_000L)

private enum class AttemptOutcome { Connected, Exhausted, Deferred }

internal interface SmartConnectPlatform {
    fun settings(): ConnectionProfiles
    suspend fun servers(rules: ProfileRules): Map<String, ProfileServer>
    fun stopToken(): String
    fun held(): Boolean
    fun paused(): Boolean
    fun powerSave(): Boolean
    fun elapsed(): Long
    suspend fun wait(millis: Long)
    fun pinCountry(profile: ProfileMode, rules: ProfileRules, country: String): Boolean
    suspend fun record(entry: SmartJournalEntry)
    fun publish(phase: SmartPhase?, verified: Boolean? = null)
    fun replayStatus(phase: SmartPhase?) = publish(phase)
    fun showHealthy(phase: SmartPhase?) = Unit
    fun notify(event: SmartEvent)
    fun trace(message: String)
}

internal class AndroidSmartConnectPlatform(
    private val context: Context,
    private val session: () -> com.v2ray.ang.dto.VpnSession?,
) : SmartConnectPlatform {
    override fun settings() = ConnectionProfilesStorage.decode(MmkvManager.decodeSettingsString(AppConfig.PREF_CONNECTION_PROFILES))
    override suspend fun servers(rules: ProfileRules) = loadProfileServers(rules)
    override fun stopToken() = LauncherManager.manualStopToken()
    override fun held() = LauncherManager.automationHeld()
    override fun paused() = VpnPause.current() != null
    override fun powerSave() = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    override fun elapsed() = SystemClock.elapsedRealtime()
    override suspend fun wait(millis: Long) = delay(millis)
    override fun pinCountry(profile: ProfileMode, rules: ProfileRules, country: String): Boolean {
        val pinned = rules.copy(lastCountry = country)
        val saved = MmkvManager.updateConnectionProfiles { raw ->
            val latest = ConnectionProfilesStorage.decode(raw)
            if (latest.rules(profile) == rules) ConnectionProfilesStorage.encode(latest.edit(profile, pinned))
            else raw ?: ConnectionProfilesStorage.encode(latest)
        }
        return saved != null && ConnectionProfilesStorage.decode(saved).rules(profile) == pinned
    }
    override suspend fun record(entry: SmartJournalEntry) = SmartJournal.append(entry)
    @Volatile private var lastStatus: com.v2ray.ang.vm.SmartStatusUpdate? = null

    override fun publish(phase: SmartPhase?, verified: Boolean?) {
        val status = com.v2ray.ang.vm.SmartStatusUpdate(phase?.name, session(), verified)
        lastStatus = status
        MessageHelper.sendMsg2UI(context, AppConfig.MSG_SMART_CONNECT_STATE, status)
    }

    override fun showHealthy(phase: SmartPhase?) {
        val active = session() ?: return
        val status = com.v2ray.ang.vm.SmartStatusUpdate(phase?.name, active, true)
        if (lastStatus == status) return
        lastStatus = status
        MessageHelper.sendMsg2UI(context, AppConfig.MSG_SMART_CONNECT_STATE, status)
    }

    override fun replayStatus(phase: SmartPhase?) {
        val active = session()
        val status = lastStatus?.takeIf { it.session == active && it.phase == phase?.name }
            ?: com.v2ray.ang.vm.SmartStatusUpdate(phase?.name, active, null)
        MessageHelper.sendMsg2UI(context, AppConfig.MSG_SMART_CONNECT_STATE, status)
    }
    override fun notify(event: SmartEvent) = SmartConnectEngine.notify(context, event)
    override fun trace(message: String) = LogUtil.i(AppConfig.TAG, message)
}

internal fun assignedHandoverServers(rules: ProfileRules, servers: Map<String, com.v2ray.ang.ui.mobile.main.ProfileServer>): List<String> =
    rules.candidates(servers).map { it.guid }

internal fun isCurrentHandover(expectedRevision: Long, actualRevision: Long, sameUpstream: Boolean): Boolean =
    sameUpstream && expectedRevision == actualRevision

internal fun canEvaluateHandover(
    network: ProfileNetwork, hasUpstream: Boolean, validated: Boolean,
    assigned: Boolean,
): Boolean = hasUpstream && network != ProfileNetwork.Offline &&
    (validated || (assigned && (network == ProfileNetwork.Wifi || network == ProfileNetwork.Mobile)))

/** One candidate at a time. Unknown health consumes no retry and never initiates a switch. */
internal fun confirmsSmartFailure(first: SmartProbe?, second: SmartProbe?): Boolean =
    first != null && first != SmartProbe.Healthy && first == second

internal class SmartSwitchPlan(candidates: List<String>, limit: Int) {
    private val remaining = candidates.distinct().take(limit).iterator()
    fun next(): String? = if (remaining.hasNext()) remaining.next() else null
}

internal data class SmartProbeCheck(val result: SmartProbe?, val diagnostic: com.v2ray.ang.vm.SmartProbeDiagnostic? = null)

internal class SmartConnectEngine(
    private val platform: SmartConnectPlatform,
    private val preserveInitialServer: Boolean,
    private val currentServer: () -> String?,
    private val running: () -> Boolean,
    private val protection: () -> VpnProtection,
    private val plainHandover: suspend (link: ProfileLink, current: () -> Boolean) -> Unit,
    private val switch: suspend (String, ProfileLink, Boolean, ProfileMode, () -> Boolean) -> SmartSwitchResult,
    private val health: suspend (fresh: Boolean) -> SmartProbe?,
    private val confirmWifiFailure: (ProfileLink) -> Boolean = { false },
    private val confirmWifiHealth: (ProfileLink) -> Unit = {},
    private val healthUnavailable: () -> SmartJournalFailure? = { null },
    private val probeReserves: suspend (List<String>, ProfileLink, () -> Boolean) -> Map<String, Long> = { _, _, _ -> emptyMap() },
    private val handoverHealth: suspend () -> SmartProbeCheck = { SmartProbeCheck(health(true)) },
) {
    private var journalMode: ProfileMode? = null
    @Volatile private var protectedMode: Boolean? = null
    private var lastPhysicalHandle: Long? = null
    private var lastPhysicalNetwork: ProfileNetwork? = null
    private var lastObservedRevision: Long? = null
    private var previousPhysicalNetwork: ProfileNetwork? = null
    @Volatile private var phase: SmartPhase? = null
    private var appliedEpoch: Pair<Long, ProfileRules>? = null
    private var exhausted: Pair<Long, ProfileRules>? = null
    private val notified = mutableSetOf<Pair<SmartEvent, String?>>()
    private var lastProtection: Pair<Long, ProfileRules>? = null

    fun publish() = platform.publish(phase)

    fun replayStatus() = platform.replayStatus(phase)

    private fun audit(applied: Boolean?, allowed: Boolean?, saved: Boolean): SmartSwitchAudit {
        val vpn = protection()
        return SmartSwitchAudit(applied, vpn.alwaysOn, vpn.lockdown, allowed, saved)
    }

    suspend fun recordNetwork(observation: PhysicalNetworkEvent) {
        val settings = platform.settings()
        platform.record(SmartJournalEntry(observation.time, observation.event,
            network = observation.current, mode = settings.mode, actual = currentServer().takeIf { running() },
            profile = settings.effectiveProfile(observation.current, observation.selectedSsid),
            previousNetwork = observation.previous, observedNetwork = observation.observed,
            validated = observation.validated, audit = audit(protectedMode, null, settings.requireLockdown),
            networkChoice = observation.choice))
        replayStatus()
    }

    suspend fun settingsSaved(
        expectedProtection: Boolean, link: ProfileLink, expectedMode: ProfileMode? = null, schedule: () -> Boolean,
    ): Boolean {
        val saved = platform.settings()
        val accepted = saved.requireLockdown == expectedProtection && (expectedMode == null || saved.mode == expectedMode)
        platform.record(SmartJournalEntry(System.currentTimeMillis(), SmartEvent.SettingsReceived,
            network = link.network, mode = saved.mode, actual = currentServer().takeIf { running() },
            failure = SmartJournalFailure.SettingsChanged.takeUnless { accepted },
            validated = link.validated.takeIf { link.physicalNetwork != null },
            audit = audit(protectedMode, null, saved.requireLockdown)))
        val scheduled = schedule()
        publish()
        return scheduled && accepted
    }

    suspend fun evaluate(link: ProfileLink, current: () -> Boolean) {
        val previousHandle = lastPhysicalHandle
        val token = platform.stopToken()
        fun blocked() = when {
            platform.paused() -> SmartJournalFailure.Paused
            platform.held() || platform.stopToken() != token -> SmartJournalFailure.ManualStop
            !current() -> SmartJournalFailure.Superseded
            else -> null
        }
        fun enabled() = blocked() == null
        val settings = platform.settings()
        val previousProfileMode = journalMode
        journalMode = settings.mode
        val previousMode = protectedMode
        protectedMode = settings.requireLockdown
        if (previousMode != protectedMode) {
            appliedEpoch = null
            exhausted = null
            lastProtection = null
            if (phase == SmartPhase.ProtectionRequired) phase = null
            record(SmartEvent.SettingsApplied, link, settings.effectiveProfile(link.network, link.ssid))
            publish()
        } else if (previousProfileMode != settings.mode) {
            record(SmartEvent.SettingsApplied, link, settings.effectiveProfile(link.network, link.ssid))
        }
        val profile = settings.effectiveProfile(link.network, link.ssid)
        val rules = profile?.let(settings::rules)
        val lockdown = protection().lockdown
        fun permitted() = protection().permits(settings.requireLockdown)
        fun mayReload() = enabled() && platform.settings().requireLockdown == settings.requireLockdown && permitted()
        val evaluate = canEvaluateHandover(link.network, link.physicalNetwork != null, link.validated,
            rules?.hasAssignedServers == true)
        platform.trace("SmartHandover decision rev=${link.upstreamRevision} transport=${link.network} mode=${settings.mode} profile=$profile validated=${link.validated} lockdown=$lockdown protected=${settings.requireLockdown} assigned=${rules?.hasAssignedServers == true} evaluate=$evaluate current=${current()}")
        if (link.upstreamRevision != lastObservedRevision) {
            lastObservedRevision = link.upstreamRevision
            previousPhysicalNetwork = lastPhysicalNetwork
            lastPhysicalNetwork = link.network
        }
        if (!evaluate) {
            if (link.physicalNetwork == null || link.network == ProfileNetwork.Offline) {
                if (phase != SmartPhase.NoInternet) report(SmartEvent.NoNetwork, SmartPhase.NoInternet, link, profile)
            } else if (phase == SmartPhase.NoInternet) {
                phase = null
                publish()
            }
            return
        }
        // Revisions cancel queued work. A repeated observation of the same upstream does not restart the core.
        val newUpstream = previousHandle != link.handle
        val handover = previousHandle != null && newUpstream
        if (newUpstream) {
            lastPhysicalHandle = link.handle
            appliedEpoch = null
            exhausted = null
            lastProtection = null
            notified.clear()
            report(SmartEvent.Handover, null, link, profile)
            if (link.network == ProfileNetwork.Wifi && settings.mode == ProfileMode.Mobile && profile == ProfileMode.Mobile) {
                record(SmartEvent.NetworkChoice, link, profile, networkChoice = PhysicalChoice.ForcedMobile)
            }
        } else if (phase == SmartPhase.NoInternet) {
            phase = null
            publish()
        }
        blocked()?.let { failure ->
            record(SmartEvent.RetryFailed, link, profile, to = rules?.primary, failure = failure, allowed = false)
            return
        }
        if (settings.trustedAction(link.network, link.ssid) == TrustedWifiAction.Keep) {
            if (handover) record(SmartEvent.Handover, link, profile, to = rules?.primary,
                failure = SmartJournalFailure.TrustedWifi, allowed = false)
            if ((handover || !running()) && link.validated) plainHandover(link, ::mayReload)
            return
        }
        if (rules == null || (!rules.configured && !rules.smart.enabled)) {
            if ((handover || !running()) && link.validated) plainHandover(link, ::mayReload)
            return
        }
        fun interval() = rules.smart.intervalMillis(platform.powerSave())
        val epoch = link.handle to rules
        suspend fun recoverAfterExhaustion(expectedRules: ProfileRules): Boolean {
            if (!expectedRules.smart.enabled) return false
            fun stillCurrent(): Boolean {
                if (!enabled() || !permitted()) return false
                val latest = platform.settings()
                return latest.mode == settings.mode && latest.requireLockdown == settings.requireLockdown &&
                    latest.effectiveProfile(link.network, link.ssid) == profile && latest.rules(profile) == expectedRules
            }
            var round = 0
            while (stillCurrent()) {
                platform.wait(exhaustedRecoveryDelay(round))
                if (!stillCurrent()) return false
                val reason = if (running()) {
                    val first = health(true)
                    if (!stillCurrent()) return false
                    if (first == SmartProbe.Healthy) {
                        exhausted = null
                        report(SmartEvent.Recovered, null, link, profile)
                        return true
                    }
                    val second = if (first != null) {
                        platform.wait(2_000L)
                        if (!stillCurrent()) return false
                        health(true)
                    } else null
                    if (!stillCurrent()) return false
                    if (second == SmartProbe.Healthy) {
                        exhausted = null
                        report(SmartEvent.Recovered, null, link, profile)
                        return true
                    }
                    if (!confirmsSmartFailure(first, second)) {
                        round = (round + 1).coerceAtMost(3)
                        continue
                    }
                    first
                } else null
                val targets = if (expectedRules.configured) {
                    expectedRules.ranked(platform.servers(expectedRules), link.network, System.currentTimeMillis()).map { it.guid }
                } else listOfNotNull(currentServer())
                if (!stillCurrent()) return false
                if (targets.isNotEmpty()) {
                    when (tryCandidates(targets, expectedRules, link, profile, reason, settings.requireLockdown, settings.mode) {
                        blocked() ?: SmartJournalFailure.Superseded.takeUnless { stillCurrent() }
                    }) {
                        AttemptOutcome.Connected -> { exhausted = null; return true }
                        AttemptOutcome.Deferred -> return false
                        AttemptOutcome.Exhausted -> Unit
                    }
                }
                round = (round + 1).coerceAtMost(3)
            }
            return false
        }
        val servers = platform.servers(rules)
        val ranked = rules.ranked(servers, link.network, System.currentTimeMillis())
        var candidates = if (rules.hasAssignedServers && !rules.autoSelect) assignedHandoverServers(rules, servers)
            else if (rules.configured) ranked.map { it.guid } else listOfNotNull(currentServer())
        val primary = candidates.firstOrNull()
        platform.trace("SmartHandover candidates rev=${link.upstreamRevision} profile=$profile count=${candidates.size} autoSelect=${rules.autoSelect} recovery=${rules.smart.enabled} keepCountry=${rules.keepCountry} hasPrimary=${rules.primary != null} primaryEligible=${rules.primary != null && rules.primary in candidates}")
        val needsSwitch = primary != null && (!running() || (handover && !link.validated && rules.hasAssignedServers) ||
            (primary != currentServer() && appliedEpoch != epoch && !(preserveInitialServer && previousHandle == null)))
        if (exhausted == epoch) {
            if (handover && running() && link.validated) plainHandover(link, ::mayReload)
            if (!recoverAfterExhaustion(rules)) return
        } else if (needsSwitch && permitted()) {
            when (tryCandidates(candidates, rules, link, profile, null, settings.requireLockdown, settings.mode, ::blocked)) {
                AttemptOutcome.Connected -> Unit
                AttemptOutcome.Exhausted -> { exhausted = epoch; if (!recoverAfterExhaustion(rules)) return }
                AttemptOutcome.Deferred -> return
            }
        } else {
            if (!needsSwitch && handover && link.validated) plainHandover(link, ::mayReload)
            if (needsSwitch && lastProtection != epoch) {
                lastProtection = epoch
                report(SmartEvent.Protection, SmartPhase.ProtectionRequired, link, profile, to = primary)
            }
            if (primary == null && rules.configured) {
                exhausted = epoch
                report(SmartEvent.Exhausted, SmartPhase.Error, link, profile, to = rules.primary,
                    failure = SmartJournalFailure.NoEligibleServer, allowed = false)
                return
            }
        }
        if (!needsSwitch || permitted()) appliedEpoch = epoch
        if (enabled() && running() && rules.keepCountry && rules.lastCountry == null) {
            val country = currentServer()?.takeIf { it in candidates }?.let(servers::get)?.country
            if (country != null) {
                val pinned = rules.copy(lastCountry = country)
                if (platform.pinCountry(profile, rules, country)) {
                    appliedEpoch = link.handle to pinned
                    candidates = candidates.filter { pinned.allowsCountry(servers[it]?.country) }
                }
            }
        }
        // VALIDATED describes Android’s physical network, not the current VPN outbound.
        val recoverProfile = rules.smart.enabled
        val watchWifi = link.wifiSuspect && profile == ProfileMode.Wifi &&
            settings.mode == ProfileMode.Auto && settings.mobile.configured
        if (!recoverProfile && !watchWifi) return

        var immediate = watchWifi
        var probeUnavailable = false
        var noMobileCandidateReported = false
        while (enabled() && running()) {
            if (!immediate) platform.wait(interval())
            immediate = false
            if (!enabled()) return
            val first = health(watchWifi)
            if (first == null) {
                if (!probeUnavailable) record(
                    if (watchWifi) SmartEvent.WifiHealthUnknown else SmartEvent.StartedUnverified, link, profile,
                    failure = healthUnavailable() ?: SmartJournalFailure.ProbeInconclusive,
                )
                probeUnavailable = true
                continue
            }
            probeUnavailable = false
            if (first == SmartProbe.Healthy) {
                if (watchWifi && enabled()) confirmWifiHealth(link)
                if (phase == SmartPhase.Unstable) report(SmartEvent.Recovered, null, link, profile)
                else platform.showHealthy(phase)
                continue
            }
            if (lastProtection == epoch && !permitted()) continue
            if (phase != SmartPhase.Unstable) report(SmartEvent.Outage, SmartPhase.Unstable, link, profile, first)
            platform.wait(2_000L)
            if (!enabled()) return
            val second = health(true)
            if (second == SmartProbe.Healthy) {
                if (watchWifi && enabled()) confirmWifiHealth(link)
                report(SmartEvent.Recovered, null, link, profile)
                continue
            }
            if (!enabled()) return
            val wifiFailure = watchWifi && confirmsSmartFailure(first, second)
            val profileFailure = recoverProfile && confirmsSmartFailure(first, second)
            if (!wifiFailure && !profileFailure) continue
            if (!permitted()) {
                if (lastProtection != epoch) {
                    lastProtection = epoch
                    report(SmartEvent.Protection, SmartPhase.ProtectionRequired, link, profile, first)
                }
                continue
            }
            if (wifiFailure) {
                val mobile = settings.mobile
                val eligible = mobile.ranked(platform.servers(mobile), ProfileNetwork.Mobile, System.currentTimeMillis())
                val latest = platform.settings()
                if (enabled() && latest.mode == settings.mode && latest.requireLockdown == settings.requireLockdown &&
                    latest.mobile == mobile && permitted()) {
                    if (eligible.isNotEmpty()) {
                        noMobileCandidateReported = false
                        if (confirmWifiFailure(link)) return
                    } else if (!noMobileCandidateReported) {
                        record(SmartEvent.NetworkChoice, link, ProfileMode.Mobile, to = mobile.primary,
                            failure = SmartJournalFailure.NoEligibleServer, allowed = false)
                        noMobileCandidateReported = true
                    }
                }
            }
            if (!profileFailure) continue
            val latestRules = platform.settings().rules(profile)
            if (latestRules != rules && latestRules != appliedEpoch?.second) return
            val targets = if (latestRules.configured) {
                latestRules.ranked(platform.servers(latestRules), link.network, System.currentTimeMillis()).map { it.guid }
            } else listOfNotNull(currentServer())
            when (tryCandidates(targets, latestRules, link, profile, first, settings.requireLockdown, settings.mode, ::blocked)) {
                AttemptOutcome.Connected -> Unit
                AttemptOutcome.Exhausted -> { exhausted = appliedEpoch ?: epoch; if (!recoverAfterExhaustion(latestRules)) return }
                AttemptOutcome.Deferred -> return
            }
        }
    }

    private suspend fun tryCandidates(
        targets: List<String>, rules: ProfileRules, link: ProfileLink, profile: ProfileMode,
        reason: SmartProbe?, requireLockdown: Boolean, expectedMode: ProfileMode, blocked: () -> SmartJournalFailure?,
    ): AttemptOutcome {
        fun enabled() = blocked() == null
        fun permitted() = protection().permits(requireLockdown)
        val limit = rules.smart.normalized().maxAttempts
        var plan = SmartSwitchPlan(targets, limit)
        var attempt = 0
        var lastFailureConfirmed = false
        while (enabled()) {
            if (attempt == 1 && lastFailureConfirmed && rules.autoSelect && targets.first() == rules.primary &&
                limit > 1 && targets.distinct().size > 2
            ) {
                // Use the existing retry pause, never a new polling loop.
                val start = platform.elapsed()
                val servers = platform.servers(rules)
                val now = System.currentTimeMillis()
                val unknown = rules.candidates(servers).filter {
                    it.guid != rules.primary && (it.freshDelay(link.network, now) ?: 0L) == 0L
                }.map { it.guid }
                val delays = if (unknown.isNotEmpty() && enabled() && permitted()) {
                    probeReserves(unknown, link) { enabled() && permitted() }
                } else emptyMap()
                if (!enabled()) return AttemptOutcome.Deferred
                val key = com.v2ray.ang.dto.PingMeasurement.key(link.network.name, com.v2ray.ang.dto.PingMethod.Real)
                val updated = servers.toMutableMap()
                for ((guid, delay) in delays) {
                    val server = servers[guid] ?: continue
                    if (guid in unknown && delay > 0) updated[guid] = server.copy(measurements = server.measurements +
                        (key to com.v2ray.ang.dto.PingMeasurement(delay, System.currentTimeMillis())))
                }
                val remaining = rules.ranked(updated, link.network, System.currentTimeMillis())
                    .map { it.guid }.filterNot { it == rules.primary }
                plan = SmartSwitchPlan(remaining, limit - 1)
                platform.wait((2_000L - (platform.elapsed() - start)).coerceAtLeast(0))
            } else if (attempt > 0 && attempt < minOf(limit, targets.size)) {
                platform.wait(2_000L shl (attempt - 1).coerceAtMost(4))
            }
            val target = plan.next() ?: break
            if (!enabled() || !permitted()) break
            val startedAt = platform.elapsed()
            fun duration() = platform.elapsed() - startedAt
            val previous = currentServer()
            val reserve = target in rules.reserves || target != targets.first()
            report(if (reserve) SmartEvent.Reserve else SmartEvent.Attempt,
                if (reserve) SmartPhase.Reserve else SmartPhase.Recovering, link, profile, reason, previous, target)
            try {
                var firstDiagnostic: com.v2ray.ang.vm.SmartProbeDiagnostic? = null
                var secondDiagnostic: com.v2ray.ang.vm.SmartProbeDiagnostic? = null
                val outcome = switch(target, link, requireLockdown, expectedMode, ::enabled)
                platform.trace("SmartHandover outcome rev=${link.upstreamRevision} profile=$profile attempt=${attempt + 1} reserve=$reserve result=$outcome")
                var failure = SmartJournalFailure.Launch
                when (outcome) {
                    is SmartSwitchResult.Blocked -> {
                        if (outcome.reason == SmartJournalFailure.Protection) {
                            report(SmartEvent.Protection, SmartPhase.ProtectionRequired, link, profile, reason, previous, target,
                                durationMs = duration(), allowed = false)
                        } else {
                            record(SmartEvent.RetryFailed, link, profile, reason, previous, target,
                                failure = outcome.reason, durationMs = duration(), allowed = false)
                            publish()
                        }
                        return AttemptOutcome.Deferred
                    }
                    SmartSwitchResult.Failed -> Unit
                    SmartSwitchResult.Started -> {
                        if (!enabled()) return AttemptOutcome.Deferred
                        if (!reserve) report(SmartEvent.CheckingPrimary, SmartPhase.CheckingPrimary, link, profile, reason, previous, target, allowed = true)
                        val first = handoverHealth().also { firstDiagnostic = it.diagnostic }.result
                        val second = if (first != null && first != SmartProbe.Healthy) {
                            platform.wait(2_000L)
                            if (!enabled()) return AttemptOutcome.Deferred
                            handoverHealth().also { secondDiagnostic = it.diagnostic }.result
                        } else null
                        if (!enabled()) return AttemptOutcome.Deferred
                        if (!confirmsSmartFailure(first, second)) {
                            val event = when {
                                first != SmartProbe.Healthy && second != SmartProbe.Healthy -> SmartEvent.StartedUnverified
                                reserve -> SmartEvent.ReserveConnected
                                previous != target && profile == ProfileMode.Wifi -> SmartEvent.SwitchedWifi
                                previous != target && profile == ProfileMode.Mobile -> SmartEvent.SwitchedMobile
                                first == SmartProbe.Healthy || second == SmartProbe.Healthy -> SmartEvent.Restored
                                else -> SmartEvent.StartedUnverified
                            }
                            val verified = first == SmartProbe.Healthy || second == SmartProbe.Healthy
                            report(event, null, link, profile, reason, previous, target,
                                verified = true.takeIf { verified },
                                failure = if (verified) null else healthUnavailable() ?: SmartJournalFailure.ProbeInconclusive,
                                durationMs = duration(), allowed = true,
                                firstDiagnostic = firstDiagnostic, secondDiagnostic = secondDiagnostic)
                            return AttemptOutcome.Connected
                        }
                        failure = when (second) {
                            SmartProbe.Dns -> SmartJournalFailure.Dns
                            SmartProbe.Server -> SmartJournalFailure.Server
                            else -> SmartJournalFailure.Request
                        }
                    }
                }
                lastFailureConfirmed = failure != SmartJournalFailure.Launch
                report(SmartEvent.RetryFailed, SmartPhase.Recovering, link, profile, reason, previous, target,
                    verified = false.takeIf { lastFailureConfirmed }, failure = failure, durationMs = duration(), allowed = true,
                    firstDiagnostic = firstDiagnostic, secondDiagnostic = secondDiagnostic)
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    record(SmartEvent.RetryFailed, link, profile, reason, previous, target,
                        failure = blocked() ?: SmartJournalFailure.Cancelled, durationMs = duration(), allowed = false)
                }
                throw cancelled
            }
            attempt++
        }
        if (enabled()) {
            if (permitted()) {
                report(SmartEvent.Exhausted, SmartPhase.Error, link, profile, reason,
                    verified = false.takeIf { lastFailureConfirmed }, allowed = false)
                return AttemptOutcome.Exhausted
            } else report(SmartEvent.Protection, SmartPhase.ProtectionRequired, link, profile, reason)
        }
        return AttemptOutcome.Deferred
    }

    private suspend fun record(
        event: SmartEvent, link: ProfileLink, profile: ProfileMode?,
        reason: SmartProbe? = null, from: String? = null, to: String? = null,
        verified: Boolean? = null, failure: SmartJournalFailure? = null, durationMs: Long? = null,
        allowed: Boolean? = null, networkChoice: PhysicalChoice? = null,
        firstDiagnostic: com.v2ray.ang.vm.SmartProbeDiagnostic? = null,
        secondDiagnostic: com.v2ray.ang.vm.SmartProbeDiagnostic? = null,
    ) {
        platform.record(SmartJournalEntry(System.currentTimeMillis(), event, reason, from, to,
            link.network, profile, journalMode, currentServer().takeIf { running() }, verified, failure,
            previousPhysicalNetwork, validated = link.validated.takeIf { link.physicalNetwork != null },
            durationMs = durationMs, audit = audit(protectedMode, allowed, platform.settings().requireLockdown),
            networkChoice = networkChoice, firstDiagnostic = firstDiagnostic, secondDiagnostic = secondDiagnostic))
    }

    private suspend fun report(
        event: SmartEvent, state: SmartPhase?, link: ProfileLink, profile: ProfileMode?,
        reason: SmartProbe? = null, from: String? = null, to: String? = null,
        verified: Boolean? = null, failure: SmartJournalFailure? = null, durationMs: Long? = null,
        allowed: Boolean? = null,
        firstDiagnostic: com.v2ray.ang.vm.SmartProbeDiagnostic? = null,
        secondDiagnostic: com.v2ray.ang.vm.SmartProbeDiagnostic? = null,
    ) {
        val refusal = failure ?: when (event) {
            SmartEvent.Protection -> SmartJournalFailure.Protection
            SmartEvent.Exhausted -> SmartJournalFailure.Exhausted
            SmartEvent.NoNetwork -> SmartJournalFailure.NoNetwork
            else -> null
        }
        record(event, link, profile, reason, from, to, verified, refusal, durationMs,
            allowed ?: false.takeIf { refusal != null }, firstDiagnostic = firstDiagnostic, secondDiagnostic = secondDiagnostic)
        val previous = phase
        phase = state
        platform.publish(state, verified ?: true.takeIf { event == SmartEvent.Recovered })
        if (event in setOf(SmartEvent.SwitchedWifi, SmartEvent.SwitchedMobile, SmartEvent.ReserveConnected, SmartEvent.Restored) ||
            (state != previous && event in setOf(SmartEvent.Protection, SmartEvent.Outage, SmartEvent.Exhausted))
        ) {
            if (event in setOf(SmartEvent.SwitchedWifi, SmartEvent.SwitchedMobile, SmartEvent.ReserveConnected, SmartEvent.Restored)) {
                notified.removeAll { it.first == SmartEvent.Outage }
            }
            if (event != SmartEvent.ReserveConnected || verified == true) {
                if (notified.add(event to to)) platform.notify(event)
            }
        }
    }

    companion object {
        private const val EVENT_NOTIFICATION_ID = 626
        private const val LEGACY_EVENT_CHANNEL = "smart_connection_events"
        private const val EVENT_CHANNEL = "smart_connection_events_v2"

        @RequiresApi(Build.VERSION_CODES.O)
        private fun ensureEventChannel(context: Context) {
            NotificationHelper.ensureNotificationChannel(context, EVENT_CHANNEL,
                R.string.smart_title, NotificationManager.IMPORTANCE_LOW,
                previousChannelId = LEGACY_EVENT_CHANNEL) { setShowBadge(false) }
        }

        fun migrateActiveNotification(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (!manager.areNotificationsEnabled()) return
            val active = manager.activeNotifications.firstOrNull {
                it.id == EVENT_NOTIFICATION_ID && it.tag == null && it.notification.channelId == LEGACY_EVENT_CHANNEL
            } ?: return
            ensureEventChannel(context)
            val notification = Notification.Builder.recoverBuilder(context, active.notification)
                .setChannelId(EVENT_CHANNEL)
                .setOnlyAlertOnce(true)
                .build()
            try {
                manager.notify(EVENT_NOTIFICATION_ID, notification)
            } catch (error: SecurityException) {
                LogUtil.w(AppConfig.TAG, "Smart Connect notification migration permission unavailable", error)
            }
        }

        fun notify(context: Context, event: SmartEvent) {
            val manager = NotificationManagerCompat.from(context)
            if (!manager.areNotificationsEnabled()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ensureEventChannel(context)
            val notification = NotificationCompat.Builder(context, EVENT_CHANNEL)
                .setSmallIcon(R.drawable.ic_relay_status)
                .setContentTitle(context.getString(R.string.smart_title))
                .setContentText(context.getString(
                    if (event == SmartEvent.ReserveConnected) R.string.smart_notification_reserve_recovered else event.label(),
                ))
                .setAutoCancel(true)
            if (event == SmartEvent.Protection) {
                val intent = Intent(Settings.ACTION_VPN_SETTINGS)
                notification.setContentIntent(PendingIntent.getActivity(context, 626, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            try {
                manager.notify(EVENT_NOTIFICATION_ID, notification.build())
            } catch (error: SecurityException) {
                LogUtil.w(AppConfig.TAG, "Smart Connect notification permission unavailable", error)
            }
        }
    }
}
