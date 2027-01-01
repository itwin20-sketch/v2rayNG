package com.v2ray.ang.dto

import java.io.Serializable

/** Daemon-owned session identity and start time on Android's elapsed-realtime clock. */
data class VpnSession(val serverGuid: String, val startedAtElapsedMillis: Long) : Serializable {
    internal fun permitsMultihopStop(current: VpnSession?, activeGuid: String?, multihop: Boolean): Boolean =
        multihop && current == this && activeGuid == serverGuid

    internal fun permitsReconnect(current: VpnSession?, activeGuid: String?, stopTokenUnchanged: Boolean): Boolean =
        current == this && activeGuid == serverGuid && stopTokenUnchanged
}
