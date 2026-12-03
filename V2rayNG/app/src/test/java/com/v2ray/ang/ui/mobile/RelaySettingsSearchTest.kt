package com.v2ray.ang.ui.mobile

import com.v2ray.ang.R
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RelaySettingsSearchTest {
    @Test
    fun rootContainsTwelveUniqueDestinationsAcrossFourGroups() {
        assertEquals(listOf(3, 1, 2, 6), settingsGroups.map { it.second.size })
        assertEquals(12, settingsGroups.flatMap { it.second }.distinct().size)
    }

    @Test
    fun settingsSearchMatchesLocalizedWordsAndRoutesToTheExistingControlGroup() {
        assertTrue(matchesRelaySetting("  ЦВЕТ  акцент ", "Цветовой акцент"))
        assertTrue(matchesRelaySetting("font size", "Font size"))
        assertFalse(matchesRelaySetting("font dns", "Font size"))
        val font = relaySettingsParameters.single { it.title == R.string.relay_font_size }
        assertEquals(RelaySettingsCategory.Personalization, font.category.settingsParent())
        assertEquals(RelaySettingsCategory.Advanced, RelaySettingsCategory.Core.settingsParent())
    }

    @Test
    fun advancedControlsRemainIndexedAtTheirNewDestination() {
        for (title in listOf(R.string.relay_fragment_search, R.string.title_pref_fragment_interval,
            R.string.title_pref_vpn_mtu, R.string.title_pref_vpn_dns, R.string.title_pref_socks_port,
            R.string.title_pref_mux_concurrency)) {
            val result = relaySettingsParameters.single { it.title == title }
            assertEquals(RelaySettingsCategory.Advanced, result.category.settingsParent())
        }
        assertEquals(R.string.title_pref_fragment_enabled, settingsAnchorFor(R.string.relay_fragment_search))
        assertTrue(matchesRelaySetting("фрагментация", "Фрагментация и Noise"))
    }

    @Test
    fun previewAndCatalogUseDifferentMinimumsForStandardAndCompactDensity() {
        assertEquals(48, com.v2ray.ang.ui.mobile.main.component.catalogRowHeight(true, true))
        assertEquals(60, com.v2ray.ang.ui.mobile.main.component.catalogRowHeight(false, true))
        assertEquals(64, com.v2ray.ang.ui.mobile.main.component.catalogRowHeight(false, false))
        assertEquals(0, com.v2ray.ang.ui.mobile.main.component.catalogRowVerticalPadding(true))
        assertEquals(4, com.v2ray.ang.ui.mobile.main.component.catalogRowVerticalPadding(false))
    }
}
