package com.v2ray.ang.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VpnPauseStateTest {
    @Test
    fun `timer offers the three requested durations and a manual pause`() {
        val now = 1234L
        assertEquals(now + 60_000L, VpnPauseState.deadline(1, now))
        assertEquals(now + 300_000L, VpnPauseState.deadline(5, now))
        assertEquals(now + 900_000L, VpnPauseState.deadline(15, now))
        assertNull(VpnPauseState.deadline(0, now))
    }

    @Test
    fun `only a due timer or a manual command for the same pause may resume`() {
        val timed = VpnPauseState("new", "server", 6000)
        val manual = timed.copy(deadline = null)
        assertFalse(timed.acceptsResume("old", automatic = true, now = 7000))
        assertFalse(timed.acceptsResume("new", automatic = true, now = 5999))
        assertTrue(timed.acceptsResume("new", automatic = true, now = 6000))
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
