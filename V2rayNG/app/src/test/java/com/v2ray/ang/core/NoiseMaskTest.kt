package com.v2ray.ang.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NoiseMaskTest {
    @Test
    fun legacyNoiseKeepsDefaultPacketLengthAndDelay() {
        val mask = buildNoiseMaskItem(null, null, null, null, null)
        assertEquals("10-20", mask.rand)
        assertEquals("10-16", mask.delay)
        assertNull(mask.packet)
    }

    @Test
    fun fixedPacketIsSerializedWithoutRandomFields() {
        val mask = buildNoiseMaskItem("array", "26,43,60", "4-8", "10-20", "0-30")
        assertEquals("[26,43,60]", mask.packet.toString())
        assertNull(mask.rand)
        assertNull(mask.randRange)
        assertEquals("4-8", mask.delay)
    }

    @Test
    fun invalidPacketAndRangesDoNotReachXray() {
        val mask = buildNoiseMaskItem("hex", "ABC", "20-10", "0-9", "2-256")
        assertEquals("10-20", mask.rand)
        assertEquals("10-16", mask.delay)
        assertNull(mask.randRange)
        assertNull(mask.packet)
    }
}
