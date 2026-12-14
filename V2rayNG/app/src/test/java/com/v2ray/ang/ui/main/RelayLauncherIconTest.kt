package com.v2ray.ang.ui.main

import com.v2ray.ang.ui.mobile.compose.RelayLauncherIcon
import com.v2ray.ang.ui.mobile.compose.launcherActivationOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RelayLauncherIconTest {
    @Test
    fun activatesTheSelectedAliasFirstForEveryChoiceIncludingOriginal() {
        val choices = RelayLauncherIcon.entries
        assertEquals(7, choices.size)
        for (selected in choices) {
            val ordered = launcherActivationOrder(choices, selected)
            assertEquals(selected, ordered.first())
            assertEquals(choices.filterNot { it == selected }, ordered.drop(1))
        }
    }
}
