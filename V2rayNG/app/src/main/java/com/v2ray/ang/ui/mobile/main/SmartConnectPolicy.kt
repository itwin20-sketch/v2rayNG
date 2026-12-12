package com.v2ray.ang.ui.mobile.main

internal const val MAX_SMART_ATTEMPTS = ConnectionProfilesStorage.MAX_RESERVES + 1

internal data class SmartOptions(
    val enabled: Boolean = false,
    val intervalSeconds: Int = 45,
    val maxAttempts: Int = 3,
    val saveBattery: Boolean = true,
) {
    fun normalized() = copy(intervalSeconds = intervalSeconds.coerceIn(15, 300), maxAttempts = maxAttempts.coerceIn(1, MAX_SMART_ATTEMPTS))

    fun intervalMillis(systemSaver: Boolean): Long {
        val seconds = normalized().intervalSeconds
        return (if (saveBattery || systemSaver) maxOf(60, seconds * 2) else seconds) * 1000L
    }
}

internal enum class SmartProbe { Healthy, Dns, Server, Request }
internal enum class SmartPhase { Unstable, Recovering, CheckingPrimary, Reserve, NoInternet, ProtectionRequired, Error }
internal enum class SmartEvent { Outage, Recovered, Reserve, Protection, Exhausted, NoNetwork, Handover, Restored, RetryFailed, Attempt, StartedUnverified, CheckingPrimary, SwitchedWifi, SwitchedMobile, ReserveConnected, NetworkAvailable, NetworkLost, NetworkCapabilities, NetworkMonitorFailed, SettingsReceived, SettingsApplied, NetworkLosing, NetworkChoice, WifiHealthUnknown, ModeSaved }

internal sealed interface RecoveryAction {
    data object Offline : RecoveryAction
    data object Observe : RecoveryAction
    data object ProtectionRequired : RecoveryAction
    data object Exhausted : RecoveryAction
    data class Retry(val guid: String, val waitMillis: Long) : RecoveryAction
}

/** An outage keeps its budget through handovers. Two successful probes start a fresh budget. */
internal class RecoveryBudget {
    private val tried = mutableSetOf<String>()
    private var failures = 0
    private var lastFailure: SmartProbe? = null
    private var successes = 0
    private var stopped = false
    private var wasUnhealthy = false

    fun stop() { stopped = true }

    fun offline() {
        if (stopped) return
        failures = 0
        successes = 0
        wasUnhealthy = true
    }

    fun changedNetwork() {
        failures = 0
        successes = 0
        lastFailure = null
    }

    fun attempted(guid: String) { tried.add(guid) }

    fun healthy(): Boolean {
        failures = 0
        successes++
        val recovered = wasUnhealthy
        wasUnhealthy = false
        if (successes >= 2) tried.clear()
        return recovered
    }

    fun unavailable(
        online: Boolean,
        protection: Boolean,
        current: String?,
        eligible: List<String>,
        options: SmartOptions,
        reason: SmartProbe = SmartProbe.Request,
    ): RecoveryAction {
        if (stopped) return RecoveryAction.Observe
        if (!online) {
            offline()
            return RecoveryAction.Offline
        }
        wasUnhealthy = true
        successes = 0
        if (reason != lastFailure) failures = 0
        lastFailure = reason
        failures++
        if (failures < 2) return RecoveryAction.Observe
        if (!protection) return RecoveryAction.ProtectionRequired
        if (tried.size >= options.normalized().maxAttempts) return RecoveryAction.Exhausted
        val next = current?.takeIf { tried.isEmpty() && it in eligible }
            ?: eligible.firstOrNull { it != current && it !in tried }
            ?: return RecoveryAction.Exhausted
        val delay = 2_000L shl tried.size.coerceAtMost(5)
        return RecoveryAction.Retry(next, delay)
    }
}
