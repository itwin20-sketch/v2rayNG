package com.v2ray.ang.service

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.SupervisorJob
import com.v2ray.ang.AppConfig
import com.v2ray.ang.extension.delay
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.SmartEvent
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class PhysicalCandidate<T>(
    val network: ProfileNetwork,
    val validated: Boolean,
    val details: T,
    val signal: Int? = null,
    val losing: Boolean = false,
    val suspended: Boolean = false,
) {
    val weak get() = network == ProfileNetwork.Wifi && signal?.let { it <= -78 } == true
    val usableMobile get() = network == ProfileNetwork.Mobile && validated && !losing && !suspended
}

internal enum class PhysicalChoice {
    NoNetwork, PreferredWifi, PhysicalLoss, HoldingWifi, WaitingMobile, WaitingWifiRecovery,
    StabilizingWifi, ConfirmedWifiFailure, StableWifiReturn, AndroidDefaultsToMobile,
    WifiRejected, WifiLosing, WifiUnvalidated, WifiWeak, WifiSuspended, ForcedMobile,
}

internal class PhysicalUpstreams<K : Any, T>(private val now: () -> Long = { 0L }) {
    private data class Observation<T>(
        val candidate: PhysicalCandidate<T>,
        val stableSince: Long?,
        val rejected: Boolean,
        val weakSignal: Boolean,
    )

    private companion object {
        const val WIFI_STABLE_MS = 12_000L
    }

    private val known = linkedMapOf<K, Observation<T>>()
    var selected: K? = null
        private set
    val current: PhysicalCandidate<T>? get() = selected?.let(known::get)?.candidate
    var choice: PhysicalChoice = PhysicalChoice.NoNetwork
        private set
    var alternative: ProfileNetwork? = null
        private set
    private var mobileSince: Long? = null
    private var validatedDefaultWifi: K? = null
    var reconsiderAt: Long? = null
        private set

    val wifiSuspect: Boolean get() = current?.let { it.network == ProfileNetwork.Wifi &&
        (!it.validated || it.losing || selected?.let(known::get)?.weakSignal == true || it.suspended)
    } == true

    fun update(key: K, candidate: PhysicalCandidate<T>): PhysicalCandidate<T>? {
        val old = known[key]
        val previous = old?.candidate
        val signalRecovered = old?.weakSignal == true && candidate.signal?.let { it >= -70 } == true
        val weakSignal = candidate.weak || (old?.weakSignal == true && !signalRecovered)
        val validationRecovered = previous != null && !previous.validated && candidate.validated
        val recovered = validationRecovered || signalRecovered
        val losing = candidate.losing || (previous?.losing == true && !recovered)
        val next = candidate.copy(losing = losing)
        val stableSince = if (next.validated && !weakSignal && !next.losing && !next.suspended) old?.stableSince ?: now() else null
        val rejected = old?.rejected == true && !recovered
        known[key] = Observation(next, stableSince, rejected, weakSignal)
        applyDefaultWifiRecovery(key)
        reconsider()
        return previous
    }

    fun losing(key: K): PhysicalCandidate<T>? = known[key]?.candidate?.let {
        if (validatedDefaultWifi == key) validatedDefaultWifi = null
        update(key, it.copy(losing = true))
    }

    fun remove(key: K): PhysicalCandidate<T>? {
        if (validatedDefaultWifi == key) validatedDefaultWifi = null
        return known.remove(key)?.candidate.also { reconsider() }
    }

    fun confirmWifiFailure(key: K): Boolean {
        val observation = known[key] ?: return false
        if (key != selected || observation.candidate.network != ProfileNetwork.Wifi) return false
        if (validatedDefaultWifi == key) validatedDefaultWifi = null
        known[key] = observation.copy(rejected = true, stableSince = null)
        reconsider()
        return selected != key
    }

    fun confirmWifiHealth(key: K) {
        val observation = known[key] ?: return
        val candidate = observation.candidate
        if (key != selected || candidate.network != ProfileNetwork.Wifi ||
            (!observation.rejected && !candidate.losing)) return
        val stable = now().takeIf { candidate.validated && !observation.weakSignal && !candidate.suspended }
        known[key] = observation.copy(candidate = candidate.copy(losing = false), rejected = false, stableSince = stable)
        reconsider()
    }

    fun defaultWifiRecovered(key: K?) {
        validatedDefaultWifi = key
        if (key != null) applyDefaultWifiRecovery(key)
        reconsider()
    }

    private fun applyDefaultWifiRecovery(key: K) {
        if (validatedDefaultWifi != key || current?.network != ProfileNetwork.Mobile) return
        val observation = known[key] ?: return
        val candidate = observation.candidate
        if (candidate.network != ProfileNetwork.Wifi || !candidate.validated ||
            observation.weakSignal || candidate.suspended || (!observation.rejected && !candidate.losing)) return
        known[key] = observation.copy(candidate = candidate.copy(losing = false), rejected = false, stableSince = now())
    }

    fun clear() {
        known.clear()
        validatedDefaultWifi = null
        selected = null
        mobileSince = null
        reconsider()
    }

    fun reconsider() {
        reconsiderAt = null
        val wifi = known.entries.firstOrNull { it.key == selected && it.value.candidate.network == ProfileNetwork.Wifi }
            ?: known.entries.filter { it.value.candidate.network == ProfileNetwork.Wifi }
                .minByOrNull { if (it.value.stableSince != null && !it.value.rejected) 0 else 1 }
        val lte = known.entries.firstOrNull { it.key == selected && it.value.candidate.usableMobile }
            ?: known.entries.firstOrNull { it.value.candidate.usableMobile }
        val old = selected?.let(known::get)
        val before = old?.candidate?.network
        alternative = null
        when {
            before == ProfileNetwork.Wifi && old.rejected && lte != null -> {
                selected = lte.key
                choice = PhysicalChoice.ConfirmedWifiFailure
                alternative = ProfileNetwork.Wifi
            }
            before == ProfileNetwork.Wifi -> {
                choice = if (old.rejected) PhysicalChoice.WaitingMobile else PhysicalChoice.HoldingWifi
                alternative = ProfileNetwork.Mobile.takeIf { known.values.any { entry -> entry.candidate.network == it } }
            }
            before == ProfileNetwork.Mobile && wifi != null -> {
                alternative = ProfileNetwork.Wifi
                val stable = wifi.value.stableSince
                val returnAt = stable?.let { maxOf(it, mobileSince ?: it) + WIFI_STABLE_MS }
                choice = when {
                    !wifi.value.candidate.validated -> PhysicalChoice.WifiUnvalidated
                    wifi.value.candidate.suspended -> PhysicalChoice.WifiSuspended
                    wifi.value.weakSignal -> PhysicalChoice.WifiWeak
                    wifi.value.rejected -> PhysicalChoice.WifiRejected
                    wifi.value.candidate.losing -> PhysicalChoice.WifiLosing
                    else -> PhysicalChoice.WaitingWifiRecovery
                }
                if (wifi.value.rejected || returnAt == null) Unit
                else if (now() < returnAt) {
                    choice = PhysicalChoice.StabilizingWifi
                    reconsiderAt = returnAt
                } else {
                    selected = wifi.key
                    choice = PhysicalChoice.StableWifiReturn
                    alternative = ProfileNetwork.Mobile
                }
            }
            old == null || (before == ProfileNetwork.Other && (wifi != null || lte != null)) -> {
                val previous = selected
                selected = wifi?.key ?: lte?.key ?:
                    known.entries.minByOrNull { if (it.value.candidate.network == ProfileNetwork.Mobile) 0 else 1 }?.key
                choice = when {
                    selected == null -> PhysicalChoice.NoNetwork
                    previous != null && previous != selected -> PhysicalChoice.PhysicalLoss
                    current?.network == ProfileNetwork.Wifi -> PhysicalChoice.PreferredWifi
                    else -> PhysicalChoice.PhysicalLoss
                }
            }
            else -> {
                choice = PhysicalChoice.PhysicalLoss
            }
        }
        mobileSince = if (current?.network == ProfileNetwork.Mobile) mobileSince ?: now() else null
    }
}

internal data class PhysicalNetworkEvent(
    val event: SmartEvent,
    val previous: ProfileNetwork,
    val current: ProfileNetwork,
    val observed: ProfileNetwork?,
    val validated: Boolean?,
    val time: Long = System.currentTimeMillis(),
    val choice: PhysicalChoice? = null,
    val selectedCapabilities: NetworkCapabilities? = null,
    val selectedSsid: String? = null,
)

/**
 * Watches the network that carries the tunnel and reports topology changes.
 *
 * Cellular -> Wi-Fi is a make-before-break handover: the new network is announced while the old one
 * is still connected, so the socket to the server is never reset and the core keeps using a dead
 * connection. Deciding that a handover happened is what this class is for, acting on it is not.
 *
 * Only used from Android P and above, see CoreServiceManager.startNetworkMonitor().
 * [onHandover] is invoked on a background thread after the debounce window and may block.
 */
internal class NetworkMonitor(
    private val connectivity: ConnectivityManager,
    private val onUnderlyingNetworksChanged: (Array<Network>?) -> Unit,
    private val onHandover: suspend () -> Unit,
    private val physicalLink: ((Network?, NetworkCapabilities?) -> Unit)? = null,
    private val onPhysicalEvent: (PhysicalNetworkEvent) -> Unit = {},
) {
    private companion object {
        const val HANDOVER_DEBOUNCE_MS = 1000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var upstream: Network? = null
    private val upstreamRevision = AtomicLong()
    val revision: Long get() = upstreamRevision.get()
    @Volatile private var callback: ConnectivityManager.NetworkCallback? = null
    private var handoverJob: Job? = null
    private var registered = false
    private val physicalNetworks = PhysicalUpstreams<Network, NetworkCapabilities>(SystemClock::elapsedRealtime)
    private var reconsiderJob: Job? = null
    private var reconsiderAt: Long? = null
    private var appDefault: Network? = null
    private var defaultMobile: Network? = null
    private var defaultValidatedWifi: Network? = null
    private var defaultCallback: ConnectivityManager.NetworkCallback? = null
    private var lastSelectedTransport: ProfileNetwork? = null
    private var lastChoice: Triple<Network?, PhysicalChoice, ProfileNetwork?>? = null
    private val announcedPhysicalNetworks = mutableSetOf<Network>()

    /**
     * Unfortunately registerDefaultNetworkCallback is going to return our VPN interface:
     * https://android.googlesource.com/platform/frameworks/base/+/dda156ab0c5d66ad82bdcf76cda07cbc0a9c8a2e
     *
     * VPN mode listens to all matching physical networks so loss of Wi-Fi can select an
     * already-known cellular network without waiting for another best-network onAvailable.
     * Proxy and root modes retain their existing best-network request.
     */
    private val request by lazy {
        NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
    }

    private fun available(network: Network) {
        val previous = upstream
        upstream = network
        if (previous != network) upstreamRevision.incrementAndGet()
        onUnderlyingNetworksChanged(arrayOf(network))
        if (previous != null && previous != network) scheduleHandover(network)
    }

    private fun changed(network: Network) {
        if (upstream != network) {
            return
        }
        onUnderlyingNetworksChanged(arrayOf(network))
    }

    private fun lost(network: Network) {
        if (upstream != network) {
            return
        }
        upstreamRevision.incrementAndGet()
        onUnderlyingNetworksChanged(null)
    }

    // The matching callback owns this snapshot. A synchronous capabilities query can be
    // temporarily null while Android changes the VPN's underlying network.
    @Synchronized
    fun matchesUpstream(network: Network?, expectedRevision: Long): Boolean =
        isCurrentHandover(expectedRevision, revision,
            network != null && network == physicalNetworks.selected)

    @Synchronized
    fun wifiNeedsHealthCheck(): Boolean {
        val alternateDefault = physicalNetworks.current?.network == ProfileNetwork.Wifi &&
            defaultMobile?.let { it != physicalNetworks.selected } == true
        return physicalNetworks.wifiSuspect || alternateDefault
    }

    @Synchronized
    fun confirmWifiFailure(network: Network?, expectedRevision: Long): Boolean {
        if (network == null || !matchesUpstream(network, expectedRevision)) return false
        if (defaultValidatedWifi == network) defaultValidatedWifi = null
        val switched = physicalNetworks.confirmWifiFailure(network)
        publishPhysicalSelection()
        return switched
    }

    @Synchronized
    fun confirmWifiHealth(network: Network?, expectedRevision: Long) {
        if (network == null || !matchesUpstream(network, expectedRevision)) return
        physicalNetworks.confirmWifiHealth(network)
        publishPhysicalSelection()
    }

    private fun physicalChanged(network: Network, caps: NetworkCapabilities) {
        if (network !in announcedPhysicalNetworks) return
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> ProfileNetwork.Wifi
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ProfileNetwork.Mobile
            else -> ProfileNetwork.Other
        }
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val before = physicalNetworks.current?.network ?: ProfileNetwork.Offline
        val signal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) caps.signalStrength.takeIf { it in -126..-10 } else null
        val suspended = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
        val previous = physicalNetworks.update(network, PhysicalCandidate(transport, validated, caps, signal, suspended = suspended))
        if (previous == null || previous.network != transport || previous.validated != validated) {
            val event = if (previous == null) SmartEvent.NetworkAvailable else SmartEvent.NetworkCapabilities
            onPhysicalEvent(PhysicalNetworkEvent(event, before,
                physicalNetworks.current?.network ?: ProfileNetwork.Offline, transport, validated))
        }
        publishPhysicalSelection()
    }

    private fun physicalLosing(network: Network) {
        val before = physicalNetworks.current?.network ?: ProfileNetwork.Offline
        val losing = physicalNetworks.losing(network) ?: return
        if (defaultValidatedWifi == network) defaultValidatedWifi = null
        onPhysicalEvent(PhysicalNetworkEvent(SmartEvent.NetworkLosing, before,
            physicalNetworks.current?.network ?: ProfileNetwork.Offline, losing.network, losing.validated))
        publishPhysicalSelection()
    }

    private fun physicalLost(network: Network) {
        announcedPhysicalNetworks.remove(network)
        val before = physicalNetworks.current?.network ?: ProfileNetwork.Offline
        val lost = physicalNetworks.remove(network)
        if (defaultValidatedWifi == network) defaultValidatedWifi = null
        onPhysicalEvent(PhysicalNetworkEvent(SmartEvent.NetworkLost, before,
            physicalNetworks.current?.network ?: ProfileNetwork.Offline, lost?.network, lost?.validated))
        publishPhysicalSelection()
    }

    private fun publishPhysicalSelection() {
        val selected = physicalNetworks.selected
        val current = physicalNetworks.current
        val decision = Triple(selected, physicalNetworks.choice, physicalNetworks.alternative)
        if (lastChoice != decision) {
            onPhysicalEvent(PhysicalNetworkEvent(SmartEvent.NetworkChoice, lastSelectedTransport ?: ProfileNetwork.Offline,
                current?.network ?: ProfileNetwork.Offline, physicalNetworks.alternative, current?.validated,
                choice = physicalNetworks.choice, selectedCapabilities = current?.details))
            lastChoice = decision
        }
        lastSelectedTransport = current?.network
        scheduleReconsideration(physicalNetworks.reconsiderAt)
        if (upstream != selected) {
            upstream = selected
            upstreamRevision.incrementAndGet()
            onUnderlyingNetworksChanged(selected?.let { arrayOf(it) })
        }
        physicalLink?.invoke(selected, current?.details)
    }

    private fun scheduleReconsideration(at: Long?) {
        if (reconsiderAt == at) return
        reconsiderAt = at
        reconsiderJob?.cancel()
        reconsiderJob = at?.let { deadline ->
            scope.launch {
                delay((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                synchronized(this@NetworkMonitor) {
                    if (registered && reconsiderAt == deadline) {
                        reconsiderAt = null
                        reconsiderJob = null
                        physicalNetworks.reconsider()
                        publishPhysicalSelection()
                    }
                }
            }
        }
    }

    private fun handle(listener: ConnectivityManager.NetworkCallback, event: () -> Unit) =
        synchronized(this) { if (callback === listener) event() }

    private fun newCallback(): ConnectivityManager.NetworkCallback =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && physicalLink != null) {
            object : ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
                override fun onAvailable(network: Network) { handle(this) { announcedPhysicalNetworks.add(network) } }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    handle(this) { physicalChanged(network, caps) }
                }
                override fun onLosing(network: Network, maxMsToLive: Int) { handle(this) { physicalLosing(network) } }
                override fun onLost(network: Network) { handle(this) { physicalLost(network) } }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    handle(this) {
                        if (physicalLink == null) available(network) else announcedPhysicalNetworks.add(network)
                    }
                }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    handle(this) {
                        if (physicalLink == null) changed(network) else physicalChanged(network, caps)
                    }
                }
                override fun onLosing(network: Network, maxMsToLive: Int) {
                    handle(this) { if (physicalLink != null) physicalLosing(network) }
                }
                override fun onLost(network: Network) {
                    handle(this) { if (physicalLink == null) lost(network) else physicalLost(network) }
                }
            }
        }

    /** A VPN or unknown app default is ignored. The default is only a hint to check tunnel health. */
    private fun registerDefaultHint() {
        val listener = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                synchronized(this@NetworkMonitor) {
                    if (defaultCallback !== this) return
                    val next = network.takeIf { caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) }
                    val mobile = next?.takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) }
                    val oldMobile = defaultMobile
                    val wifi = next?.takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
                    if (appDefault == next && oldMobile == mobile && defaultValidatedWifi == wifi) return
                    defaultValidatedWifi = wifi
                    physicalNetworks.defaultWifiRecovered(wifi)
                    appDefault = next
                    defaultMobile = mobile
                    if (mobile != null && physicalNetworks.current?.network == ProfileNetwork.Wifi) {
                        onPhysicalEvent(PhysicalNetworkEvent(SmartEvent.NetworkChoice, ProfileNetwork.Wifi,
                            ProfileNetwork.Wifi, ProfileNetwork.Mobile,
                            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                            choice = PhysicalChoice.AndroidDefaultsToMobile))
                    }
                    publishPhysicalSelection()
                }
            }

            override fun onLost(network: Network) {
                synchronized(this@NetworkMonitor) {
                    if (defaultCallback === this && appDefault == network) {
                        appDefault = null
                        defaultMobile = null
                        defaultValidatedWifi = null
                        physicalNetworks.defaultWifiRecovered(null)
                        publishPhysicalSelection()
                    }
                }
            }
        }
        defaultCallback = listener
        try {
            connectivity.registerDefaultNetworkCallback(listener)
        } catch (error: RuntimeException) {
            defaultCallback = null
            LogUtil.w(AppConfig.TAG, "Unable to observe the app's default network for Smart Connect", error)
        }
    }

    /**
     * Starts watching. Safe to call more than once, only the first call registers.
     */
    @Synchronized
    fun register() {
        if (registered || !scope.isActive) return
        val listener = newCallback()
        callback = listener
        try {
            if (physicalLink != null) connectivity.registerNetworkCallback(request, listener)
            else connectivity.requestNetwork(request, listener)
            registered = true
            if (physicalLink != null && defaultCallback == null) registerDefaultHint()
        } catch (e: Exception) {
            callback = null
            LogUtil.e(AppConfig.TAG, "NetworkMonitor: Failed to register network callback", e)
            if (physicalLink != null) onPhysicalEvent(PhysicalNetworkEvent(
                SmartEvent.NetworkMonitorFailed, ProfileNetwork.Offline, ProfileNetwork.Offline, null, null))
        }
    }

    /** Request fresh location-sensitive capabilities after a permission change. */
    @Synchronized
    fun refreshWifiIdentity() {
        if (!scope.isActive) return
        val publish = physicalLink ?: return
        try {
            val listener = callback
            callback = null
            if (registered && listener != null) connectivity.unregisterNetworkCallback(listener)
            registered = false
            physicalNetworks.clear()
            physicalNetworks.defaultWifiRecovered(defaultValidatedWifi)
            scheduleReconsideration(null)
            lastChoice = null
            lastSelectedTransport = null
            announcedPhysicalNetworks.clear()
            upstream = null
            upstreamRevision.incrementAndGet()
            onUnderlyingNetworksChanged(null)
            publish(null, null)
            register()
        } catch (error: RuntimeException) {
            LogUtil.w(AppConfig.TAG, "NetworkMonitor: Could not refresh Wi-Fi identity", error)
        }
    }

    /**
     * Stops watching and drops the tracked state. Safe to call more than once.
     */
    @Synchronized
    fun unregister() {
        scope.coroutineContext[Job]?.cancel()
        handoverJob = null
        physicalNetworks.clear()
        announcedPhysicalNetworks.clear()
        val hint = defaultCallback
        defaultCallback = null
        appDefault = null
        defaultMobile = null
        defaultValidatedWifi = null
        if (hint != null) {
            try {
                connectivity.unregisterNetworkCallback(hint)
            } catch (error: RuntimeException) {
                LogUtil.w(AppConfig.TAG, "Unable to remove Smart Connect default-network callback", error)
            }
        }
        upstream = null
        upstreamRevision.incrementAndGet()
        val listener = callback
        callback = null
        if (!registered || listener == null) return
        registered = false
        try {
            connectivity.unregisterNetworkCallback(listener)
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "NetworkMonitor: Failed to unregister callback", e)
        }
    }

    private fun scheduleHandover(network: Network) {
        LogUtil.i(AppConfig.TAG, "NetworkMonitor: Upstream is now $network")
        handoverJob?.cancel()
        handoverJob = scope.launch {
            try {
                delay(HANDOVER_DEBOUNCE_MS)
                onHandover()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "NetworkMonitor: Failed to handle upstream change", e)
            }
        }
    }
}
