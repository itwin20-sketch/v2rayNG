package com.v2ray.ang.service

import com.v2ray.ang.R
import com.v2ray.ang.core.CoreServiceManager

/** The tile and widget run in the daemon process and read the same live state. */
internal enum class VpnSurfaceState(val label: Int, val action: Int, val icon: Int) {
    Connecting(R.string.dock_connecting, R.string.dock_connecting, R.drawable.ic_relay_status),
    Paused(R.string.relay_vpn_paused, R.string.relay_vpn_resume, R.drawable.ic_play_24dp),
    Connected(R.string.connection_connected_tv, R.string.notification_action_stop_v2ray, R.drawable.ic_stop_24dp),
    Disconnected(R.string.connection_not_connected, R.string.relay_widget_connect, R.drawable.ic_play_24dp);

    companion object {
        fun from(starting: Boolean, paused: Boolean, running: Boolean): VpnSurfaceState = when {
            starting -> Connecting
            paused -> Paused
            running -> Connected
            else -> Disconnected
        }

        fun current(): VpnSurfaceState = from(
            (CoreServiceManager.serviceControl?.get() as? CoreVpnService)?.isStartingConnection() == true,
            VpnPause.current() != null,
            CoreServiceManager.isRunningOrReloading(),
        )
    }
}
