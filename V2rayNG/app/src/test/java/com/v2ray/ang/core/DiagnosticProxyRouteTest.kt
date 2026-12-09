package com.v2ray.ang.core

import com.v2ray.ang.AppConfig
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DiagnosticProxyRouteTest {
    private val port = AppConfig.PORT_SOCKS.toInt()
    private val route = """
        {
          "inbounds":[{"tag":"socks","protocol":"socks","listen":"127.0.0.1","port":$port}],
          "outbounds":[
            {"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"vpn.example.com","port":443}]}},
            {"tag":"direct","protocol":"freedom"}
          ],
          "routing":{"rules":[{"inboundTag":["tun"],"outboundTag":"direct"}]}
        }
    """.trimIndent()

    @Test
    fun `fixed HTTPS routing proves stock split presets and rejects a prior direct match`() {
        fun verify(rules: String, knownGoogle: Boolean = true) = smartHttpsRoute(
            """{"inbounds":[{"tag":"socks","protocol":"socks","listen":"127.0.0.1","port":20808}],"outbounds":[{"tag":"proxy","protocol":"vless"},{"tag":"direct","protocol":"freedom"}],"routing":{"rules":$rules}}""",
            20808,
        ) { knownGoogle }
        for (name in listOf("custom_routing_black", "custom_routing_white")) {
            val rules = java.io.File("src/main/assets", name).readText()
            assertEquals(SmartHttpsRoute.Proxy, verify(rules))
            assertEquals(SmartHttpsRoute.Rule, verify(rules, false))
        }
        assertEquals(SmartHttpsRoute.Proxy, verify("""[{"port":"53","outboundTag":"direct"},{"domain":["full:other.example"],"outboundTag":"direct"}]"""))
        assertEquals(SmartHttpsRoute.Rule, verify("""[{"domain":["full:www.gstatic.com"],"outboundTag":"direct"}]"""))
        assertEquals(SmartHttpsRoute.Rule, verify("""[{"ip":["geoip:private"],"outboundTag":"direct"}]"""))
        assertEquals(SmartHttpsRoute.Rule, verify("""[{"balancerTag":"other","outboundTag":"proxy"}]"""))
    }

    @Test
    fun dnsCaptureDoesNotBlockHttpsOnHevButUnrestrictedSocksRulesDo() {
        val dnsRoute = route.replace(
            """{"inboundTag":["tun"],"outboundTag":"direct"}""",
            """{"inboundTag":["socks"],"outboundTag":"dns-out","port":"53"}""",
        )
        assertTrue(canUseDiagnosticProxy(dnsRoute, port, custom = false))
        assertTrue(canUseDiagnosticProxy(dnsRoute, port, custom = true))
        assertFalse(canUseDiagnosticProxy(dnsRoute.replace("53", "53,443"), port, custom = false))
        assertFalse(canProbeSmartRoute(dnsRoute, setOf("socks")))
    }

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
