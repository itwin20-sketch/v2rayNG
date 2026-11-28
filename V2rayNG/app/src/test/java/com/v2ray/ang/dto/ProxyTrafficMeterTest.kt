package com.v2ray.ang.dto

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ProxyTrafficMeterTest {
    @Test
    fun `rates use the real interval and totals accumulate across samples`() {
        val meter = ProxyTrafficMeter(sessionId = 1L)

        assertEquals(
            ProxyTrafficSample(1L, 6_000L, 3_000L, 2_000L, 1_000L),
            meter.record(downlink = 6_000L, uplink = 3_000L, intervalMillis = 3_000L),
        )
        assertEquals(
            ProxyTrafficSample(1L, 16_000L, 3_000L, 2_500L, 0L),
            meter.record(downlink = 10_000L, uplink = 0L, intervalMillis = 4_000L),
        )
    }

    @Test
    fun `a new session starts with empty totals`() {
        val previous = ProxyTrafficMeter(sessionId = 1L)
        previous.record(downlink = 6_000L, uplink = 3_000L, intervalMillis = 3_000L)

        val current = ProxyTrafficMeter(sessionId = 2L)
        assertEquals(
            ProxyTrafficSample(2L, 0L, 0L, 0L, 0L),
            current.record(downlink = 0L, uplink = 0L, intervalMillis = 3_000L),
        )
    }
}
