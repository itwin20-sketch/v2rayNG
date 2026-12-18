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

internal const val SMART_HTTPS_HOST = "www.gstatic.com"

// The bundled GOOGLE group contains a root-domain entry for gstatic.com. A user-supplied
// asset can redefine that group, so only accept membership for the exact audited bytes.
internal fun knownSmartGeoSite(file: java.io.File): Boolean = runCatching {
    if (file.length() != 11_556_137L) return false
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    digest.digest().joinToString("") { "%02x".format(it) } ==
        "ba10794ee0d5584176b574694ceb508316e9080cd8b9c3e6fd62f441e044f16e"
}.getOrDefault(false)

internal enum class SmartHttpsRoute { Proxy, Listener, Outbound, Rule, Invalid }

private val simpleRuleDomain = Regex("[a-z0-9-]+(?:[.][a-z0-9-]+)*")

private val knownHttpsRuleFields = setOf("type", "remarks", "id", "outboundTag", "balancerTag",
    "inboundTag", "network", "port", "domain", "protocol")

/** Proves the first effective route for one HTTPS CONNECT through the local socks/mixed inbound. */
internal fun smartHttpsRoute(config: String, port: Int, knownGoogle: () -> Boolean): SmartHttpsRoute = runCatching {
    val root = JsonParser.parseString(config).asJsonObject
    val inbounds = root.getAsJsonArray("inbounds").map { it.asJsonObject }
    val listener = inbounds.singleOrNull { it["port"]?.asString == port.toString() }
    if (listener == null || listener["tag"]?.asString != "socks" ||
        listener["protocol"]?.asString != "socks" || listener["listen"]?.asString != "127.0.0.1" ||
        inbounds.count { it["tag"]?.asString == "socks" } != 1
    ) return SmartHttpsRoute.Listener
    val outbounds = root.getAsJsonArray("outbounds").map { it.asJsonObject }
    val proxy = outbounds.singleOrNull { it["tag"]?.asString == AppConfig.TAG_PROXY }
    if (proxy == null || proxy["protocol"]?.asString !in smartProxyProtocols ||
        root.has("reverse") || proxy.has("proxySettings") ||
        proxy.getAsJsonObject("streamSettings")?.getAsJsonObject("sockopt")?.has("dialerProxy") == true
    ) return SmartHttpsRoute.Outbound

    val rules = root.getAsJsonObject("routing")?.getAsJsonArray("rules")?.toList().orEmpty()
    val google by lazy(knownGoogle)
    for (entry in rules) {
        val rule = entry.asJsonObject
        val inTags = rule.getAsJsonArray("inboundTag")?.map { it.asString }.orEmpty()
        if (inTags.isNotEmpty() && "socks" !in inTags) continue
        val networks = rule["network"]?.asString.orEmpty().split(',')
        if (networks == listOf("udp")) continue
        val ports = rule["port"]?.asString?.split(',')?.map { value ->
            val start = value.substringBefore('-').toIntOrNull()
            val end = value.substringAfter('-', value).toIntOrNull()
            if (start != null && end != null && start in 0..65535 && end in start..65535) start..end else null
        }
        if (ports != null && ports.all { it != null && 443 !in it }) continue
        val protocols = rule.getAsJsonArray("protocol")?.map { it.asString }.orEmpty()
        if (protocols == listOf("bittorrent")) continue
        val domains = rule.getAsJsonArray("domain")?.map { entry ->
            val value = entry.asString
            when {
                value == "geosite:google" -> true.takeIf { google }
                value.startsWith("full:") -> value.removePrefix("full:").takeIf(simpleRuleDomain::matches)?.let { SMART_HTTPS_HOST == it }
                value.startsWith("domain:") -> value.removePrefix("domain:").takeIf(simpleRuleDomain::matches)?.let { domain ->
                    SMART_HTTPS_HOST == domain || SMART_HTTPS_HOST.endsWith(".$domain")
                }
                else -> null
            }
        }.orEmpty()
        if (domains.isNotEmpty() && domains.all { it == false }) continue
        if (rule["outboundTag"]?.asString != AppConfig.TAG_PROXY || rule.has("balancerTag")) return SmartHttpsRoute.Rule
        if (rule["type"]?.asString in setOf(null, "field") && rule.keySet().all(knownHttpsRuleFields::contains) &&
            (networks == listOf("") || ("tcp" in networks && networks.all { it == "udp" || it == "tcp" })) &&
            (ports == null || ports.any { it != null && 443 in it }) &&
            protocols.isEmpty() && (domains.isEmpty() || true in domains)
        ) return SmartHttpsRoute.Proxy
    }
    if (outbounds.firstOrNull() === proxy) SmartHttpsRoute.Proxy else SmartHttpsRoute.Outbound
}.getOrDefault(SmartHttpsRoute.Invalid)


/** Adds an authenticated ingress and a first-match rule for its traffic only. */
internal fun addSmartHealthIngress(config: String, port: Int, user: String, password: String): String? = runCatching {
    if (port !in 1024..65535 || port == 20808 || user.isBlank() || password.isBlank()) return null
    val root = JsonParser.parseString(config).asJsonObject
    val outbounds = root.getAsJsonArray("outbounds")
    val proxy = outbounds.singleOrNull { it.asJsonObject["tag"]?.asString == AppConfig.TAG_PROXY }?.asJsonObject
        ?: return null
    if (proxy["protocol"]?.asString !in smartProxyProtocols ||
        root.has("reverse") || proxy.has("proxySettings") ||
        proxy.getAsJsonObject("streamSettings")?.getAsJsonObject("sockopt")?.has("dialerProxy") == true
    ) return null
    val inbounds = root.getAsJsonArray("inbounds")
    val tag = "relay-smart-health"
    if (inbounds.any { it.asJsonObject["tag"]?.asString == tag ||
            it.asJsonObject["port"]?.asString == port.toString()
        }) return null
    val routing = root.getAsJsonObject("routing") ?: return null
    val existing = routing.getAsJsonArray("rules") ?: return null
    if (existing.any { rule ->
            rule.asJsonObject.getAsJsonArray("inboundTag")?.any { it.asString == tag } == true
        }) return null

    inbounds.add(com.google.gson.JsonObject().apply {
        addProperty("tag", tag)
        addProperty("listen", "127.0.0.1")
        addProperty("port", port)
        addProperty("protocol", "http")
        add("settings", com.google.gson.JsonObject().apply {
            addProperty("allowTransparent", false)
            add("accounts", com.google.gson.JsonArray().apply {
                add(com.google.gson.JsonObject().apply {
                    addProperty("user", user)
                    addProperty("pass", password)
                })
            })
        })
    })
    routing.add("rules", com.google.gson.JsonArray().apply {
        add(com.google.gson.JsonObject().apply {
            addProperty("type", "field")
            addProperty("outboundTag", AppConfig.TAG_PROXY)
            add("inboundTag", com.google.gson.JsonArray().apply { add(tag) })
        })
        addAll(existing)
    })
    root.toString()
}.getOrNull()
