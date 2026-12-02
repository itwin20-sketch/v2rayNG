package com.v2ray.ang.core

import com.google.gson.Gson
import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.PingMethod
import com.v2ray.ang.dto.supportsTcpPing
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.dto.entities.ServerAffiliationInfo
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy
import com.v2ray.ang.ui.mobile.main.ServerCandidate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SmartPingTest {
    @Test
    fun `TCP skips UDP and opaque profiles and preserves Reality and TCP XHTTP`() {
        listOf(EConfigType.HYSTERIA, EConfigType.HYSTERIA2, EConfigType.WIREGUARD, EConfigType.MASQUE, EConfigType.CUSTOM)
            .forEach { assertFalse(ProfileItem(configType = it).supportsTcpPing()) }
        val vless = ProfileItem(configType = EConfigType.VLESS)
        assertTrue(vless.supportsTcpPing())
        vless.network = "xhttp"
        assertTrue(vless.supportsTcpPing())
        vless.alpn = "h3"
        assertFalse(vless.supportsTcpPing())
        vless.network = "kcp"
        assertFalse(vless.supportsTcpPing())
    }

    @Test
    fun `CUSTOM probe retains proxy outbounds without listeners and refuses a direct default`() {
        val valid = """{"inbounds":[{"port":20808}],"routing":{},"outbounds":[{"protocol":"vless"},{"protocol":"freedom"}]}"""
        val probe = CoreConfigManager.customPingConfig(valid)
        assertNotNull(probe)
        assertEquals("""{"outbounds":[{"protocol":"vless"},{"protocol":"freedom"}]}""", probe)
        assertNull(CoreConfigManager.customPingConfig("""{"outbounds":[{"protocol":"freedom"},{"protocol":"vless"}]}"""))
        assertNull(CoreConfigManager.customPingConfig("""{"outbounds":{}}"""))
    }

    @Test
    fun `a single failed retry keeps the previous delay stale and a second confirms failure`() {
        val previous = PingMeasurement(59, 1000)
        val retry = PingMeasurement.record(previous, -1, 2000)

        assertEquals(59L, retry.delayMillis)
        assertTrue(retry.isStale(2000))
        assertEquals(-1L, PingMeasurement.record(retry, -1, 3000).delayMillis)
        assertFalse(PingMeasurement.record(retry, 63, 3000).isStale(3000))
        assertTrue(previous.isStale(1000 + 86_400_000L))
        assertTrue(PingMeasurement.record(null, -1, 2000).failedOnce)
    }

    @Test
    fun `legacy data remains readable and every network and method has its own slot`() {
        val old = Gson().fromJson("""{"testDelayMillis":66}""", ServerAffiliationInfo::class.java)
        assertEquals(66L, old.testDelayMillis)
        assertTrue(old.pingMeasurements.orEmpty().isEmpty())
        val slots = listOf(ProfileNetwork.Wifi, ProfileNetwork.Mobile).flatMap { network ->
            PingMethod.entries.map { method -> PingMeasurement.key(network.name, method) }
        }
        assertEquals(4, slots.toSet().size)
    }

    @Test
    fun `availability sorting places a pinned unavailable server below unmeasured results`() {
        fun row(id: String, delay: Long) = ServerCandidate(id, id, "", delay, null)
        val policy = ServerBrowserPolicy(favorites = listOf("offline", "unknown", "online"), pinned = setOf("offline"))
        val rows = listOf(row("offline", -1), row("unknown", 0), row("online", 63))
        assertEquals(listOf("online", "unknown", "offline"),
            policy.filtered(rows, true, null, "", unavailableLast = true).map { it.guid })
        assertEquals(listOf("online", "unknown"),
            policy.copy(hideUnavailable = true).filtered(rows, true, null, "", unavailableLast = true).map { it.guid })
    }

    @Test
    fun `timeouts use method defaults and respect the supported range`() {
        assertEquals(1_000, SettingsManager.getPingTimeoutMillis(null, PingMethod.Tcp))
        assertEquals(24_000, SettingsManager.getPingTimeoutMillis(null, PingMethod.Real))
        assertEquals(5_000, SettingsManager.getPingTimeoutMillis("5", PingMethod.Real))
        assertEquals(30_000, SettingsManager.getPingTimeoutMillis("90", PingMethod.Real))
    }
}
