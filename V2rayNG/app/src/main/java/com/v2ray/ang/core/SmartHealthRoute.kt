package com.v2ray.ang.core

import com.google.gson.JsonParser
import com.v2ray.ang.AppConfig

private val smartProxyProtocols = setOf("vless", "vmess", "trojan", "shadowsocks", "socks",
    "http", "wireguard", "hysteria", "hysteria2", "masque")

/** Native HTTP checks have no inbound tag. Accept only configurations that guarantee a proxy route. */
internal fun canProbeSmartRoute(config: String, inboundTags: Set<String> = emptySet()): Boolean =
    canProbeRoute(config, inboundTags, diagnosticHttps = false)

private fun canProbeRoute(config: String, inboundTags: Set<String>, diagnosticHttps: Boolean): Boolean = runCatching {
    val root = JsonParser.parseString(config).asJsonObject
    val outbounds = root.getAsJsonArray("outbounds") ?: return false
    val primary = outbounds.firstOrNull()?.asJsonObject ?: return false
    if (primary.get("tag")?.asString != AppConfig.TAG_PROXY ||
        primary.get("protocol")?.asString !in smartProxyProtocols
    ) return false
    if (outbounds.count { it.asJsonObject.get("tag")?.asString == AppConfig.TAG_PROXY } != 1) return false
    val rules = root.getAsJsonObject("routing")?.getAsJsonArray("rules") ?: return true
    rules.all { entry ->
        val rule = entry.asJsonObject
        rule.getAsJsonArray("inboundTag")?.takeIf { it.size() > 0 }?.none { it.asString in inboundTags } == true ||
            rule.get("network")?.asString == "udp" ||
            (diagnosticHttps && rule.get("port")?.asString == "53") ||
            (rule.get("outboundTag")?.asString == AppConfig.TAG_PROXY && !rule.has("balancerTag"))
    }
}.getOrDefault(false)


/** The service verifier uses the active daemon configuration and opens only its loopback listener. */
internal fun canUseDiagnosticProxy(config: String, port: Int, custom: Boolean): Boolean = runCatching {
    if (port !in 1..65535 || !canProbeRoute(config, setOf("socks"), diagnosticHttps = true)) return false
    val root = JsonParser.parseString(config).asJsonObject
    val inbounds = root.getAsJsonArray("inbounds").map { it.asJsonObject }
    val listener = (if (custom) inbounds.singleOrNull { it.get("tag")?.asString == "socks" }
        else inbounds.firstOrNull { it.get("tag")?.asString == "socks" && it.get("port")?.asInt == port }) ?: return false
    if (listener.get("protocol")?.asString != "socks" || listener.get("port")?.asInt != port) return false
    if (!custom) return true
    if (listener.get("listen")?.asString != "127.0.0.1" ||
        inbounds.count { it.get("port")?.asString == port.toString() } != 1 || root.has("reverse")
    ) return false

    // For custom configurations require an unchained upstream of a recognized proxy protocol.
    val proxy = root.getAsJsonArray("outbounds").first().asJsonObject
    val settings = proxy.getAsJsonObject("settings") ?: return false
    val endpoints = when (proxy.get("protocol")?.asString) {
        "vless", "vmess" -> settings.getAsJsonArray("vnext")
        "trojan", "shadowsocks" -> settings.getAsJsonArray("servers")
        else -> null
    } ?: return false
    if (proxy.has("proxySettings") ||
        proxy.getAsJsonObject("streamSettings")?.getAsJsonObject("sockopt")?.has("dialerProxy") == true
    ) return false
    !endpoints.isEmpty && endpoints.all {
        val endpoint = it.asJsonObject
        val address = endpoint.get("address")?.asString.orEmpty().lowercase(java.util.Locale.ROOT).trimEnd('.')
        ('.' in address || ':' in address) && !address.startsWith("127.") &&
            address !in setOf("0.0.0.0", "::", "::1", "[::1]", "localhost") &&
            !address.endsWith(".localhost") && (endpoint.get("port")?.asInt ?: 0) in 1..65535
    }
}.getOrDefault(false)
