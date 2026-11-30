package com.v2ray.ang.service

import com.v2ray.ang.core.CoreTransition
import com.v2ray.ang.ui.mobile.main.ConnectionProfiles
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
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
    fun `auto follows wifi and mobile while fixed mode keeps its profile`() {
        val profiles = ConnectionProfiles()
        assertEquals(ProfileMode.Wifi, profiles.profile(ProfileNetwork.Wifi))
        assertEquals(ProfileMode.Mobile, profiles.profile(ProfileNetwork.Mobile))
        assertNull(profiles.profile(ProfileNetwork.Offline))
        assertEquals(ProfileMode.Wifi, profiles.copy(mode = ProfileMode.Wifi).profile(ProfileNetwork.Mobile))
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
        assertFalse(smartSwitchAllowed(held = true, paused = false, lockdown = true, current = true))
        assertFalse(smartSwitchAllowed(held = false, paused = true, lockdown = true, current = true))
        assertFalse(smartSwitchAllowed(held = false, paused = false, lockdown = false, current = true))
        assertFalse(smartSwitchAllowed(held = false, paused = false, lockdown = true, current = false))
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
