package com.v2ray.ang.ui.mobile.main

import com.v2ray.ang.dto.CatalogPingStatus
import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.PingMethod
import com.v2ray.ang.dto.RealPingResult

internal fun ServerCandidate.withLivePing(
    result: RealPingResult, key: String, previous: PingMeasurement?, tcpKey: String,
): ServerCandidate {
    if (result.measurementKey != key || result.measuredAt < (previous?.measuredAt ?: 0)) return this
    val status = when {
        result.unverified -> CatalogPingStatus.Unverified
        result.delayMillis > 0 -> CatalogPingStatus.Success
        result.delayMillis < 0 -> CatalogPingStatus.Unavailable
        previous != null -> CatalogPingStatus.Stale
        else -> return this
    }
    return copy(
        delay = result.delayMillis,
        pingStatus = status,
        pingMethod = if (key == tcpKey) PingMethod.Tcp else PingMethod.Real,
    )
}
