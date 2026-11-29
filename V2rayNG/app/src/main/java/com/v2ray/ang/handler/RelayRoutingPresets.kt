package com.v2ray.ang.handler

import android.content.Context
import android.util.AtomicFile
import androidx.core.util.writeBytes
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.Utils
import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal enum class RelayRoutingMode { Russia, Vpn, Custom }

internal object RelayRoutingPresets {
    private data class Dataset(val filename: String, val url: String, val sha256: String)

    private val domains = Dataset(
        "relay-ru-sites-20261129021924.dat",
        "https://github.com/v2fly/domain-list-community/releases/download/20261129021924/dlc.dat",
        "b48730b86bba8e04b62a89f9a91cc31f58224d6e9f54c0f957fb726b6c0d9a43",
    )
    private val addresses = Dataset(
        "relay-ru-ips-202611080027.dat",
        "https://github.com/v2fly/geoip/releases/download/202611080027/geoip.dat",
        "eedb24b3b9fcba27e06b92c0428dab90d9496083091ae4cf39e11387fd99d0e2",
    )

    fun rules(mode: RelayRoutingMode): List<RulesetItem> = when (mode) {
        RelayRoutingMode.Vpn -> listOf(RulesetItem(id = "relay-all-vpn", network = "tcp,udp", outboundTag = "proxy"))
        RelayRoutingMode.Russia -> listOf(
            RulesetItem(id = "relay-ru-domains", domain = listOf("ext:${domains.filename}:category-ru"), outboundTag = "direct"),
            RulesetItem(id = "relay-ru-addresses", ip = listOf("ext:${addresses.filename}:ru"), outboundTag = "direct"),
        ) + rules(RelayRoutingMode.Vpn)
        RelayRoutingMode.Custom -> emptyList()
    }

    fun mode(rules: List<RulesetItem>): RelayRoutingMode =
        listOf(RelayRoutingMode.Russia, RelayRoutingMode.Vpn).firstOrNull { rules(it) == rules }
            ?: RelayRoutingMode.Custom

    @Synchronized
    fun apply(context: Context, mode: RelayRoutingMode) {
        val previousRaw = MmkvManager.decodeSettingsString(AppConfig.PREF_ROUTING_RULESET)
        val current = MmkvManager.decodeRoutingRulesets().orEmpty()
        val currentMode = mode(current)
        if (currentMode == mode) return
        val userRules = AtomicFile(File(context.filesDir, "relay-routing-custom.json"))
        val next = when (mode) {
            RelayRoutingMode.Custom -> {
                if (userRules.baseFile.exists()) userRules.readFully().decodeToString()
                else JsonUtil.toJson(current.map { it.copy(id = java.util.UUID.randomUUID().toString()) })
            }
            RelayRoutingMode.Russia, RelayRoutingMode.Vpn -> JsonUtil.toJson(rules(mode))
        }
        if (mode == RelayRoutingMode.Russia) {
            val dir = File(Utils.userAssetPath(context).takeIf { it.isNotBlank() } ?: error("Asset directory unavailable"))
            fetch(dir, domains)
            fetch(dir, addresses)
        }
        // Back up the exact rule payload before changing the active key; imported IDs are preserved.
        AtomicFile(File(context.filesDir, "relay-routing-before-switch.json"))
            .writeBytes(previousRaw.orEmpty().encodeToByteArray())
        if (currentMode == RelayRoutingMode.Custom) userRules.writeBytes(JsonUtil.toJson(current).encodeToByteArray())
        check(MmkvManager.encodeSettings(AppConfig.PREF_ROUTING_RULESET, next)) { "Could not save routing rules" }
    }

    private fun fetch(dir: File, dataset: Dataset) {
        val destination = File(dir, dataset.filename)
        if (destination.isFile && hash(destination) == dataset.sha256) return
        val temporary = File.createTempFile("relay-geo-", ".dat", dir)
        try {
            check(HttpUtil.downloadToFile(UrlContentRequest(url = dataset.url, timeout = 30000), temporary) &&
                hash(temporary) == dataset.sha256) { "Could not verify ${dataset.filename}" }
            if (!temporary.renameTo(destination)) throw IOException("Cannot save ${dataset.filename}")
        } finally {
            temporary.delete()
        }
    }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
