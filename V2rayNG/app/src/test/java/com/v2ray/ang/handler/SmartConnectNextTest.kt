package com.v2ray.ang.handler

import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.PingMethod
import com.v2ray.ang.ui.mobile.main.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SmartConnectNextTest {
    private val now = 100_000_000L
    private val wifi = ProfileNetwork.Wifi
    private fun server(id: String, delay: Long, whenMeasured: Long = now, country: String = "SE") =
        ProfileServer(id, id, country, measurements = mapOf(PingMeasurement.key(wifi.name, PingMethod.Real) to
            PingMeasurement(delay, whenMeasured)))

    @Test
    fun `automatic reserve ranking isolates network and ignores stale tcp and single failure`() {
        val rows = listOf(server("primary", -1), server("slow", 250), server("down", -1),
            server("old", 1, 0), server("quick", 20),
            ProfileServer("tcp", "", null, measurements = mapOf(
                PingMeasurement.key("Wifi", PingMethod.Tcp) to PingMeasurement(1, now),
                PingMeasurement.key("Mobile", PingMethod.Real) to PingMeasurement(2, now))),
            ProfileServer("once", "", null, measurements = mapOf(
                PingMeasurement.key("Wifi", PingMethod.Real) to PingMeasurement(1, now, failedOnce = true)))
        ).associateBy { it.guid }
        val rules = ProfileRules(primary = "primary", reserves = rows.keys.drop(1), autoSelect = true)
        assertEquals(listOf("primary", "quick", "slow", "old", "tcp", "once", "down"),
            rules.ranked(rows, wifi, now).map { it.guid })
        assertEquals("tcp", rules.ranked(rows, ProfileNetwork.Mobile, now)[1].guid)
    }

    @Test
    fun `automatic choice uses fresh allowed real measurements and never replaces a removed assignment`() {
        val rows = listOf(server("valid", 30), server("stale", 5, 1), server("other", 1, country = "DE"))
            .associateBy { it.guid }
        val rules = ProfileRules(autoSelect = true, keepCountry = true, lastCountry = "SE")
        assertEquals(listOf("valid"), rules.ranked(rows, wifi, now).map { it.guid })
        assertTrue(rules.copy(primary = "removed").ranked(rows, wifi, now).isEmpty())
        assertTrue(rules.ranked(rows, ProfileNetwork.Mobile, now).isEmpty())
    }

    @Test
    fun `manual reserves retain explicit order even after confirmed failure`() {
        val rows = listOf(server("first", 250), server("down", -1), server("third", 10)).associateBy { it.guid }
        assertEquals(listOf("first", "down", "third"), ProfileRules(reserves = listOf("first", "down", "third"))
            .ranked(rows, wifi, now).map { it.guid })
    }

    @Test
    fun `losses of different types and handovers do not accumulate confirmation`() {
        val budget = RecoveryBudget()
        fun failure(reason: SmartProbe) = budget.unavailable(true, true, "a", listOf("a", "b"), SmartOptions(), reason)
        assertEquals(RecoveryAction.Observe, failure(SmartProbe.Dns))
        assertEquals(RecoveryAction.Observe, failure(SmartProbe.Request))
        budget.changedNetwork()
        assertEquals(RecoveryAction.Observe, failure(SmartProbe.Request))
        assertTrue(failure(SmartProbe.Request) is RecoveryAction.Retry)
        budget.stop()
        assertEquals(RecoveryAction.Observe, failure(SmartProbe.Request))
    }

    @Test
    fun `trusted rules persist and preserve legacy semantics`() {
        val legacy = ConnectionProfilesStorage.decode("""{"version":1,"trusted":["Home"]}""")
        assertEquals(TrustedWifiAction.NoAutoConnect, legacy.trustedAction(wifi, "Home"))
        val changed = legacy.copy(mode = ProfileMode.Mobile, trustedActions = mapOf("Home" to TrustedWifiAction.WifiProfile))
        val restored = ConnectionProfilesStorage.decode(ConnectionProfilesStorage.encode(changed))
        assertEquals(ProfileMode.Wifi, restored.effectiveProfile(wifi, "Home"))
        assertEquals(ProfileMode.Mobile, restored.effectiveProfile(wifi, null))
        assertNull(restored.copy(trustedEnabled = false).trustedAction(wifi, "Home"))
    }
}
