package com.v2ray.ang.util

import com.v2ray.ang.dto.UrlContentRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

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

    @Test
    fun partialAndTruncatedResponsesDoNotReachTheSubscriptionParser() {
        val body = "first\nsecond\n"
        val length = "Content-Length: ${body.length}"
        val partial = assertThrows(SubscriptionHttpException::class.java) {
            fetchFromLoopback("206 Partial Content", "$length\r\nContent-Range: bytes 0-12/30", body)
        }
        assertEquals(206, partial.status)
        assertThrows(SubscriptionHttpException::class.java) {
            fetchFromLoopback("200 OK", "$length\r\nContent-Range: bytes 0-12/30", body)
        }
        assertThrows(IOException::class.java) {
            fetchFromLoopback("200 OK", "Content-Length: ${body.length + 10}", body)
        }
        assertEquals(body, fetchFromLoopback("200 OK", length, body))
    }

    private fun fetchFromLoopback(status: String, headers: String, body: String): String {
        return ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val writer = thread(isDaemon = true) {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val reader = socket.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) {
                        // Consume request headers before sending the synthetic response.
                    }
                    socket.getOutputStream().write("HTTP/1.1 $status\r\n$headers\r\nConnection: close\r\n\r\n$body".toByteArray())
                }
            }
            try {
                val request = UrlContentRequest(url = "http://127.0.0.1:${server.localPort}/", timeout = 5_000)
                HttpUtil.getUrlContentWithUserAgent(request, allowInsecure = false)
            } finally {
                writer.join(5_000)
            }
        }
    }
}
