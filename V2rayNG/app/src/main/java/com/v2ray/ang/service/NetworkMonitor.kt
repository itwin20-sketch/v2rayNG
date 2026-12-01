package com.v2ray.ang.service

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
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

internal data class PhysicalCandidate<T>(val network: ProfileNetwork, val validated: Boolean, val details: T)

internal class PhysicalUpstreams<K, T> {
    private val known = linkedMapOf<K, PhysicalCandidate<T>>()
    var selected: K? = null
        private set
    val current: PhysicalCandidate<T>? get() = selected?.let(known::get)

    fun update(key: K, candidate: PhysicalCandidate<T>): PhysicalCandidate<T>? =
        known.put(key, candidate).also { select() }

    fun remove(key: K): PhysicalCandidate<T>? = known.remove(key).also { select() }

    fun clear() { known.clear(); selected = null }

    private fun select() {
        val preferred = known.values.minByOrNull { it.network.preference() }?.network
        if (current == null || current?.network != preferred) selected = known.entries.firstOrNull { it.value.network == preferred }?.key
    }

    private fun ProfileNetwork.preference() = when (this) {
        ProfileNetwork.Wifi -> 0
        ProfileNetwork.Mobile -> 1
        ProfileNetwork.Other -> 2
        ProfileNetwork.Offline -> 3
    }
}

internal data class PhysicalNetworkEvent(
    val event: SmartEvent,
    val previous: ProfileNetwork,
    val current: ProfileNetwork,
    val observed: ProfileNetwork?,
    val validated: Boolean?,
    val time: Long = System.currentTimeMillis(),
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
    private val physicalNetworks = PhysicalUpstreams<Network, NetworkCapabilities>()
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

    fun matchesUpstream(network: Network?, expectedRevision: Long): Boolean {
        if (network == null || !isCurrentHandover(expectedRevision, revision, network == upstream)) return false
        val caps = connectivity.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            isCurrentHandover(expectedRevision, revision, network == upstream)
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
        val previous = physicalNetworks.update(network, PhysicalCandidate(transport, validated, caps))
        if (previous == null || previous.network != transport || previous.validated != validated) {
            val event = if (previous == null) SmartEvent.NetworkAvailable else SmartEvent.NetworkCapabilities
            onPhysicalEvent(PhysicalNetworkEvent(event, before,
                physicalNetworks.current?.network ?: ProfileNetwork.Offline, transport, validated))
        }
        publishPhysicalSelection()
    }

    private fun physicalLost(network: Network) {
        announcedPhysicalNetworks.remove(network)
        val before = physicalNetworks.current?.network ?: ProfileNetwork.Offline
        val lost = physicalNetworks.remove(network)
        onPhysicalEvent(PhysicalNetworkEvent(SmartEvent.NetworkLost, before,
            physicalNetworks.current?.network ?: ProfileNetwork.Offline, lost?.network, lost?.validated))
        publishPhysicalSelection()
    }

    private fun publishPhysicalSelection() {
        val selected = physicalNetworks.selected
        if (upstream != selected) {
            upstream = selected
            upstreamRevision.incrementAndGet()
            onUnderlyingNetworksChanged(selected?.let { arrayOf(it) })
        }
        physicalLink?.invoke(selected, physicalNetworks.current?.details)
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
                override fun onLost(network: Network) {
                    handle(this) { if (physicalLink == null) lost(network) else physicalLost(network) }
                }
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
