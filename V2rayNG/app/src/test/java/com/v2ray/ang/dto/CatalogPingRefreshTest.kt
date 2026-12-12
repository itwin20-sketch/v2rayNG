package com.v2ray.ang.dto

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CatalogPingRefreshTest {
    @Test
    fun `unchanged catalogs have no time based rebuild deadline`() {
        for (size in listOf(100, 300, 669, 1000)) {
            val deadlines = List(size) {
                nextCatalogPingChange(null, CatalogPingStatus.Unmeasured, null, now = 5_000)
            }
            assertEquals(Long.MAX_VALUE, deadlines.min())
        }
    }

    @Test
    fun `fresh success and confirmed failure expire at the catalog status boundary`() {
        for (delay in listOf(120L, -1L)) {
            val sample = PingMeasurement(delay, measuredAt = 1_000)
            val deadline = nextCatalogPingChange(sample, catalogPingStatus(sample, 2_000), null, 2_000)
            assertEquals(1_000 + PING_FRESHNESS_WINDOW, deadline)
            assertEquals(CatalogPingStatus.Stale, catalogPingStatus(sample, deadline))
        }
    }

    @Test
    fun `history expires after its inclusive end and future measurements become eligible`() {
        val history = listOf(PingHistorySample(1_000, 42))
        val now = 1_000 + PING_HISTORY_WINDOW
        assertEquals(now + 1, nextCatalogPingChange(null, CatalogPingStatus.Unmeasured, history, now))
        assertEquals(Long.MAX_VALUE, nextCatalogPingChange(null, CatalogPingStatus.Unmeasured, history, now + 1))

        val future = PingMeasurement(25, measuredAt = now + 60)
        assertEquals(now + 60, nextCatalogPingChange(future, catalogPingStatus(future, now), null, now))
    }
}
