package com.v2ray.ang.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VpnPauseStateTest {
    @Test
    fun `new pause durations and existing manual pauses are supported`() {
        val now = 1234L
        assertEquals(now + 60_000L, VpnPauseState.deadline(1, now))
        assertEquals(now + 300_000L, VpnPauseState.deadline(5, now))
        assertEquals(now + 900_000L, VpnPauseState.deadline(15, now))
        assertEquals(now + 1_800_000L, VpnPauseState.deadline(30, now))
        assertEquals(now + 3_600_000L, VpnPauseState.deadline(60, now))
        assertNull(VpnPauseState.deadline(0, now))
        assertNull(VpnPauseState.deadline(61, now))
    }

    @Test
    fun `disconnect timer ignores superseded alarms and manual stop tokens`() {
        assertNull(VpnStopDeadline.elapsedDeadline(0, 1000))
        assertNull(VpnStopDeadline.elapsedDeadline(1441, 1000))
        assertEquals(901_000L, VpnStopDeadline.elapsedDeadline(15, 1000))
        val timer = VpnStopDeadline("new", 901_000, "before-stop")
        assertFalse(timer.isDue("old", 901_000, "before-stop"))
        assertFalse(timer.isDue("new", 900_999, "before-stop"))
        assertFalse(timer.isDue("new", 901_000, "after-stop"))
        assertTrue(timer.isDue("new", 901_000, "before-stop"))
    }

    @Test
    fun `UI surfaces share daemon state and show pause during teardown`() {
        assertEquals(VpnSurfaceState.Paused, VpnSurfaceState.from(starting = false, paused = true, running = true))
        assertEquals(VpnSurfaceState.Connecting, VpnSurfaceState.from(starting = true, paused = true, running = false))
        assertEquals(VpnSurfaceState.Connected, VpnSurfaceState.from(starting = false, paused = false, running = true))
        assertEquals(VpnSurfaceState.Disconnected, VpnSurfaceState.from(starting = false, paused = false, running = false))
    }

    @Test
    fun `only a due timer or a manual command for the same pause may resume`() {
        val timed = VpnPauseState("new", "server", 6000)
        val manual = timed.copy(deadline = null)
        assertFalse(timed.acceptsResume("old", automatic = true, now = 7000))
        assertFalse(timed.acceptsResume("new", automatic = true, now = 5999))
        assertTrue(timed.acceptsResume("new", automatic = true, now = 6000))
        assertTrue(timed.acceptsResume("new", automatic = true, now = 6000, startingToken = "old"))
        assertFalse(timed.acceptsResume("new", automatic = false, now = 6000, startingToken = "new"))
        assertFalse(manual.acceptsResume("new", automatic = true, now = 7000))
        assertTrue(manual.acceptsResume("new", automatic = false, now = 1000))
    }

    @Test
    fun `manual stop invalidates queued resume and system start is blocked during pause`() {
        val pause = VpnPauseState("new", "server", null)
        assertFalse(VpnPauseState.permitsStart(pause, null))
        assertFalse(VpnPauseState.permitsStart(pause, "old"))
        assertTrue(VpnPauseState.permitsStart(pause, "new"))
        assertFalse(VpnPauseState.permitsStart(null, "new"))
        assertTrue(VpnPauseState.permitsStart(null, null))
    }
}
