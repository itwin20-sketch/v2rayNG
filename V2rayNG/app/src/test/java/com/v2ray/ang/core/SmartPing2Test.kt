package com.v2ray.ang.core

import com.google.gson.Gson
import com.v2ray.ang.dto.DoctorSample
import com.v2ray.ang.dto.PING_HISTORY_WINDOW
import com.v2ray.ang.dto.PingFailure
import com.v2ray.ang.dto.PingHistorySample
import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.adaptiveTcpTimeout
import com.v2ray.ang.dto.proxyFailure
import com.v2ray.ang.dto.retainPingHistory
import com.v2ray.ang.dto.validPingUrl
import com.v2ray.ang.dto.entities.ServerAffiliationInfo
import com.v2ray.ang.ui.mobile.doctor.catalogConnectionScore
import com.v2ray.ang.ui.mobile.doctor.connectionScore
import com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy
import com.v2ray.ang.ui.mobile.main.ServerCandidate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SmartPing2Test {
    @Test
    fun staleSuccessSurvivesFirstFailureAndRemainsInConfirmedRecord() {
        val old = PingMeasurement(55, 1)
        val now = 90_000_000L
        val first = PingMeasurement.record(old, -1, now, PingFailure.Timeout)
        assertEquals(0L, first.delayMillis)
        assertEquals(55L, first.lastValidDelay)
        assertEquals(1L, first.lastValidAt)
        val confirmed = PingMeasurement.record(first, -1, now + 1, PingFailure.Timeout, confirmed = true)
        assertEquals(-1L, confirmed.delayMillis)
        assertEquals(55L, confirmed.lastValidDelay)
    }

    @Test
    fun adaptsTcpTimeoutAndUsesTheConfiguredBudgetForRetry() {
        assertEquals(650, adaptiveTcpTimeout(1500, 100, retry = false))
        assertEquals(1500, adaptiveTcpTimeout(1500, 100, retry = true))
        assertEquals(1500, adaptiveTcpTimeout(1500, null, retry = false))
    }

    @Test
    fun classifiesSupportedFailuresAndValidatesCustomHttps() {
        assertEquals(PingFailure.Dns, proxyFailure("lookup target: no such host"))
        assertEquals(PingFailure.Tcp, proxyFailure("dial tcp: connection refused"))
        assertEquals(PingFailure.Tls, proxyFailure("x509: invalid certificate"))
        assertEquals(PingFailure.Http, proxyFailure("invalid status: 503"))
        assertEquals(PingFailure.Timeout, proxyFailure("context deadline exceeded"))
        assertEquals(PingFailure.Unverified, proxyFailure("startup failed"))
        assertNull(validPingUrl("http://example.test/"))
        assertNull(validPingUrl("https://user@example.test/"))
        assertEquals("https://example.test/probe", validPingUrl(" https://example.test/probe "))
    }

    @Test
    fun scoresOnlyRecentEvidenceAndPersistsIndependentNetworkHistories() {
        val now = PING_HISTORY_WINDOW + 50_000
        val wifi = List(3) { PingHistorySample(now - it, 60) }
        val lte = List(2) { PingHistorySample(now - it, 100) } + PingHistorySample(1, 200)
        val affiliation = ServerAffiliationInfo(pingMeasurements = mapOf(
            "Wifi:Real" to PingMeasurement(60, now, history = wifi),
            "Mobile:Real" to PingMeasurement(100, now, history = lte),
        ))
        val gson = Gson()
        val restored = gson.fromJson(gson.toJson(affiliation), ServerAffiliationInfo::class.java)
        assertEquals(affiliation, restored)
        assertEquals(100, catalogConnectionScore(restored.pingMeasurements?.get("Wifi:Real")?.history, now))
        assertNull(catalogConnectionScore(restored.pingMeasurements?.get("Mobile:Real")?.history, now))
        assertEquals(16, retainPingHistory(List(50) { PingHistorySample(now - it, 25) }, now).size)
        assertEquals(96, connectionScore(wifi.map { DoctorSample(it.at, latency = it.delayMillis) },
            now, observedOutages = 2)?.value)
    }

    @Test
    fun reliabilityOrderKeepsUnknownScoresLastAndRoundTripsPreference() {
        val policy = ServerBrowserPolicy(sortByReliability = true)
        val input = listOf(
            ServerCandidate("unknown", "unknown", "", 0, null),
            ServerCandidate("low", "low", "", 10, null, score = 20),
            ServerCandidate("high", "high", "", 100, null, score = 90),
        )
        assertEquals(policy, ServerBrowserPolicy.decode(policy.encode()))
        assertEquals(listOf("high", "low", "unknown"), policy.filtered(input, false, null, "").map { it.guid })
    }
}
