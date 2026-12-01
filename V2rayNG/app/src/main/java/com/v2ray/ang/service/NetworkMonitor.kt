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
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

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
class NetworkMonitor(
    private val connectivity: ConnectivityManager,
    private val onUnderlyingNetworksChanged: (Array<Network>?) -> Unit,
    private val onHandover: suspend () -> Unit,
    private val physicalLink: ((Network?, NetworkCapabilities?) -> Unit)? = null,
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

    /**
     * Unfortunately registerDefaultNetworkCallback is going to return our VPN interface:
     * https://android.googlesource.com/platform/frameworks/base/+/dda156ab0c5d66ad82bdcf76cda07cbc0a9c8a2e
     *
     * This makes doing a requestNetwork with REQUEST necessary so that we don't get ALL possible networks that
     * satisfies default network capabilities but only THE default network. Unfortunately we need to have
     * android.permission.CHANGE_NETWORK_STATE to be able to call requestNetwork.
     *
     * Source: https://android.googlesource.com/platform/frameworks/base/+/2df4c7d/services/core/java/com/android/server/ConnectivityService.java#887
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
        trace("available")
        onUnderlyingNetworksChanged(arrayOf(network))
        if (physicalLink == null && previous != null && previous != network) scheduleHandover(network)
        if (physicalLink != null && previous != network) physicalLink.invoke(null, null)
    }

    private fun changed(network: Network, capabilities: NetworkCapabilities) {
        if (upstream != network) {
            trace("ignore-capabilities")
            return
        }
        trace("capabilities", capabilities)
        onUnderlyingNetworksChanged(arrayOf(network))
        physicalLink?.invoke(network, capabilities)
    }

    private fun lost(network: Network) {
        if (upstream != network) {
            trace("ignore-lost")
            return
        }
        upstreamRevision.incrementAndGet()
        trace("lost")
        if (physicalLink != null) upstream = null
        onUnderlyingNetworksChanged(null)
        physicalLink?.invoke(null, null)
    }

    fun matchesUpstream(network: Network?, expectedRevision: Long): Boolean =
        isCurrentHandover(expectedRevision, revision, network != null && network == upstream) &&
            network?.let(connectivity::getNetworkCapabilities)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) == true

    private fun trace(event: String, caps: NetworkCapabilities? = null) {
        if (physicalLink == null) return
        val transport = when {
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "wifi"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "mobile"
            else -> "unknown"
        }
        LogUtil.i(AppConfig.TAG, "SmartHandover callback=$event rev=$revision transport=$transport validated=${caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)}")
    }

    private fun newCallback(): ConnectivityManager.NetworkCallback =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && physicalLink != null) {
            object : ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
                override fun onAvailable(network: Network) { if (callback === this) available(network) }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (callback === this) changed(network, caps)
                }
                override fun onLost(network: Network) { if (callback === this) lost(network) }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { if (callback === this) available(network) }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (callback === this) changed(network, caps)
                }
                override fun onLost(network: Network) { if (callback === this) lost(network) }
            }
        }

    /**
     * Starts watching. Safe to call more than once, only the first call registers.
     */
    fun register() {
        if (registered) return
        val listener = newCallback()
        callback = listener
        try {
            connectivity.requestNetwork(request, listener)
            registered = true
        } catch (e: Exception) {
            callback = null
            LogUtil.e(AppConfig.TAG, "NetworkMonitor: Failed to request network", e)
        }
    }

    /** Request fresh location-sensitive capabilities after a permission change. */
    fun refreshWifiIdentity() {
        val publish = physicalLink ?: return
        try {
            val listener = callback
            callback = null
            if (registered && listener != null) connectivity.unregisterNetworkCallback(listener)
            registered = false
            upstreamRevision.incrementAndGet()
            publish(null, null)
            register()
        } catch (error: RuntimeException) {
            LogUtil.w(AppConfig.TAG, "NetworkMonitor: Could not refresh Wi-Fi identity", error)
        }
    }

    /**
     * Stops watching and drops the tracked state. Safe to call more than once.
     */
    fun unregister() {
        scope.coroutineContext[Job]?.cancel()
        handoverJob = null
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
