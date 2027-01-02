package com.v2ray.ang.ui.mobile.compose

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RelayStyleTest {
    @Test
    fun liquidLayersKeepTextReadableAtAllThreeStops() {
        var count = 0
        for (dark in listOf(false, true)) for (accent in RelayAccent.entries) {
            for (opacity in listOf(55, 70, 90)) {
                val palette = styledGlassPalette(dark, RelayStyle.Liquid, accent, opacity)
                for (role in GlassTokens.entries) {
                    val alpha = role.tint(requireNotNull(palette.liquidOpacity))
                    assertTrue(alpha in 0.11f..0.46f)
                    assertTrue(role.tint(.55f) < role.tint(.7f) && role.tint(.7f) < role.tint(.9f))
                    val surface = palette.surfaceTop.copy(alpha = alpha).compositeOver(palette.backdropTop)
                    for (color in listOf(palette.foreground, palette.secondary, palette.accent)) {
                        val (lo, hi) = listOf(color.luminance(), surface.luminance()).sorted()
                        assertTrue((hi + .05f) / (lo + .05f) >= if (color == palette.accent) 3f else 4.5f)
                    }
                }
                count++
            }
        }
        assertEquals(54, count)
    }

    @Test
    fun liquidFillChangesAtBothEndsAndMidpoint() {
        for (dark in listOf(false, true)) {
            val fills = listOf(55, 72, 90).map { value ->
                val palette = styledGlassPalette(dark, RelayStyle.Liquid, RelayAccent.Amber, value)
                palette.liquidFill(palette.surfaceTop).alpha
            }
            assertTrue(fills[1] - fills[0] > 0.30f)
            assertTrue(fills[2] - fills[1] > 0.30f)
        }
    }

    @Test
    fun onlyLiquidUpdatesMaterialSurfacesWhenOpacityChanges() {
        for (style in RelayStyle.entries) for (dark in listOf(false, true)) {
            val low = styledGlassPalette(dark, style, RelayAccent.Amber, 55)
            val high = styledGlassPalette(dark, style, RelayAccent.Amber, 90)
            val changed = low.materialSurface(low.surfaceTop) != high.materialSurface(high.surfaceTop)
            assertEquals(style == RelayStyle.Liquid, changed)
        }
    }

    @Test
    fun classicPreservesPaletteAndUnknownSettingsDefaultToClassic() {
        assertEquals(RelayStyle.Classic, RelayStyle.read(null))
        assertEquals(RelayStyle.Classic, RelayStyle.read("unknown"))
        assertEquals(RelayStyle.Classic, RelayStyle.read("Frosted"))
        assertEquals(70, relayOpacity(null))
        assertEquals(55, relayOpacity(-1))
        assertEquals(90, relayOpacity(100))
        for (dark in listOf(false, true)) {
            for (accent in RelayAccent.entries) {
                assertEquals(baseGlassPalette(dark).copy(accent = accent.readableColor(dark)),
                    styledGlassPalette(dark, RelayStyle.Classic, accent))
            }
        }
        assertEquals(Color.Black, styledGlassPalette(true, RelayStyle.Amoled, RelayAccent.Amber).backdropBottom)
    }

    @Test
    fun stylesKeepAccentAndReadableMainText() {
        for (style in RelayStyle.entries) for (dark in listOf(false, true)) for (accent in RelayAccent.entries) {
            assertEquals(style, RelayStyle.read(style.name))
            val palette = styledGlassPalette(dark, style, accent)
            assertEquals(accent.readableColor(dark), palette.accent)
            for (background in listOf(palette.backdropTop, palette.backdropBottom, palette.surfaceTop, palette.surfaceBottom)) {
                val levels = listOf(background.luminance(), palette.foreground.luminance()).sorted()
                assertTrue((levels[1] + 0.05f) / (levels[0] + 0.05f) >= 4.5f, "$style $accent dark=$dark")
            }
        }
    }
}
