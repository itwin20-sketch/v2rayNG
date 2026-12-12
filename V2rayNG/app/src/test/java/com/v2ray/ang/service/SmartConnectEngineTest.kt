package com.v2ray.ang.service

import com.v2ray.ang.core.CoreTransition
import com.v2ray.ang.ui.mobile.main.ConnectionProfiles
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.ProfileRules
import com.v2ray.ang.ui.mobile.main.ProfileServer
import com.v2ray.ang.ui.mobile.main.SmartProbe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SmartConnectEngineTest {
    @Test
    fun `loss of wifi uses already observed unvalidated LTE and return to wifi takes priority`() {
        val upstreams = PhysicalUpstreams<String, Unit>()
        upstreams.update("wifi", PhysicalCandidate(ProfileNetwork.Wifi, true, Unit))
        upstreams.update("lte", PhysicalCandidate(ProfileNetwork.Mobile, false, Unit))
        assertEquals("wifi", upstreams.selected)

        upstreams.remove("wifi")
        assertEquals("lte", upstreams.selected)
        assertFalse(requireNotNull(upstreams.current).validated)
        assertTrue(canEvaluateHandover(ProfileNetwork.Mobile, true, false, assigned = true))
        assertTrue(smartSwitchAllowed(false, false, false, false, true))

        upstreams.update("wifi-return", PhysicalCandidate(ProfileNetwork.Wifi, false, Unit))
        assertEquals("lte", upstreams.selected)
        upstreams.remove("lte")
        assertEquals("wifi-return", upstreams.selected)
    }

    @Test
    fun `loss leaves no upstream until LTE appears and capabilities update its state`() {
        val upstreams = PhysicalUpstreams<String, Unit>()
        upstreams.update("wifi", PhysicalCandidate(ProfileNetwork.Wifi, true, Unit))
        upstreams.remove("wifi")
        assertNull(upstreams.selected)
        assertNull(upstreams.current)
        assertFalse(canEvaluateHandover(ProfileNetwork.Offline, false, false, assigned = true))

        assertNull(upstreams.update("lte", PhysicalCandidate(ProfileNetwork.Mobile, false, Unit)))
        assertEquals("lte", upstreams.selected)
        assertFalse(canEvaluateHandover(ProfileNetwork.Mobile, true, false, assigned = false))
        val before = upstreams.update("lte", PhysicalCandidate(ProfileNetwork.Mobile, true, Unit))
        assertFalse(requireNotNull(before).validated)
        assertEquals("lte", upstreams.selected)
        assertTrue(canEvaluateHandover(ProfileNetwork.Mobile, true, requireNotNull(upstreams.current).validated, assigned = false))
    }

    @Test
    fun `loss of validation or a losing callback does not alone choose LTE`() {
        val upstreams = PhysicalUpstreams<String, Unit>()
        upstreams.update("wifi", PhysicalCandidate(ProfileNetwork.Wifi, true, Unit))
        upstreams.update("lte", PhysicalCandidate(ProfileNetwork.Mobile, true, Unit))
        upstreams.update("wifi", PhysicalCandidate(ProfileNetwork.Wifi, false, Unit))
        upstreams.losing("wifi")
        assertTrue(upstreams.wifiSuspect)
        assertEquals("wifi", upstreams.selected)
        assertEquals(PhysicalChoice.HoldingWifi, upstreams.choice)
    }

    @Test
    fun `confirmed failure waits for LTE and switches when it is usable`() {
        val upstreams = PhysicalUpstreams<String, Unit>()
        upstreams.update("wifi", PhysicalCandidate(ProfileNetwork.Wifi, false, Unit))
        assertFalse(upstreams.confirmWifiFailure("wifi"))
        upstreams.update("lte", PhysicalCandidate(ProfileNetwork.Mobile, false, Unit))
        assertEquals("wifi", upstreams.selected)
        assertEquals(PhysicalChoice.WaitingMobile, upstreams.choice)
        upstreams.update("lte", PhysicalCandidate(ProfileNetwork.Mobile, true, Unit))
        assertEquals("lte", upstreams.selected)
        assertEquals(PhysicalChoice.ConfirmedWifiFailure, upstreams.choice)
    }

    @Test
    fun `new validated default hint clears losing even when the alternate was never rejected`() {
        var clock = 0L
        val upstreams = PhysicalUpstreams<String, Unit> { clock }
        val wifi = PhysicalCandidate(ProfileNetwork.Wifi, true, Unit)
        upstreams.update("first", wifi)
        upstreams.update("lte", PhysicalCandidate(ProfileNetwork.Mobile, true, Unit))
        upstreams.confirmWifiFailure("first")
        upstreams.update("alternate", wifi)
        upstreams.losing("alternate")
        upstreams.remove("first")
        assertEquals(PhysicalChoice.WifiLosing, upstreams.choice)
        upstreams.defaultWifiRecovered("alternate")
        assertEquals(12_000L, upstreams.reconsiderAt)
        clock = 12_000L
        upstreams.reconsider()
        assertEquals("alternate", upstreams.selected)
    }

    @Test
    fun `wifi with a fluctuating signal cannot return before it stabilizes`() {
        var clock = 0L
        val upstreams = PhysicalUpstreams<String, Unit> { clock }
        fun wifi(signal: Int) = PhysicalCandidate(ProfileNetwork.Wifi, true, Unit, signal)
        upstreams.update("wifi", wifi(-82))
        upstreams.update("lte", PhysicalCandidate(ProfileNetwork.Mobile, true, Unit))
        assertTrue(upstreams.confirmWifiFailure("wifi"))
        upstreams.update("wifi", wifi(-75))
        assertEquals(PhysicalChoice.WifiWeak, upstreams.choice)
        upstreams.update("wifi", wifi(-65))
        assertEquals(12_000L, upstreams.reconsiderAt)
        clock = 9_000L
        upstreams.update("wifi", wifi(-80))
        assertNull(upstreams.reconsiderAt)
        clock = 12_000L
        upstreams.update("wifi", wifi(-65))
        clock = 23_999L
        upstreams.reconsider()
        assertEquals("lte", upstreams.selected)
        clock = 24_000L
        upstreams.reconsider()
        assertEquals("wifi", upstreams.selected)
        assertEquals(PhysicalChoice.StableWifiReturn, upstreams.choice)
    }

    @Test
    fun `auto follows wifi and mobile while fixed mode keeps its profile`() {
        val profiles = ConnectionProfiles()
        assertEquals(ProfileMode.Wifi, profiles.profile(ProfileNetwork.Wifi))
        assertEquals(ProfileMode.Mobile, profiles.profile(ProfileNetwork.Mobile))
        assertNull(profiles.profile(ProfileNetwork.Offline))
        assertEquals(ProfileMode.Wifi, profiles.copy(mode = ProfileMode.Wifi).profile(ProfileNetwork.Mobile))
    }

    @Test
    fun `unvalidated LTE can hand over but its queued start is discarded on return to wifi`() = runBlocking {
        val profiles = ConnectionProfiles(
            wifi = ProfileRules(primary = "wifi", reserves = listOf("wifi-backup")),
            mobile = ProfileRules(primary = "lte", reserves = listOf("lte-backup"), autoSelect = true),
        )
        val transition = CoreTransition()
        val nativeShutdown = CompletableDeferred<Unit>()
        val queued = CompletableDeferred<Unit>()
        val started = mutableListOf("wifi")
        var upstream = ProfileNetwork.Mobile
        var revision = 2L
        fun canStart(expected: ProfileNetwork, ticket: Long) =
            smartSwitchAllowed(false, false, false, false, isCurrentHandover(ticket, revision, expected == upstream))

        assertTrue(canEvaluateHandover(upstream, true, false, profiles.mobile.hasAssignedServers))
        assertFalse(canEvaluateHandover(upstream, false, false, true))
        assertFalse(canEvaluateHandover(upstream, true, false, false))
        val stale = async(Dispatchers.Default) {
            transition.reload(isCurrent = { canStart(ProfileNetwork.Mobile, 2) }) {
                queued.complete(Unit)
                runBlocking { nativeShutdown.await() }
                canStart(ProfileNetwork.Mobile, 2).also { allowed ->
                    if (allowed) started += requireNotNull(profiles.mobile.primary)
                }
            }
        }
        // Keep the blocked native transaction off the runBlocking event loop.
        queued.await()
        upstream = ProfileNetwork.Wifi
        revision = 3
        nativeShutdown.complete(Unit)
        assertFalse(stale.await())
        assertFalse(isCurrentHandover(1, revision, sameUpstream = true))
        assertTrue(transition.reload(isCurrent = { canStart(ProfileNetwork.Wifi, 3) }) {
            started += requireNotNull(profiles.wifi.primary)
            true
        })
        assertEquals(listOf("wifi", "wifi"), started)
    }

    @Test
    fun `assigned primaries from different subscriptions follow physical transport with auto selection disabled`() {
        val wifi = ProfileServer("wifi-guid", "Wi-Fi primary", "SE", subscriptionId = "kit")
        val mobile = ProfileServer("lte-guid", "LTE primary", "SE", subscriptionId = "quattro")
        val profiles = ConnectionProfiles(
            wifi = ProfileRules(primary = wifi.guid, autoSelect = false),
            mobile = ProfileRules(primary = mobile.guid, autoSelect = false),
        )
        val servers = listOf(wifi, mobile).associateBy(ProfileServer::guid)
        for ((protected, lockdown) in listOf(false to false, false to true, true to true, true to false)) {
            val chosen = listOf(ProfileNetwork.Wifi, ProfileNetwork.Mobile, ProfileNetwork.Wifi).mapNotNull { network ->
                val profile = requireNotNull(profiles.effectiveProfile(network, null))
                val rules = profiles.rules(profile)
                assertFalse(rules.smart.enabled)
                assertTrue(canEvaluateHandover(network, hasUpstream = true, validated = false, assigned = rules.hasAssignedServers))
                if (smartSwitchAllowed(false, false, protected, lockdown, true)) assignedHandoverServers(rules, servers).first()
                else null
            }
            assertEquals(if (protected && !lockdown) emptyList() else listOf(wifi.guid, mobile.guid, wifi.guid), chosen)
        }
    }

    @Test
    fun `reserves follow user order and stop at the budget`() {
        val plan = SmartSwitchPlan(listOf("primary", "first", "first", "second", "third"), 3)
        assertEquals("primary", plan.next())
        assertEquals("first", plan.next())
        assertEquals("second", plan.next())
        assertNull(plan.next())
        assertNull(plan.next())
    }

    @Test
    fun `paused stopped unprotected and superseded requests cannot switch`() {
        assertFalse(smartSwitchAllowed(held = true, paused = false, requireLockdown = true, lockdown = true, current = true))
        assertFalse(smartSwitchAllowed(held = false, paused = true, requireLockdown = true, lockdown = true, current = true))
        assertFalse(smartSwitchAllowed(held = false, paused = false, requireLockdown = true, lockdown = false, current = true))
        assertFalse(smartSwitchAllowed(held = false, paused = false, requireLockdown = true, lockdown = true, current = false))
    }

    @Test
    fun `stored 1_8_2 profiles default to normal handover and protected mode round trips`() {
        val profiles = com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
        val old = profiles.decode("""{"version":1,"wifi":{"primary":"wifi-guid"},"mobile":{"primary":"lte-guid"}}""")
        assertFalse(old.requireLockdown)
        assertEquals("wifi-guid", old.wifi.primary)
        assertEquals("lte-guid", old.mobile.primary)
        assertEquals(old.copy(requireLockdown = true), profiles.decode(profiles.encode(old.copy(requireLockdown = true))))
        assertFalse(smartSwitchAllowed(true, false, false, false, true))
        assertFalse(smartSwitchAllowed(false, true, false, false, true))
    }

    @Test
    fun `only repeated matching failures justify advancing to a reserve`() {
        assertFalse(confirmsSmartFailure(null, null))
        assertFalse(confirmsSmartFailure(SmartProbe.Dns, null))
        assertFalse(confirmsSmartFailure(SmartProbe.Dns, SmartProbe.Server))
        assertFalse(confirmsSmartFailure(SmartProbe.Healthy, SmartProbe.Healthy))
        assertTrue(confirmsSmartFailure(SmartProbe.Dns, SmartProbe.Dns))
    }

    @Test
    fun `slow native completion serializes retries and superseded work is discarded`() = runBlocking {
        val transition = CoreTransition()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = async(Dispatchers.Default) {
            transition.reload(isCurrent = { true }) {
                entered.complete(Unit)
                runBlocking { release.await() }
                true
            }
        }
        entered.await()
        val stale = async(start = CoroutineStart.UNDISPATCHED) { transition.reload(isCurrent = { false }) { error("superseded") } }
        assertFalse(stale.isCompleted)
        release.complete(Unit)
        assertEquals(true, first.await())
        assertFalse(stale.await())
    }
}

private fun smartSwitchAllowed(
    held: Boolean, paused: Boolean, requireLockdown: Boolean, lockdown: Boolean, current: Boolean,
): Boolean = smartSwitchBlock(held, paused, requireLockdown, VpnProtection(null, lockdown), current) == null
