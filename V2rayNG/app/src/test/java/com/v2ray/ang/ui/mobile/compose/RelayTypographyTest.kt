package com.v2ray.ang.ui.mobile.compose

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class RelayTypographyTest {
    @Test
    fun onlyFourValuesArePersistedAndOldBackupsDefaultToStandard() {
        assertEquals((85..130 step 5).toList(), RelayFontSize.entries.map { it.percent })
        RelayFontSize.entries.forEach { assertEquals(it, RelayFontSize.read(it.percent.toString())) }
        listOf(null, "0", "131", "invalid").forEach { assertEquals(RelayFontSize.Standard, RelayFontSize.read(it)) }
    }

    @Test
    fun relayMultiplierCombinesWithSystemTextConversionOnlyOnce() {
        val system = object : Density {
            override val density = 2f
            override val fontScale = 1.5f
            override fun TextUnit.toDp(): Dp = (value * value / 10f).dp
            override fun Dp.toSp(): TextUnit = kotlin.math.sqrt(value * 10f).sp
        }
        assertSame(system, system.withRelayFontSize(RelayFontSize.Standard))
        RelayFontSize.entries.forEach { option ->
            val scaled = system.withRelayFontSize(option)
            with(scaled) {
                val expectedDp = 40f * option.multiplier
                assertEquals(expectedDp, 20.sp.toDp().value, 0.001f)
                assertEquals(expectedDp * 2f, 20.sp.toPx(), 0.001f)
                assertEquals(20f, expectedDp.dp.toSp().value, 0.001f)
                assertEquals(96f, 48.dp.toPx(), 0.001f)
            }
        }
    }
}
