package com.v2ray.ang.ui.main

import com.v2ray.ang.ui.mobile.compose.compactLabel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CompactLabelTest {
    @Test
    fun onlyTrailingProtocolLabelsAreHidden() {
        assertEquals("Sweden 2", compactLabel("Sweden 2 | VLESS / TCP / reality"))
        assertEquals("AI · Berlin", compactLabel("AI · Berlin · grpc"))
        assertEquals("VLESS", compactLabel("VLESS"))
        assertEquals("London - 12", compactLabel("London - 12"))
    }
}
