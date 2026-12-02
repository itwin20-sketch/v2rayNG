package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RelayRoutingPresetsTest {
    @Test
    fun russiaDirectRunsBeforeVpnFallbackAndEditingChangesMode() {
        val rules = RelayRoutingPresets.rules(RelayRoutingMode.Russia)
        assertEquals(listOf("direct", "direct", "proxy"), rules.map { it.outboundTag })
        assertTrue(rules[0].domain.orEmpty().any { it.endsWith(":category-ru") })
        assertTrue(rules[1].ip.orEmpty().any { it.endsWith(":ru") })
        assertEquals(RelayRoutingMode.Russia, RelayRoutingPresets.mode(rules))
        rules[0].enabled = false
        assertEquals(RelayRoutingMode.Custom, RelayRoutingPresets.mode(rules))
    }
}
