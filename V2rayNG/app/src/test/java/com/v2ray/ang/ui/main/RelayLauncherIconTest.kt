package com.v2ray.ang.ui.main

import com.v2ray.ang.ui.mobile.compose.LauncherResolution
import com.v2ray.ang.ui.mobile.compose.verifiedLauncherIcon
import com.v2ray.ang.ui.mobile.compose.RelayLauncherIcon
import com.v2ray.ang.ui.mobile.compose.launcherActivationOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RelayLauncherIconTest {
    @Test
    fun activatesTheSelectedAliasFirstForEveryChoiceIncludingOriginal() {
        val choices = RelayLauncherIcon.entries
        assertEquals(listOf("Original", "AquaGlass", "MonoWhite", "AmoledR", "GlassR", "CrystalTeal", "IceCrystal", "LiquidBlue", "LiquidGold", "FrozenOne", "FrozenTwo"), choices.map { it.name })
        for (selected in choices) {
            val ordered = launcherActivationOrder(choices, selected)
            assertEquals(selected, ordered.first())
            assertEquals(choices.filterNot { it == selected }, ordered.drop(1))
        }
    }
    @Test
    fun onlyAUniqueEnabledAliasWithTheRightResourceConfirmsTheChoice() {
        val pkg = "com.v2ray.ang.glass"
        for (icon in RelayLauncherIcon.entries) {
            val info = LauncherResolution(pkg, icon.alias, icon.artwork)
            assertEquals(icon, verifiedLauncherIcon(pkg, listOf(icon), listOf(info)))
            assertNull(verifiedLauncherIcon(pkg, emptyList(), listOf(info)))
            assertNull(verifiedLauncherIcon(pkg, listOf(icon), emptyList()))
            assertNull(verifiedLauncherIcon(pkg, listOf(icon), listOf(info, info)))
            assertNull(verifiedLauncherIcon(pkg, listOf(icon), listOf(info.copy(packageName = "com.v2ray.ang"))))
            assertNull(verifiedLauncherIcon(pkg, listOf(icon), listOf(info.copy(icon = 0))))
        }
    }

    @Test
    fun rejectsAnOldLauncherAliasEvenWhenTheNewComponentSettingIsEnabled() {
        val pkg = "com.v2ray.ang.glass"
        val original = RelayLauncherIcon.Original
        val selected = RelayLauncherIcon.AquaGlass
        val oldEntry = LauncherResolution(pkg, original.alias, original.artwork)
        val newEntry = LauncherResolution(pkg, selected.alias, selected.artwork)
        assertNull(verifiedLauncherIcon(pkg, listOf(selected), listOf(oldEntry)))
        assertNull(verifiedLauncherIcon(pkg, listOf(original, selected), listOf(newEntry)))
        assertNull(verifiedLauncherIcon(pkg, listOf(selected), listOf(newEntry.copy(icon = original.artwork))))
    }
}
