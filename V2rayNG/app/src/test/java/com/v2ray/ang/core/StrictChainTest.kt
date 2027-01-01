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
