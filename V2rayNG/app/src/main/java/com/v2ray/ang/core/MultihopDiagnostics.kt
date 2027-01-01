package com.v2ray.ang.core

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager

internal object MultihopDiagnostics {
    const val COMMAND = 103
    private const val REPORT = "relay_multihop_diagnostics"
    const val ENTRY = "relay-multihop-entry"
    const val CHAIN = "relay-multihop-chain"

    fun store(report: String) {
        MmkvManager.encodeSettings(REPORT, report)
    }

    fun read(): String = MmkvManager.decodeSettingsString(REPORT).orEmpty()

    data class Route(val summary: String, val entryTag: String)

    // Read only allowlisted properties. Never serialize the runtime configuration or error messages.
    fun inspect(config: String): Route? = runCatching {
        val root = JsonParser.parseString(config).asJsonObject
        val outbounds = root.getAsJsonArray("outbounds").map { it.asJsonObject }
        val exit = outbounds.first()
        require(exit["tag"].asString == AppConfig.TAG_PROXY)
        val entryTag = exit.getAsJsonObject("streamSettings").getAsJsonObject("sockopt")["dialerProxy"].asString
        val entry = outbounds.single { it["tag"].asString == entryTag }
        require(entry !== exit && outbounds.size == 3 && outbounds.any { it["protocol"].asString == "dns" })
        fun describe(hop: JsonObject): String {
            val stream = hop.getAsJsonObject("streamSettings")
            require(hop["protocol"].asString == "vless" && stream["network"].asString in setOf("tcp", "raw"))
            require(!hop.has("proxySettings"))
            val security = stream["security"].asString
            require(security in setOf("tls", "reality"))
            return "VLESS/TCP/$security"
        }
        require(entry.getAsJsonObject("streamSettings").getAsJsonObject("sockopt")?.has("dialerProxy") != true)
        val rules = root.getAsJsonObject("routing").getAsJsonArray("rules").map { it.asJsonObject }
        require(rules.size == 3 && rules.map { it["outboundTag"].asString } ==
            listOf(AppConfig.TAG_PROXY, "dns-out", AppConfig.TAG_PROXY))
        require(root.getAsJsonObject("dns").getAsJsonArray("servers").single().asString == "https://1.1.1.1/dns-query")
        Route(
            "Configured path: device → entry (${describe(entry)}) → exit (${describe(exit)}) → internet\n" +
                "Xray: exit.dialerProxy → entry; default outbound: exit\n" +
                "DNS: port 53 → DNS bridge → DoH via exit; direct outbound: absent",
            entryTag,
        )
    }.getOrNull()

    fun withProbe(config: String, route: Route, entry: Boolean, port: Int, user: String, password: String): String? = runCatching {
        val root = JsonParser.parseString(config).asJsonObject
        val inbounds = root.getAsJsonArray("inbounds")
        val tag = if (entry) ENTRY else CHAIN
        require(port in 1024..65535 && port != 20808 && user.isNotBlank() && password.isNotBlank())
        require(inbounds.none { it.asJsonObject["tag"]?.asString == tag || it.asJsonObject["port"]?.asString == port.toString() })
        fun tags(value: String) = JsonArray().apply { add(value) }
        inbounds.add(JsonObject().apply {
            addProperty("tag", tag)
            addProperty("listen", "127.0.0.1")
            addProperty("port", port)
            addProperty("protocol", "http")
            add("settings", JsonObject().apply {
                addProperty("allowTransparent", false)
                add("accounts", JsonArray().apply {
                    add(JsonObject().apply { addProperty("user", user); addProperty("pass", password) })
                })
            })
        })
        val routing = root.getAsJsonObject("routing")
        val previous = routing.getAsJsonArray("rules")
        routing.add("rules", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("type", "field")
                add("inboundTag", tags(tag))
                addProperty("outboundTag", if (entry) route.entryTag else AppConfig.TAG_PROXY)
                if (entry) {
                    add("domain", tags("full:$SMART_HTTPS_HOST"))
                    addProperty("port", "443")
                }
            })
            // An unmatched entry probe follows the full chain, never the entry by default.
            addAll(previous)
        })
        root.toString()
    }.getOrNull()
}
