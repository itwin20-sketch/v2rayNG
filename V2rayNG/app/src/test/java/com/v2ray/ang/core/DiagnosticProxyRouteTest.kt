package com.v2ray.ang.core

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DiagnosticProxyRouteTest {
    private val port = 10808
    private val route = """
        {
          "inbounds":[{"tag":"socks","protocol":"socks","listen":"127.0.0.1","port":10808}],
          "outbounds":[
            {"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"vpn.example.com","port":443}]}},
            {"tag":"direct","protocol":"freedom"}
          ],
          "routing":{"rules":[{"inboundTag":["tun"],"outboundTag":"direct"}]}
        }
    """.trimIndent()

    @Test
    fun customProxyRequiresAProvableLoopbackRoute() {
        assertTrue(canUseDiagnosticProxy(route, port, custom = true))
        assertFalse(canUseDiagnosticProxy(route, port + 1, custom = true))
        assertFalse(canUseDiagnosticProxy(route.replace("127.0.0.1", "0.0.0.0"), port, custom = true))
        assertFalse(canUseDiagnosticProxy(route.replace("tun", "socks"), port, custom = true))
        assertFalse(canUseDiagnosticProxy(route.replace("vpn.example.com", "127.0.0.1"), port, custom = true))
        assertFalse(canUseDiagnosticProxy(route.replace("vless", "freedom"), port, custom = true))
    }
}
