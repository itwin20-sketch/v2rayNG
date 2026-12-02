package com.v2ray.ang.ui.mobile.base

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SmartLockTest {
    @Test
    fun coldStartAndBackgroundTimeoutRequireAuthentication() {
        assertFalse(shouldLockOnEntry(-1, null, 0))
        assertTrue(shouldLockOnEntry(15, null, 0))
        assertTrue(shouldLockOnEntry(0, 1000, 1000))
        for (minutes in listOf(1, 5, 15)) {
            val due = 1000L + minutes * 60_000L
            assertFalse(shouldLockOnEntry(minutes, 1000L, due - 1))
            assertTrue(shouldLockOnEntry(minutes, 1000L, due))
        }
    }
}
