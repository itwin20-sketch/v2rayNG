package com.v2ray.ang.ui.main

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.v2ray.ang.ui.mobile.compose.RelayAccent
import com.v2ray.ang.ui.mobile.compose.baseGlassPalette
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RelayAccentTest {
    @Test
    fun legacySelectionsRemainReadableWithoutRewritingPreferences() {
        val mappings = mapOf(
            "Standard" to RelayAccent.Lavender, "Graphite" to RelayAccent.Silver,
            "Amber" to RelayAccent.Amber, "Teal" to RelayAccent.Emerald,
            "Blue" to RelayAccent.SteelBlue, "Green" to RelayAccent.Emerald,
            "Purple" to RelayAccent.Raspberry,
        )
        mappings.forEach { (key, accent) -> assertEquals(accent, RelayAccent.fromStored(key)) }
        RelayAccent.entries.forEach { assertEquals(it, RelayAccent.fromStored(it.storageKey)) }
        assertEquals(RelayAccent.Lavender, RelayAccent.fromStored(null))
    }

    @Test
    fun allNineAccentTokensMeetTextContrastOnCatalogSurfaces() {
        assertEquals(9, RelayAccent.entries.size)
        for (dark in listOf(false, true)) {
            val palette = baseGlassPalette(dark)
            val buttonText = if (dark) palette.backdropTop else Color.White
            for (accent in RelayAccent.entries) {
                val color = accent.readableColor(dark)
                for (other in listOf(palette.surfaceTop, palette.surfaceBottom, buttonText)) {
                    val channels = listOf(color.luminance(), other.luminance()).sorted()
                    val ratio = (channels[1] + 0.05f) / (channels[0] + 0.05f)
                    assertTrue(ratio >= 4.5f, "${accent.name}: $ratio, dark=$dark")
                }
            }
        }
    }

    @Test
    fun retainedSwatchesKeepTheirOriginalValues() {
        assertEquals(0xFFA9A6D0, RelayAccent.Lavender.dark)
        assertEquals(0xFFADB8C2, RelayAccent.Silver.dark)
        assertEquals(0xFFD9B478, RelayAccent.Amber.dark)
    }
}
