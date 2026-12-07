package com.v2ray.ang.dto

internal enum class CatalogPingStatus {
    Success, Stale, Unmeasured, Unverified, Unavailable;

    companion object {
        fun fromDelay(delay: Long): CatalogPingStatus = when {
            delay > 0 -> Success
            delay < 0 -> Unavailable
            else -> Unmeasured
        }
    }
}

/** Proxy measures the outbound route. Compare TCP latency only within its own success bucket. */
internal data class CatalogPingOrder(
    val status: CatalogPingStatus,
    val method: PingMethod,
    val delayMillis: Long,
) : Comparable<CatalogPingOrder> {
    override fun compareTo(other: CatalogPingOrder): Int = ordering.compare(this, other)

    companion object {
        private val ordering = compareBy<CatalogPingOrder> { it.status }
            .thenBy { if (it.status == CatalogPingStatus.Success) it.method else PingMethod.Real }
            .thenBy { if (it.status == CatalogPingStatus.Success) it.delayMillis else 0 }
    }
}

internal fun catalogPingStatus(
    sample: PingMeasurement?, now: Long, legacyDelay: Long = 0, unverified: Boolean = false,
): CatalogPingStatus = when {
    unverified || sample?.failure == PingFailure.Unverified -> CatalogPingStatus.Unverified
    sample == null -> if (legacyDelay > 0) CatalogPingStatus.Stale else CatalogPingStatus.Unmeasured
    sample.failedOnce && sample.lastValidDelay == null -> CatalogPingStatus.Unverified
    sample.delayMillis == 0L -> CatalogPingStatus.Unverified
    sample.isStale(now) -> CatalogPingStatus.Stale
    sample.delayMillis < 0 -> CatalogPingStatus.Unavailable
    else -> CatalogPingStatus.Success
}

internal fun catalogPingMeasurementKey(
    requested: String, tcp: String, measurements: Map<String, PingMeasurement>, attempt: RealPingResult?, supportsTcp: Boolean,
): String = if (requested != tcp && supportsTcp && measurements[requested] == null &&
    attempt?.measurementKey != requested && (measurements[tcp] != null || attempt?.measurementKey == tcp)
) tcp else requested

// The score's history window includes both endpoints. A sample leaves it on the next millisecond.
internal fun nextCatalogPingChange(
    sample: PingMeasurement?, status: CatalogPingStatus, history: List<PingHistorySample>?, now: Long,
): Long {
    var next = when {
        sample == null -> Long.MAX_VALUE
        status == CatalogPingStatus.Success || status == CatalogPingStatus.Unavailable ->
            sample.measuredAt + PING_FRESHNESS_WINDOW
        status == CatalogPingStatus.Stale && !sample.failedOnce && sample.measuredAt > now -> sample.measuredAt
        else -> Long.MAX_VALUE
    }
    history?.forEach { entry ->
        if (entry.delayMillis > 0 || entry.delayMillis == -1L) {
            val boundary = if (entry.at > now) entry.at else entry.at + PING_HISTORY_WINDOW + 1
            if (boundary > now) next = minOf(next, boundary)
        }
    }
    return next
}
