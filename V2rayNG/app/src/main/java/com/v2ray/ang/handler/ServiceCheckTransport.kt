package com.v2ray.ang.handler

import com.google.gson.JsonParser
import com.v2ray.ang.dto.DoctorEgress
import com.v2ray.ang.vm.SmartProbeStage
import java.net.Inet4Address
import java.net.Inet6Address
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.SSLException
import kotlin.coroutines.resumeWithException

internal class ServiceCheckTransport(
    private val proxyPort: Int,
    private val proxyAuthorization: String?,
) {
    private val client = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .socketFactory(LoopbackTunnelFactory(proxyPort, proxyAuthorization))
        .protocols(listOf(Protocol.HTTP_1_1))
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()
    private val resolver = client(RESOLVER_HOST, listOf(InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8))))

    suspend fun check(service: InternetService): ServiceCheckResult {
        val start = System.nanoTime()
        val target = service.url.toHttpUrl()
        if (!target.isHttps || target.port != 443) return unavailable(ServiceIssue.Transport, null)
        val lookup = try {
            resolve(target.host)
        } catch (error: IOException) {
            val (issue, code) = classify(error, resolver = true)
            return unavailable(issue, code)
        }
        if (lookup.addresses.isEmpty()) return unavailable(lookup.issue ?: ServiceIssue.Dns, lookup.code)
        return try {
            client(target.host, lookup.addresses).fetch(Request.Builder().url(target).build()) { response ->
                val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
                ServiceCheckResult.http(response.code, elapsed, System.currentTimeMillis())
            }
        } catch (error: IOException) {
            val (issue, code) = classify(error, resolver = false)
            unavailable(issue, code)
        }
    }

    /** One HTTPS request. The mixed listener receives the fixed hostname and handles its DNS. */
    suspend fun checkSmartHttps(onStage: (SmartProbeStage) -> Unit): com.v2ray.ang.dto.DoctorSample? {
        val request = Request.Builder().url(com.v2ray.ang.AppConfig.DELAY_TEST_URL).build()
        val host = com.v2ray.ang.core.SMART_HTTPS_HOST
        if (!request.url.isHttps || request.url.host != host || request.url.port != 443) return null
        val start = System.nanoTime()
        return try {
            fixedHttpsClient.fetch(request) { response ->
                when (response.code) {
                    200, 204 -> com.v2ray.ang.dto.DoctorSample(System.currentTimeMillis(),
                        latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start))
                    in 300..399 -> {
                        onStage(SmartProbeStage.Redirect)
                        null
                    }
                    else -> com.v2ray.ang.dto.DoctorSample(System.currentTimeMillis(),
                        failure = com.v2ray.ang.dto.ProbeFailure.Other, stage = com.v2ray.ang.dto.DoctorStage.Https)
                }
            }
        } catch (error: IOException) {
            val (issue, status) = classify(error, resolver = false)
            onStage(when (issue) {
                ServiceIssue.Proxy -> smartProxyProbeStage(status)
                ServiceIssue.Dns -> SmartProbeStage.Dns
                ServiceIssue.Tcp -> SmartProbeStage.Tcp
                ServiceIssue.Tls -> SmartProbeStage.Tls
                ServiceIssue.Timeout -> SmartProbeStage.Timeout
                else -> SmartProbeStage.Transport
            })
            val failure = when (issue) {
                ServiceIssue.Proxy -> if (status in setOf(502, 503, 504)) com.v2ray.ang.dto.ProbeFailure.Other else return null
                ServiceIssue.Dns -> com.v2ray.ang.dto.ProbeFailure.Dns
                ServiceIssue.Tls -> com.v2ray.ang.dto.ProbeFailure.Tls
                ServiceIssue.Timeout -> com.v2ray.ang.dto.ProbeFailure.Timeout
                else -> com.v2ray.ang.dto.ProbeFailure.Other
            }
            com.v2ray.ang.dto.DoctorSample(System.currentTimeMillis(), failure = failure)
        }
    }

    private val fixedHttpsClient by lazy {
        client.newBuilder()
            .socketFactory(LoopbackTunnelFactory(proxyPort, proxyAuthorization, com.v2ray.ang.core.SMART_HTTPS_HOST))
            .dns { requested ->
                if (requested != com.v2ray.ang.core.SMART_HTTPS_HOST) throw UnknownHostException()
                // An address is required by OkHttp. The socket dials only loopback and sends the hostname.
                listOf(InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8)))
            }
            .retryOnConnectionFailure(false)
            .build()
    }

    /** Each request uses the same authenticated loopback-only transport as the service catalog. */
    suspend fun egress(): DoctorEgress = coroutineScope {
        val ipv4 = async { egressFamily("https://api.ipify.org/", 1) }
        val ipv6 = async { egressFamily("https://api6.ipify.org/", 28) }
        val geo = async { egressBody("https://api.ip.sb/geoip") }
        val v4 = ipv4.await()
        val v6 = ipv6.await()
        val geoDoc = geo.await()?.let { runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull() }
        val geoIp = publicDnsAddress(geoDoc?.get("ip")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty())?.hostAddress
        val country = geoDoc?.get("country_code")?.takeIf { it.isJsonPrimitive }?.asString
            ?.takeIf { it.matches(Regex("[A-Z]{2}")) && geoIp != null && geoIp in listOf(v4.first, v6.first) }
        DoctorEgress(v4.first, v6.first, country, true.takeIf { v4.second || v6.second })
    }

    private suspend fun egressFamily(url: String, type: Int): Pair<String?, Boolean> {
        val host = url.toHttpUrl().host
        val lookup = resolveType(resolver, host, type)
        val raw = egressBody(url, lookup.addresses)?.trim().orEmpty()
        val address = publicDnsAddress(raw)
        val expected = if (type == 1) address is Inet4Address else address is Inet6Address
        return address?.hostAddress?.takeIf { expected } to lookup.addresses.isNotEmpty()
    }

    private suspend fun egressBody(url: String, candidates: List<InetAddress>? = null): String? {
        val uri = url.toHttpUrl()
        val addresses = candidates ?: resolve(uri.host).addresses
        if (addresses.isEmpty()) return null
        return try {
            client(uri.host, addresses).fetch(Request.Builder().url(uri).build()) { response ->
                val source = response.body.source()
                if (response.isSuccessful && !source.request(4097)) source.readUtf8() else null
            }
        } catch (_: IOException) {
            null
        }
    }

    private data class Lookup(val addresses: List<InetAddress>, val issue: ServiceIssue? = null, val code: Int? = null)

    private suspend fun resolve(host: String): Lookup = coroutineScope {
        val a = async { resolveType(resolver, host, 1) }
        val aaaa = async { resolveType(resolver, host, 28) }
        val answers = listOf(a.await(), aaaa.await())
        val addresses = answers.flatMap(Lookup::addresses).distinct().take(6)
        if (addresses.isNotEmpty()) Lookup(addresses)
        else answers.firstOrNull { it.issue == ServiceIssue.Proxy }
            ?: answers.firstOrNull { it.issue == ServiceIssue.DnsResolver }
            ?: answers.first()
    }

    private suspend fun resolveType(resolver: OkHttpClient, host: String, type: Int): Lookup {
        val url = "https://dns.google/resolve".toHttpUrl().newBuilder()
            .addQueryParameter("name", host)
            .addQueryParameter("type", type.toString())
            .build()
        return try {
            resolver.fetch(Request.Builder().url(url).build()) { response ->
                if (!response.isSuccessful) return@fetch Lookup(emptyList(), ServiceIssue.DnsResolver, response.code)
                val source = response.body.source()
                if (source.request(MAX_DNS_BYTES + 1)) return@fetch Lookup(emptyList(), ServiceIssue.DnsResolver)
                val json = try {
                    JsonParser.parseString(source.readUtf8()).asJsonObject
                } catch (_: RuntimeException) {
                    return@fetch Lookup(emptyList(), ServiceIssue.DnsResolver)
                }
                val result = runCatching {
                    val rcode = json.get("Status").asInt
                    if (rcode != 0) return@runCatching Lookup(emptyList(), ServiceIssue.Dns, rcode)
                    val addresses = json.getAsJsonArray("Answer")?.toList().orEmpty().mapNotNull { record ->
                        val answer = record.asJsonObject
                        if (answer.get("type").asInt == type) publicDnsAddress(answer.get("data").asString) else null
                    }
                    Lookup(addresses, if (addresses.isEmpty()) ServiceIssue.Dns else null, rcode)
                }
                result.getOrElse { Lookup(emptyList(), ServiceIssue.DnsResolver) }
            }
        } catch (error: IOException) {
            val (issue, code) = classify(error, resolver = true)
            Lookup(emptyList(), issue, code)
        }
    }

    /**
     * OkHttp uses only the checked addresses and wraps the tunnel in TLS for the original hostname.
     * The socket factory is the sole dial path, including for the resolver itself.
     */
    private fun client(host: String, addresses: List<InetAddress>) = client.newBuilder()
        .dns { requested ->
            if (requested != host) throw UnknownHostException()
            addresses
        }
        .build()

    private fun classify(error: IOException, resolver: Boolean): Pair<ServiceIssue, Int?> {
        val causes = generateSequence<Throwable>(error) { it.cause?.takeUnless { cause -> cause === it } }.take(12).toList()
        val proxy = causes.filterIsInstance<LoopbackProxyException>().firstOrNull()
        if (proxy != null) return ServiceIssue.Proxy to proxy.status
        return when {
            causes.any { it is UnknownHostException } -> ServiceIssue.Dns
            causes.any { it is SSLException } -> ServiceIssue.Tls
            causes.any { it is SocketTimeoutException || (it is InterruptedIOException && it.message == "timeout") } ->
                ServiceIssue.Timeout
            causes.any { it is java.net.ConnectException || it is java.net.NoRouteToHostException } -> ServiceIssue.Tcp
            resolver -> ServiceIssue.DnsResolver
            else -> ServiceIssue.Transport
        } to null
    }

    private fun unavailable(issue: ServiceIssue, code: Int?) =
        ServiceCheckResult(ServiceAvailability.Unavailable, System.currentTimeMillis(), issue = issue, code = code)

    private companion object {
        const val RESOLVER_HOST = "dns.google"
        const val MAX_DNS_BYTES = 32_768L
    }
}

private suspend fun <T> OkHttpClient.fetch(request: Request, read: (Response) -> T): T =
    suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching { response.use(read) }
                continuation.resumeWith(result)
            }
        })
    }

internal fun smartProxyProbeStage(status: Int?): SmartProbeStage = when (status) {
    null -> SmartProbeStage.LocalProxy
    407 -> SmartProbeStage.ProxyAuthentication
    else -> SmartProbeStage.ProxyRejected
}

private val numericIp = Regex("[0-9a-fA-F:.]+")

/** Accept only public candidates, then dial that exact address to prevent rebinding. */
internal fun publicDnsAddress(text: String): InetAddress? {
    if (text.length !in 2..45 || !numericIp.matches(text)) return null
    val address = if (':' in text) {
        runCatching { InetAddress.getByName(text) }.getOrNull() ?: return null
    } else {
        val octets = text.split('.')
        if (octets.size != 4 || octets.any { it.isEmpty() || it.any { ch -> ch !in '0'..'9' } }) return null
        val parsed = octets.map { it.toIntOrNull()?.takeIf { byte -> byte in 0..255 } ?: return null }
        InetAddress.getByAddress(parsed.map(Int::toByte).toByteArray())
    }
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
        address.isSiteLocalAddress || address.isMulticastAddress
    ) return null
    val bytes = address.address.map { it.toInt() and 0xff }
    val (first, second, third) = bytes
    if (bytes.size == 4) {
        if (first == 0 || first >= 224 || (first == 100 && second in 64..127) ||
            (first == 192 && (second == 0 || (second == 88 && third == 99))) ||
            (first == 198 && (second in 18..19 || (second == 51 && third == 100))) ||
            (first == 203 && second == 0 && third == 113)
        ) return null
    } else {
        if (first !in 0x20..0x3f || (first == 0x20 && second == 0x02) ||
            (first == 0x20 && second == 0x01 && third == 0x0d && bytes[3] == 0xb8)
        ) return null
    }
    return address
}

private class LoopbackProxyException(val status: Int? = null) : IOException("Local VPN proxy unavailable")

internal class LoopbackTunnelFactory(
    private val proxyPort: Int,
    private val authorization: String?,
    private val fixedHost: String? = null,
) : SocketFactory() {
    override fun createSocket(): Socket = object : Socket(Proxy.NO_PROXY) {
        override fun connect(endpoint: SocketAddress?, timeout: Int) {
            val destination = endpoint as? InetSocketAddress ?: throw LoopbackProxyException()
            val address = destination.address?.hostAddress ?: throw LoopbackProxyException()
            val authority = when {
                fixedHost != null -> "$fixedHost:443"
                ':' in address -> "[$address]:443"
                else -> "$address:443"
            }
            if (proxyPort !in 1..65535 || destination.port != 443 ||
                publicDnsAddress(address) == null
            ) throw LoopbackProxyException()
            try {
                super.connect(InetSocketAddress(LOOPBACK, proxyPort), timeout)
                val previous = soTimeout
                soTimeout = 4000
                try {
                    val headers = buildString {
                        append("CONNECT $authority HTTP/1.1\r\nHost: $authority\r\n")
                        if (authorization != null) append("Proxy-Authorization: $authorization\r\n")
                        append("\r\n")
                    }
                    getOutputStream().apply { write(headers.toByteArray(Charsets.US_ASCII)); flush() }
                    val result = readConnectStatus(getInputStream())
                    if (result !in 200..299) throw LoopbackProxyException(result)
                } finally {
                    soTimeout = previous
                }
            } catch (error: IOException) {
                runCatching { close() }
                throw if (error is LoopbackProxyException) error else LoopbackProxyException().apply { initCause(error) }
            }
        }
    }

    override fun createSocket(host: String, port: Int): Socket = throw LoopbackProxyException()
    override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket = throw LoopbackProxyException()
    override fun createSocket(host: InetAddress, port: Int): Socket = throw LoopbackProxyException()
    override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket = throw LoopbackProxyException()

    private fun readConnectStatus(input: InputStream): Int {
        val buffer = StringBuilder()
        repeat(8192) {
            val byte = input.read()
            if (byte < 0) throw LoopbackProxyException()
            buffer.append(byte.toChar())
            if (buffer.endsWith("\r\n\r\n")) {
                val line = buffer.toString().substringBefore("\r\n").split(' ', limit = 3)
                if (line.firstOrNull() !in listOf("HTTP/1.0", "HTTP/1.1")) throw LoopbackProxyException()
                return line.getOrNull(1)?.toIntOrNull() ?: throw LoopbackProxyException()
            }
        }
        throw LoopbackProxyException()
    }

    private companion object {
        val LOOPBACK: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    }
}
