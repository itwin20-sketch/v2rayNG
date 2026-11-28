package com.v2ray.ang.core

import com.google.gson.JsonParser
import com.v2ray.ang.AppConfig

private val smartProxyProtocols = setOf("vless", "vmess", "trojan", "shadowsocks", "socks",
    "http", "wireguard", "hysteria", "hysteria2", "masque")

/** Native HTTP checks have no inbound tag. Accept only configurations that guarantee a proxy route. */
internal fun canProbeSmartRoute(config: String, inboundTags: Set<String> = emptySet()): Boolean = runCatching {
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
            (rule.get("outboundTag")?.asString == AppConfig.TAG_PROXY && !rule.has("balancerTag"))
    }
}.getOrDefault(false)
