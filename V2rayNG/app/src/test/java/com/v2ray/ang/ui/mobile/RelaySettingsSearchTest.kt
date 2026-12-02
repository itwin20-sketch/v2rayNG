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
}
