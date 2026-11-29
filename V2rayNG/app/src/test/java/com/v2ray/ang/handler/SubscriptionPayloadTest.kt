package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class SubscriptionPayloadTest {
    @Test
    fun decodedJsonAndUtf8NamesArePreserved() {
        val json = """{"remarks":"Резерв + 100%","outbounds":[{"protocol":"vless"}]}"""
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        val payloads = subscriptionPayloads(" \uFEFF" + encoded.chunked(20).joinToString("\r\n")) {
            Base64.getUrlDecoder().decode(it).decodeToString()
        }
        assertEquals("Резерв + 100%", customSubscriptionObjects(payloads.last()).single().get("remarks").asString)
        assertEquals(2, customSubscriptionObjects("[$json,$json]").size)
        assertEquals(1, customSubscriptionObjects("""{"tag":"Резерв","protocol":"trojan"}""").size)
    }

    @Test
    fun rejectsErrorBodiesAndIncompleteJsonBatches() {
        val good = """{"outbounds":[{"protocol":"vless"}]}"""
        assertTrue(customSubscriptionObjects("[$good,{}]").isEmpty())
        assertTrue(customSubscriptionObjects("""{"inbounds":[],"outbounds":[],"routing":{}}""").isEmpty())
        assertTrue(customSubscriptionObjects("<html>Application not supported</html>").isEmpty())
        assertTrue(isUnsupportedSubscriptionClient("""{"error":"Приложение не поддерживается"}"""))
        assertTrue(isUnsupportedSubscriptionClient("Application not supported."))
        assertFalse(isUnsupportedSubscriptionClient("""{"remarks":"Application not supported","outbounds":[{"protocol":"vless"}]}"""))
    }
}
