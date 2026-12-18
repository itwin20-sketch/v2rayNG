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
    fun smartHealthIngressPrecedesDirectRulesWithoutChangingUserRoutes() {
        val original = route.replace("""["tun"]""", """["tun","socks"]""")
        val transformed = requireNotNull(addSmartHealthIngress(original, 29999, "test-user", "test-secret"))
        val before = com.google.gson.JsonParser.parseString(original).asJsonObject
        val after = com.google.gson.JsonParser.parseString(transformed).asJsonObject
        val listener = after.getAsJsonArray("inbounds").last().asJsonObject
        assertEquals("127.0.0.1", listener["listen"].asString)
        assertEquals("http", listener["protocol"].asString)
        assertEquals("test-secret", listener.getAsJsonObject("settings").getAsJsonArray("accounts")[0].asJsonObject["pass"].asString)
        val rules = after.getAsJsonObject("routing").getAsJsonArray("rules")
        assertEquals("proxy", rules[0].asJsonObject["outboundTag"].asString)
        assertEquals(listener["tag"].asString, rules[0].asJsonObject.getAsJsonArray("inboundTag").single().asString)
        assertEquals(before.getAsJsonObject("routing").getAsJsonArray("rules").toList(), rules.drop(1))
        assertEquals(before.getAsJsonArray("outbounds"), after.getAsJsonArray("outbounds"))
    }

    @Test
    fun smartHealthRejectsDirectChainedAndConflictingRoutes() {
        for (invalid in listOf(
            route.replace("vless", "freedom"),
            route.replace("vless", """vless","proxySettings":{"tag":"direct"},"unused":""" + '"'),
            route.replace("tun", "relay-smart-health"),
        )) {
            assertEquals(null, addSmartHealthIngress(invalid, 29999, "u", "p"))
        }
        assertEquals(null, addSmartHealthIngress(route, 20808, "u", "p"))
        assertEquals(null, addSmartHealthIngress(route, 29999, "u", ""))
    }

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
