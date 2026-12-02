package com.v2ray.ang.ui.main

import com.v2ray.ang.ui.mobile.main.HomeBlock
import com.v2ray.ang.ui.mobile.main.HomeLayout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HomeLayoutTest {
    @Test
    fun `saved preferences restore order visibility and density`() {
        val layout = HomeLayout(compact = false, hidden = setOf(HomeBlock.Regions, HomeBlock.Diagnostics))
            .move(HomeBlock.Services.id, HomeBlock.Profiles.id)
        assertEquals(layout, HomeLayout.decode(layout.encode()))
    }

    @Test
    fun `existing order survives new and removed block identifiers`() {
        val restored = HomeLayout.decode("1|1|chart,services,legacy,chart|services,legacy")
        assertEquals(listOf(HomeBlock.Chart, HomeBlock.Services), restored.order.take(2))
        assertEquals(HomeBlock.entries.toSet(), restored.order.toSet())
        assertEquals(setOf(HomeBlock.Services), restored.hidden)
    }

    @Test
    fun `malformed preferences restore the default layout`() {
        assertEquals(HomeLayout(), HomeLayout.decode("0|missing"))
    }
}
