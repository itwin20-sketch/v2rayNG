package com.v2ray.ang.dto

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType

enum class PingMethod { Real, Tcp }

internal fun ProfileItem.supportsTcpPing(): Boolean {
    if (configType.isComplexType()) return false
    when (configType) {
        EConfigType.HYSTERIA, EConfigType.HYSTERIA2, EConfigType.WIREGUARD, EConfigType.MASQUE -> return false
        else -> Unit
    }
    return when (network?.lowercase()) {
        "kcp", "quic", "hysteria", "masque", "xdrive" -> false
        "xhttp" -> alpn.orEmpty().split(',').none { it.trim().startsWith("h3", ignoreCase = true) }
        else -> true
    }
}

data class PingMeasurement(
    val delayMillis: Long,
    val measuredAt: Long,
    val failedOnce: Boolean = false,
    val lastValidDelay: Long? = null,
    val lastValidAt: Long? = null,
) {
    fun isStale(now: Long): Boolean = failedOnce || now - measuredAt >= 86_400_000L || now < measuredAt

    companion object {
        internal fun key(network: String, method: PingMethod): String = "$network:${method.name}"

        fun record(previous: PingMeasurement?, delay: Long, now: Long): PingMeasurement {
            if (delay < 0 && previous?.failedOnce != true && previous?.delayMillis != -1L) {
                val lastValid = previous?.takeUnless { it.isStale(now) }?.delayMillis ?: 0L
                return PingMeasurement(lastValid, now, failedOnce = true,
                    lastValidDelay = previous?.delayMillis?.takeIf { it > 0 },
                    lastValidAt = previous?.takeIf { it.delayMillis > 0 }?.measuredAt)
            }
            return PingMeasurement(if (delay < 0) -1 else delay.coerceAtLeast(1), now)
        }
    }
}
