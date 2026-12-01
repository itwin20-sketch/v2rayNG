package com.v2ray.ang.handler

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.JsonElement
import com.v2ray.ang.dto.entities.AssetUrlCache
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServerAffiliationInfo
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.util.Utils
import com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

internal data class RelayBackupServer(
    val profile: ProfileItem,
    val raw: String?,
    val alias: String?,
    val ping: ServerAffiliationInfo?,
)

internal data class RelayBackupPreview(
    val createdAt: Long,
    val appVersion: String,
    val subscriptions: Int,
    val servers: Int,
    val favorites: Int,
    val smartConnect: Boolean,
    val resourceWarning: Boolean,
    val missingResources: Int,
)

internal object RelayPortableBackup {
    private val gson = Gson()
    private const val MAX_FILE_BYTES = RelayBackupEnvelope.MAX_PAYLOAD_BYTES + 128

    fun export(context: Context, password: CharArray?): ByteArray {
        val (subscriptions, order, servers) = MmkvManager.portableBackupCatalog()
        val settings = MmkvManager.portableBackupSettings()
        val routing = settings[AppConfig.PREF_ROUTING_RULESET] as? String
        val customRules = File(context.filesDir, "relay-routing-custom.json").takeIf(File::isFile)?.let { file ->
            require(file.length() <= RelayBackupEnvelope.MAX_PAYLOAD_BYTES)
            file.reader(Charsets.UTF_8).use(JsonParser::parseReader)
        }
        val assets = MmkvManager.decodeAssetUrls()
        val folder = File(Utils.userAssetPath(context))
        val sources = buildList {
            routing?.let(::add)
            customRules?.toString()?.let(::add)
            servers.values.mapNotNullTo(this) { it.raw }
        }
        val referenced = sources.flatMap { source ->
            EXT_ASSET.findAll(source).map { it.groupValues[1] }.toList() +
                listOf("geoip", "geosite").filter { source.contains("$it:", true) }.map { "$it.dat" }
        }.toSet()
        val missing = referenced.count { !File(folder, it).isFile }
        val hasExternalDependencies = assets.isNotEmpty() || referenced.isNotEmpty() ||
            servers.values.any { it.profile.configType in setOf(EConfigType.CUSTOM, EConfigType.CUSTOM_OUTBOUND) }
        val policy = ServerBrowserPolicy.decode(
            settings[AppConfig.PREF_SERVER_BROWSER] as? String,
            MmkvManager.decodeSettingsStringSet(AppConfig.PREF_FAVORITE_SERVERS).orEmpty(),
        )
        val payload = Payload(
            System.currentTimeMillis(), BuildConfig.VERSION_NAME, subscriptions, order, servers, settings,
            assets, MmkvManager.getSelectServer()?.takeIf(servers::containsKey),
            policy.favorites.count(servers::containsKey),
            customRules, hasExternalDependencies, missing,
        )
        return RelayBackupEnvelope.encode(gson.toJson(payload).encodeToByteArray(), password)
    }

    fun preview(input: InputStream, password: CharArray?): RelayBackupPreview {
        val file = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(count <= MAX_FILE_BYTES - file.size())
            file.write(buffer, 0, count)
        }
        val payload = JsonParser.parseString(RelayBackupEnvelope.decode(file.toByteArray(), password).decodeToString()).asJsonObject
        val date = payload["createdAt"].asLong.also { require(it > 0) }
        val version = payload["appVersion"].asString.also { require(it.matches(Regex("[0-9][0-9A-Za-z._+-]{0,39}"))) }
        val servers = payload.getAsJsonObject("servers")
        val subscriptions = payload.getAsJsonArray("subscriptions")
        val settings = payload.getAsJsonObject("settings")
        val favorites = payload["favorites"].asInt.also { require(it in 0..servers.size()) }
        return RelayBackupPreview(date, version, subscriptions.size(), servers.size(), favorites,
            settings.has(AppConfig.PREF_CONNECTION_PROFILES), payload["resourceWarning"].asBoolean,
            payload["missingResources"].asInt.also { require(it >= 0) })
    }

    private val EXT_ASSET = Regex("ext:([A-Za-z0-9_][A-Za-z0-9_.-]{0,127}):", RegexOption.IGNORE_CASE)

    private data class Payload(
        val createdAt: Long,
        val appVersion: String,
        val subscriptions: List<SubscriptionCache>,
        val serverOrder: Map<String, List<String>>,
        val servers: Map<String, RelayBackupServer>,
        val settings: Map<String, Any>,
        val assetSources: List<AssetUrlCache>,
        val selectedServer: String?,
        val favorites: Int,
        val customRouting: JsonElement?,
        val resourceWarning: Boolean,
        val missingResources: Int,
    )
}
