package com.v2ray.ang.core

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class StrictChainTest {
    private fun hop() = ProfileItem.create(EConfigType.VLESS).apply {
        remarks = "same name"
        server = "vpn.example"
        serverPort = "443"
        password = "00000000-0000-0000-0000-000000000001"
        network = "tcp"
        security = "reality"
    }

    @Test
    fun diagnosticRulesAreRestrictedToLoopbackAndNeverExposeProfileSecretsInTheReport() {
        val config = """{"inbounds":[{"tag":"socks","port":20808}],"outbounds":[
            {"tag":"proxy","protocol":"vless","settings":{"testSecret":"private-key-material"},
             "streamSettings":{"network":"tcp","security":"tls","sockopt":{"dialerProxy":"entry"}}},
            {"tag":"entry","protocol":"vless","streamSettings":{"network":"tcp","security":"reality"}},
            {"tag":"dns-out","protocol":"dns"}],
            "dns":{"servers":["https://1.1.1.1/dns-query"]},
            "routing":{"rules":[{"outboundTag":"proxy"},{"outboundTag":"dns-out"},{"outboundTag":"proxy"}]}}"""
        val route = checkNotNull(MultihopDiagnostics.inspect(config))
        assertEquals(false, route.summary.contains("private-key-material"))
        assertNull(MultihopDiagnostics.withProbe(config, route, true, 20808, "user", "secret"))
        val entry = checkNotNull(MultihopDiagnostics.withProbe(config, route, true, 20000, "user", "secret"))
        val chain = checkNotNull(MultihopDiagnostics.withProbe(entry, route, false, 20001, "user", "secret"))
        val loaded = com.google.gson.JsonParser.parseString(chain).asJsonObject
        val inbounds = loaded.getAsJsonArray("inbounds").drop(1).map { it.asJsonObject }
        inbounds.forEach {
            assertEquals("127.0.0.1", it["listen"].asString)
            assertEquals("secret", it.getAsJsonObject("settings").getAsJsonArray("accounts")[0].asJsonObject["pass"].asString)
        }
        val rules = loaded.getAsJsonObject("routing").getAsJsonArray("rules").map { it.asJsonObject }
        assertEquals(listOf("proxy", "entry", "proxy", "dns-out", "proxy"), rules.map { it["outboundTag"].asString })
        assertEquals("full:$SMART_HTTPS_HOST", rules[1].getAsJsonArray("domain")[0].asString)
        assertEquals("443", rules[1]["port"].asString)
        assertNull(MultihopDiagnostics.inspect(config.replace("dns-out", "direct")))
    }

    @Test
    fun strictRuntimeDiscardsDirectRulesAndRoutesDnsThroughExit() {
        val config = com.google.gson.Gson().fromJson(
            """{"inbounds":[{"tag":"socks"}],
            "outbounds":[{"tag":"proxy","protocol":"vless","streamSettings":{"sockopt":{"dialerProxy":"entry"}}},
            {"tag":"entry","protocol":"vless"},{"tag":"direct","protocol":"freedom"}],
            "routing":{"domainStrategy":"IPIfNonMatch","rules":[{"outboundTag":"direct","network":"tcp,udp"}]},
            "dns":{"servers":["localhost"]}}""",
            com.v2ray.ang.dto.V2rayConfig::class.java,
        )
        CoreConfigManager.applyStrictChainRouting(config)
        assertEquals(listOf("proxy", "entry", "dns-out"), config.outbounds.map { it.tag })
        assertEquals(listOf("proxy", "dns-out", "proxy"), config.routing.rules.map { it.outboundTag })
        assertEquals(listOf("https://1.1.1.1/dns-query"), config.dns?.servers)
        assertEquals("AsIs", config.routing.domainStrategy)
    }

    @Test
    fun disconnectOnlyAcceptsTheActiveMultihopSession() {
        val session = com.v2ray.ang.dto.VpnSession("chain", 100L)
        assertEquals(true, session.permitsMultihopStop(session, "chain", true))
        assertEquals(false, session.permitsMultihopStop(session.copy(startedAtElapsedMillis = 200L), "chain", true))
        assertEquals(false, session.permitsMultihopStop(session, "other", true))
        assertEquals(false, session.permitsMultihopStop(session, "chain", false))
    }

    @Test
    fun idsSurviveDuplicateNamesAndRenamingAndOrderIsExitFirst() {
        val profiles = mapOf("entry" to hop(), "exit" to hop())
        val ids = listOf("entry", "exit")
        assertEquals(listOf("exit", "entry"), resolveStrictChain(ids, profiles::get)?.map { it.guid })
        profiles.getValue("entry").remarks = "renamed"
        assertEquals(listOf("exit", "entry"), resolveStrictChain(ids, profiles::get)?.map { it.guid })
    }

    @Test
    fun missingDuplicateAndUnsupportedHopsNeverProducePartialChain() {
        val profiles = mutableMapOf("entry" to hop(), "exit" to hop())
        val ids = listOf("entry", "exit")
        assertNull(resolveStrictChain(listOf("entry", "entry"), profiles::get))
        profiles.getValue("exit").network = "xhttp"
        assertNull(resolveStrictChain(ids, profiles::get))
        profiles.remove("exit")
        assertNull(resolveStrictChain(ids, profiles::get))
        profiles["exit"] = hop()
        profiles.remove("entry")
        assertNull(resolveStrictChain(ids, profiles::get))
    }
}
