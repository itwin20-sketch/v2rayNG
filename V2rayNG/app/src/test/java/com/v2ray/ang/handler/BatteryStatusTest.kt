package com.v2ray.ang.handler

import com.v2ray.ang.ui.mobile.openFirstBatterySetting
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BatteryStatusTest {
    @Test
    fun `missing data is not a reported unrestricted or disabled state`() {
        assertEquals(BatteryReadiness.Unknown, BatteryReadiness.from(null, false))
        assertEquals(BatteryReadiness.Unknown, BatteryReadiness.from(null, true))
        assertEquals(BatteryReadiness.Configured, BatteryReadiness.from(false, false))
        assertEquals(BatteryReadiness.Attention, BatteryReadiness.from(true, false))
        assertEquals(BatteryReadiness.Configured, BatteryReadiness.from(true, true))
    }

    @Test
    fun `VPN readback distinguishes no daemon from two disabled flags`() {
        for (alwaysOn in listOf(true, false)) {
            for (lockdown in listOf(true, false)) {
                assertEquals(BatteryVpnStatus(alwaysOn, lockdown),
                    BatteryVpnStatus.decode(BatteryVpnStatus.encode(alwaysOn, lockdown)))
            }
        }
        assertNull(BatteryVpnStatus.decode(0))
        assertNull(BatteryVpnStatus.decode(-1))
        assertNull(BatteryVpnStatus.decode(105))
    }

    @Test
    fun `unavailable settings fall back and stop after opening a screen`() {
        val attempted = mutableListOf<String>()
        assertTrue(openFirstBatterySetting(listOf("specific", "details", "unused")) {
            attempted.add(it)
            it == "details"
        })
        assertEquals(listOf("specific", "details"), attempted)
        assertFalse(openFirstBatterySetting(listOf("specific", "details")) { false })
    }
}
