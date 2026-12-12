package com.v2ray.ang.dto

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType

enum class PingMethod { Real, Tcp }

enum class PingFailure { Dns, Tcp, Tls, Http, Timeout, Unverified }

internal fun adaptiveTcpTimeout(ceiling: Int, previous: Long?, retry: Boolean): Int =
    if (retry || previous == null) ceiling
    else (previous.coerceIn(1, ceiling.toLong()) * 4 + 250).coerceIn(500L, ceiling.toLong()).toInt()

internal fun validPingUrl(raw: String?): String? = raw?.trim()?.takeIf { value ->
    value.length <= 2048 && runCatching {
        val uri = java.net.URI(value)
        uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.userInfo == null &&
            uri.fragment == null && (uri.port == -1 || uri.port in 1..65535)
    }.getOrDefault(false)
}

internal fun proxyFailure(message: String): PingFailure {
    val error = message.lowercase(java.util.Locale.ROOT)
    return when {
        "deadline exceeded" in error || "timeout" in error || "timed out" in error -> PingFailure.Timeout
        "no such host" in error || "dns lookup" in error -> PingFailure.Dns
        "tls:" in error || "x509:" in error -> PingFailure.Tls
        "status code" in error || "unexpected status" in error || "invalid status:" in error -> PingFailure.Http
        "dial tcp" in error && ("connection refused" in error || "no route to host" in error) -> PingFailure.Tcp
        else -> PingFailure.Unverified
    }
}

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

data class PingHistorySample(val at: Long, val delayMillis: Long)

internal const val PING_FRESHNESS_WINDOW = 86_400_000L
internal const val PING_HISTORY_WINDOW = 7 * 86_400_000L

internal fun retainPingHistory(history: List<PingHistorySample>, now: Long): List<PingHistorySample> =
    history.filter { it.at in (now - PING_HISTORY_WINDOW)..now && (it.delayMillis > 0 || it.delayMillis == -1L) }
        .distinctBy(PingHistorySample::at).sortedBy(PingHistorySample::at).takeLast(16)

data class PingMeasurement(
    val delayMillis: Long,
    val measuredAt: Long,
    val failedOnce: Boolean = false,
    val lastValidDelay: Long? = null,
    val lastValidAt: Long? = null,
    val failure: PingFailure? = null,
    val history: List<PingHistorySample>? = null,
) {
    fun isStale(now: Long): Boolean = failedOnce || now - measuredAt >= PING_FRESHNESS_WINDOW || now < measuredAt

    companion object {
        internal fun key(network: String, method: PingMethod): String = "$network:${method.name}"

        fun record(previous: PingMeasurement?, delay: Long, now: Long, failure: PingFailure? = null, confirmed: Boolean = false): PingMeasurement {
            val lastDelay = previous?.delayMillis?.takeIf { it > 0 } ?: previous?.lastValidDelay
            val lastAt = previous?.lastValidAt ?: previous?.takeIf { it.delayMillis > 0 }?.measuredAt
            val matchingFailure = previous != null && previous.failure == failure &&
                now - previous.measuredAt in 0 until 86_400_000L &&
                (previous.failedOnce || previous.delayMillis == -1L)
            if (delay < 0 && !confirmed && !matchingFailure) {
                val displayed = previous?.takeUnless { it.isStale(now) }?.delayMillis?.coerceAtLeast(0) ?: 0L
                return PingMeasurement(displayed, now, failedOnce = true,
                    lastValidDelay = lastDelay, lastValidAt = lastAt, failure = failure)
            }
            return if (delay < 0) PingMeasurement(-1, now, lastValidDelay = lastDelay, lastValidAt = lastAt, failure = failure)
            else PingMeasurement(delay.coerceAtLeast(1), now)
        }
    }
}
