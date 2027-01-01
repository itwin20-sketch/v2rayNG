package com.v2ray.ang.ui.mobile.compose

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RelayTabSwipeTest {
    @Test
    fun rejectsVerticalDiagonalAndShortGestures() {
        assertEquals(0, relaySwipeStep(20f, 160f, 56f, false))
        assertEquals(0, relaySwipeStep(90f, 80f, 56f, false))
        assertEquals(0, relaySwipeStep(55f, 0f, 56f, false))
    }

    @Test
    fun handlesBothDirectionsAndStopsAtTabEdges() {
        assertEquals(1, relaySwipeStep(-80f, 8f, 56f, false))
        assertEquals(-1, relaySwipeStep(-80f, 8f, 56f, true))
        for (size in listOf(3, 5)) {
            val tabs = (0 until size).toList()
            assertNull(adjacentRelayTab(tabs, 0, -1))
            assertNull(adjacentRelayTab(tabs, size - 1, 1))
            for (index in 0 until size - 1) {
                assertEquals(index + 1, adjacentRelayTab(tabs, index, 1))
                assertEquals(index, adjacentRelayTab(tabs, index + 1, -1))
            }
        }
    }
}
