package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.Base64

class SubscriptionRefreshTest {
    private val first = "vless://11111111-1111-4111-8111-111111111111@first.example:443?type=tcp#First"
    private val second = "vless://22222222-2222-4222-8222-222222222222@second.example:443?type=tcp#Second"
    private val third = "vless://33333333-3333-4333-8333-333333333333@offline.invalid:443?type=tcp#Third"

    @Test
    fun `a truncated third entry prevents replacing the stored subscription`() {
        val body = "$first\n$second\n${third.substringBefore('?')}"
        assertNull(AngConfigManager.parseBatchProfiles(body, "sub", null, requireComplete = true))
        assertEquals(listOf("Second", "First"),
            AngConfigManager.parseBatchProfiles(body, "sub", null, requireComplete = false)?.map { it.remarks })

        val encoded = Base64.getEncoder().encodeToString(body.encodeToByteArray())
        for (payload in subscriptionPayloads(encoded) { Base64.getDecoder().decode(it).decodeToString() }) {
            assertNull(AngConfigManager.parseBatchProfiles(payload, "sub", null, requireComplete = true))
        }

        assertNull(AngConfigManager.parseBatchProfiles("$first\n$second\n<html>Provider unavailable</html>",
            "sub", null, requireComplete = true))
        assertNull(AngConfigManager.parseBatchProfiles("$first\n$second\n${third.replace(":443", "")}",
            "sub", null, requireComplete = true))
    }

    @Test
    fun `complete snapshots allow comments and apply the subscription filter`() {
        val filtered = AngConfigManager.parseBatchProfiles("#profile-title: test\n\n$first\n$second\n$third",
            "sub", "First|Third", requireComplete = true)
        assertEquals(listOf("Third", "First"), filtered?.map { it.remarks })
    }
}
