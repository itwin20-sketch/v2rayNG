package com.v2ray.ang.ui.main

import com.v2ray.ang.core.canProbeSmartRoute
import com.v2ray.ang.ui.mobile.main.ConnectionProfiles
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileRules
import com.v2ray.ang.ui.mobile.main.ProfileServer
import com.v2ray.ang.ui.mobile.main.ServerRegion
import com.v2ray.ang.ui.mobile.main.RecoveryAction
import com.v2ray.ang.ui.mobile.main.RecoveryBudget
import com.v2ray.ang.ui.mobile.main.SmartOptions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SmartConnectPolicyTest {
    private val options = SmartOptions(enabled = true, maxAttempts = 3)
    private val eligible = listOf("primary", "first", "second", "third")

    @Test
    fun offlineDoesNotSpendAttempts() {
        val budget = RecoveryBudget()
        assertEquals(RecoveryAction.Observe, budget.unavailable(true, true, "primary", eligible, options))
        repeat(10) {
            assertEquals(RecoveryAction.Offline, budget.unavailable(false, true, "primary", eligible, options))
        }
        assertEquals(RecoveryAction.Observe, budget.unavailable(true, true, "primary", eligible, options))
        assertEquals(RecoveryAction.Retry("primary", 2_000), budget.unavailable(true, true, "primary", eligible, options))
    }

    @Test
    fun triesAllowedServersOnceAndCapsAttempts() {
        val budget = RecoveryBudget()
        assertEquals(RecoveryAction.Observe, budget.unavailable(true, true, "primary", eligible, options))
        val permitted = eligible - "first"
        val servers = listOf("primary", "second", "third")
        servers.forEachIndexed { index, server ->
            val current = if (index == 0) "primary" else servers[index - 1]
            assertEquals(RecoveryAction.Retry(server, 2_000L shl index),
                budget.unavailable(true, true, current, permitted, options))
            budget.attempted(server)
        }
        assertEquals(RecoveryAction.Exhausted, budget.unavailable(true, true, "third", eligible, options))
        assertTrue(budget.healthy())
        assertFalse(budget.healthy())
        assertEquals(RecoveryAction.Observe, budget.unavailable(true, true, "third", eligible, options))
        assertEquals(RecoveryAction.Retry("third", 2_000), budget.unavailable(true, true, "third", eligible, options))
    }

    @Test
    fun excludesActiveServerWhenForbidden() {
        val budget = RecoveryBudget()
        val permitted = listOf("reserve")
        assertEquals(RecoveryAction.Observe, budget.unavailable(true, true, "excluded", permitted, options))
        assertEquals(RecoveryAction.Retry("reserve", 2_000), budget.unavailable(true, true, "excluded", permitted, options))
    }

    @Test
    fun requiresLockdownAndHonorsManualStop() {
        val budget = RecoveryBudget()
        assertEquals(RecoveryAction.Observe, budget.unavailable(true, false, "primary", eligible, options))
        assertEquals(RecoveryAction.ProtectionRequired, budget.unavailable(true, false, "primary", eligible, options))
        budget.stop()
        repeat(10) {
            assertEquals(RecoveryAction.Observe, budget.unavailable(true, true, "primary", eligible, options))
        }
    }

    @Test
    fun normalizesBatteryIntervalAndPersistsOptionsPerProfile() {
        val normal = options.copy(intervalSeconds = 3, maxAttempts = 99, saveBattery = false)
        assertEquals(15_000L, normal.intervalMillis(false))
        assertEquals(60_000L, normal.intervalMillis(true))
        assertEquals(9, SmartOptions(maxAttempts = 20).normalized().maxAttempts)
        val old = ConnectionProfilesStorage.decode("""{"version":1,"mode":"auto","wifi":{},"mobile":{}}""")
        assertFalse(old.rules(ProfileMode.Wifi).smart.enabled)
        val defaults = ConnectionProfiles()
        val updated = defaults.edit(ProfileMode.Wifi, defaults.wifi.copy(smart = options))
        val restored = ConnectionProfilesStorage.decode(ConnectionProfilesStorage.encode(updated))
        assertEquals(options, restored.rules(ProfileMode.Wifi).smart)
        assertFalse(restored.rules(ProfileMode.Mobile).smart.enabled)
    }

    @Test
    fun retriesRespectProfileCountriesAndRegions() {
        val countries = listOf("SE", "SE", "DE", "NL", "US", null)
        val servers = countries.mapIndexed { index, country -> ProfileServer("s$index", "Server", country) }
            .associateBy(ProfileServer::guid)
        val wifi = ProfileRules(primary = "s0", reserves = listOf("s2", "s1", "s4", "s5"),
            keepCountry = true, lastCountry = "SE", excludedRegions = setOf(ServerRegion.NorthAmerica))
        val mobile = ProfileRules(primary = "s2", reserves = listOf("s4", "s3", "s5"),
            excludedCountries = setOf("DE"), excludedRegions = setOf(ServerRegion.NorthAmerica))
        val wifiCandidates = wifi.candidates(servers).map(ProfileServer::guid)
        val mobileCandidates = mobile.candidates(servers).map(ProfileServer::guid)
        assertEquals(listOf("s0", "s1"), wifiCandidates)
        assertEquals(listOf("s3"), mobileCandidates)
        val budget = RecoveryBudget()
        budget.attempted("s0")
        budget.unavailable(true, true, "s0", wifiCandidates, options)
        assertEquals(RecoveryAction.Retry("s1", 4_000), budget.unavailable(true, true, "s0", wifiCandidates, options))
    }

    @Test
    fun nativeProbeRequiresVerifiedProxyRouting() {
        fun configuration(rules: String, protocol: String = "vless") = """
            {"outbounds":[{"tag":"proxy","protocol":"$protocol"},{"tag":"direct","protocol":"freedom"}],
             "routing":{"rules":[$rules]}}
        """.trimIndent()
        assertTrue(canProbeSmartRoute(configuration("""{"outboundTag":"proxy"}""")))
        assertTrue(canProbeSmartRoute(configuration("""{"outboundTag":"direct","inboundTag":["other"]}""")))
        assertTrue(canProbeSmartRoute(configuration("""{"outboundTag":"direct","network":"udp"}""")))
        assertFalse(canProbeSmartRoute(configuration("""{"outboundTag":"direct","domain":["www.gstatic.com"]}""")))
        assertFalse(canProbeSmartRoute(configuration("""{"balancerTag":"unverified"}""")))
        assertFalse(canProbeSmartRoute(configuration("", "freedom")))
    }
}
