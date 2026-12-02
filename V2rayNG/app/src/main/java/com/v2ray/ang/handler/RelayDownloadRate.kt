package com.v2ray.ang.handler

import kotlin.math.ceil

internal data class RelayDownloadEstimate(val bytesPerSecond: Double, val secondsLeft: Long?)

internal class RelayDownloadRate {
    private var previousAt: Long? = null
    private var previousBytes = 0L
    private var bytesPerSecond: Double? = null

    fun sample(loaded: Long, total: Long, now: Long): RelayDownloadEstimate? {
        val elapsed = previousAt?.let { now - it }
        if (elapsed == null) {
            previousAt = now
            previousBytes = loaded
            return null
        }
        if (elapsed >= 500) {
            val instantaneous = (loaded - previousBytes).coerceAtLeast(0) * 1000.0 / elapsed
            bytesPerSecond = bytesPerSecond?.let { it * 0.6 + instantaneous * 0.4 } ?: instantaneous
            previousAt = now
            previousBytes = loaded
        }
        val rate = bytesPerSecond?.takeIf { it > 0 } ?: return null
        val eta = if (total > loaded) ceil((total - loaded) / rate).toLong() else null
        return RelayDownloadEstimate(rate, eta)
    }
}
