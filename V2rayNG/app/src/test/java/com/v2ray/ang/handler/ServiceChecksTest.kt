package com.v2ray.ang.handler

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ServiceChecksTest {
    @Test
    fun defaultEightIconsFollowTheRequestedOrderAndCategories() {
        val layout = ServiceLayout()
        assertEquals(2, layout.rows)
        assertEquals(
            listOf("telegram", "whatsapp", "instagram", "discord", "chatgpt", "gemini", "claude", "youtube"),
            layout.visible.map { it.id },
        )
        assertEquals(
            listOf(ServiceCategory.Communication, ServiceCategory.Ai, ServiceCategory.Video),
            layout.visible.map { it.category }.distinct(),
        )
    }

    @Test
    fun layoutRoundTripsAndRestoresFutureDefaultServices() {
        val custom = InternetService("custom-12345678-1234-1234-1234-123456789abc", "Example",
            "https://example.org/status", ServiceCategory.Custom)
        val layout = ServiceLayout(custom = listOf(custom)).normalized()
            .move("youtube", "whatsapp").toggleHidden("telegram").copy(rows = 1)
        assertEquals(layout, ServiceLayoutStorage.decode(ServiceLayoutStorage.encode(layout)))
        assertEquals(layout.custom, layout.reset().custom)
        assertTrue(layout.reset().hidden.isEmpty())
        assertEquals(ServiceLayout(), ServiceLayoutStorage.decode("unexpected"))
        val older = """{"version":1,"rows":1,"order":["whatsapp","missing","whatsapp"],"hidden":["missing"]}"""
        val restored = ServiceLayoutStorage.decode(older)
        assertEquals(8, restored.visible.size)
        assertEquals("whatsapp", restored.visible.first().id)
    }

    @Test
    fun customAddressesRequirePublicHttpsNamesWithoutSecrets() {
        assertEquals("https://example.com/status", ServiceCatalog.normalizeUrl("Example.COM:443/status"))
        assertEquals("https://xn--bcher-kva.de/", ServiceCatalog.normalizeUrl("https://bücher.de"))
        listOf(
            "http://example.com", "https://user:secret@example.com/", "https://example.com/?token=abc",
            "https://example.com/#secret", "https://127.1/", "https://[::1]/", "host.local",
            "https://example.com:8080/", "https://example.com\\@evil.org", "https://0x7f.0.0.1",
        ).forEach { assertNull(ServiceCatalog.normalizeUrl(it), it) }
    }

    @Test
    fun dnsAnswersRejectLocalAndReservedAddresses() {
        listOf("127.0.0.1", "0.0.0.0", "100.64.0.1", "10.0.0.1", "192.168.0.10", "198.18.1.1",
            "::1", "::ffff:127.0.0.1", "fc00::1", "fe80::1", "2001:db8::1", "2a00:xyz::1", "example.org",
        ).forEach { assertNull(publicDnsAddress(it), it) }
        assertNotNull(publicDnsAddress("8.8.8.8"))
        assertNotNull(publicDnsAddress("2606:4700:4700::1111"))
    }

    @Test
    fun httpCodesDistinguishReachabilityFromAWorkingService() {
        assertEquals(ServiceAvailability.Available, ServiceCheckResult.http(204, 100, 10).availability)
        assertEquals(ServiceIssue.Slow, ServiceCheckResult.http(200, 3000, 10).issue)
        assertEquals(ServiceIssue.Redirect, ServiceCheckResult.http(302, 100, 10).issue)
        assertEquals(ServiceIssue.AccessDenied, ServiceCheckResult.http(451, 100, 10).issue)
        assertEquals(ServiceIssue.RateLimited, ServiceCheckResult.http(429, 100, 10).issue)
        assertEquals(ServiceAvailability.Unavailable, ServiceCheckResult.http(503, 100, 10).availability)
    }

    @Test
    fun encryptedDnsStartsWithConnectOnLoopbackAndDoesNotFallback() {
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        ServerSocket(0, 4, loopback).use { proxy ->
            proxy.soTimeout = 5000
            val executor = Executors.newSingleThreadExecutor()
            try {
                val captured = executor.submit<List<List<String>>> {
                    List(2) {
                        proxy.accept().use { socket ->
                            socket.soTimeout = 4000
                            val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                            val headers = generateSequence { reader.readLine() }.takeWhile(String::isNotEmpty).toList()
                            socket.getOutputStream().write("HTTP/1.1 407 Proxy Authentication Required\r\n\r\n".toByteArray())
                            headers
                        }
                    }
                }
                val transport = ServiceCheckTransport(proxy.localPort, "Basic dGVzdDp0ZXN0")
                val result = runBlocking { transport.check(ServiceCatalog.defaults.first()) }
                assertEquals(ServiceAvailability.Unavailable, result.availability)
                assertEquals(ServiceIssue.Proxy, result.issue)
                assertEquals(407, result.code)
                for (headers in captured.get(6, TimeUnit.SECONDS)) {
                    assertEquals("CONNECT 8.8.8.8:443 HTTP/1.1", headers.first())
                    assertTrue("Proxy-Authorization: Basic dGVzdDp0ZXN0" in headers)
                    assertFalse(headers.any { "telegram" in it })
                }
            } finally {
                executor.shutdownNow()
            }
        }
    }

    @Test
    fun tunnelFactoryRejectsUnresolvedOrPrivateEndpoints() {
        val factory = LoopbackTunnelFactory(1, null)
        factory.createSocket().use { socket ->
            assertThrows(IOException::class.java) { socket.connect(InetSocketAddress("127.0.0.1", 443), 10) }
            assertThrows(IOException::class.java) {
                socket.connect(InetSocketAddress.createUnresolved("example.org", 443), 10)
            }
            assertFalse(socket.isConnected)
        }
    }
}
