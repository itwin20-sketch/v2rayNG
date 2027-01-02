package com.v2ray.ang.core

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.util.JsonUtil
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SelectorsTest {
    @Test fun normalize() {
        assertEquals(listOf("ai.example", "x.com"), Selectors.domains("AI.example, x.com\nAI.example"))
    }

    @Test fun rejectUnboundedRules() {
        listOf("", "regexp:.*", "https://x.com", "127.0.0.1", "x..com", "*.com", "com").forEach {
            assertNull(Selectors.domains(it))
        }
    }

    @Test fun domainBoundaries() {
        assertTrue(Selectors.overlaps(listOf("x.com"), listOf("a.x.com")))
        assertFalse(Selectors.overlaps(listOf("x.com"), listOf("ax.com")))
    }

    @Test fun lockdown() {
        assertEquals(AppConfig.TAG_BLOCKED, Selectors.target("direct", false) { error("lookup") })
        assertEquals(AppConfig.TAG_DIRECT, Selectors.target("direct", true) { error("lookup") })
    }

    @Test fun removedServerIsBlocked() {
        assertEquals(AppConfig.TAG_BLOCKED, Selectors.target("guid1", true) { null })
        assertEquals("server-guid2", Selectors.target("guid2", false) { "server-$it" })
    }

    @Test fun storageAndScope() {
        val group = RulesetItem(id = "AI", domain = listOf("example.com"), outboundTag = "guid")
        val restored = JsonUtil.fromJson(JsonUtil.toJson(listOf(group)), Array<RulesetItem>::class.java)!!.single()
        assertEquals(group, restored)
        val rule = Selectors.rule(restored, "server-guid")
        assertEquals(listOf("domain:example.com"), rule.domain)
        assertEquals(listOf("socks", "tun"), rule.inboundTag)
        assertEquals("1-52,54-65535", rule.port)
        assertEquals("server-guid", rule.outboundTag)
    }
}
