package com.v2ray.ang.util

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SubscriptionUrlPolicyTest {
    @Test
    fun acceptsLocalHttpAndRejectsLoopbackInOtherUrlParts() {
        for (url in listOf("http://127.0.0.1:8080/", "http://[::1]/", "http://192.168.1.1/")) {
            assertTrue(HttpUtil.isAllowedSubscriptionUrl(url.toHttpUrl(), false))
        }
        for (url in listOf("http://127.0.0.1@example.org/", "http://example.org/127.0.0.1", "http://127.0.0.1.example.org/")) {
            assertFalse(HttpUtil.isAllowedSubscriptionUrl(url.toHttpUrl(), false))
        }
    }

    @Test
    fun redirectsCannotExpandHttpPermissionOrDowngradeTls() {
        val lan = "http://192.168.1.1/".toHttpUrl()
        val remote = "http://example.org/".toHttpUrl()
        val tls = "https://example.org/".toHttpUrl()
        assertFalse(HttpUtil.isAllowedSubscriptionRedirect(lan, remote, false))
        assertTrue(HttpUtil.isAllowedSubscriptionRedirect(lan, remote, true))
        assertTrue(HttpUtil.isAllowedSubscriptionRedirect(lan, tls, false))
        assertFalse(HttpUtil.isAllowedSubscriptionRedirect(tls, lan, true))
    }
}
