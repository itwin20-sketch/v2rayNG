package com.v2ray.ang.handler

import android.content.Context
import com.google.gson.GsonBuilder
import com.google.gson.Strictness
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
import com.v2ray.ang.util.ZipUtil
import com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream

internal data class RelayBackupServer(
    val profile: ProfileItem,
    val raw: String?,
    val alias: String?,
    val ping: ServerAffiliationInfo?,
)

internal data class RelayBackupPreview(
    val createdAt: Long?,
    val appVersion: String?,
    val subscriptions: Int,
    val servers: Int,
    val favorites: Int,
    val smartConnect: Boolean,
    val resourceWarning: Boolean,
    val missingResources: Int,
    val missingApps: Int? = null,
    val missingProfiles: Int = 0,
    val danglingFavorites: Int = 0,
    val legacy: Boolean = false,
)

internal object RelayPortableBackup {
    private val gson = GsonBuilder().setStrictness(Strictness.STRICT).create()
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
        return encode(payload, password)
    }

    internal fun encode(payload: Any, password: CharArray?): ByteArray {
        val data = gson.toJson(payload).encodeToByteArray()
        return try {
            RelayBackupEnvelope.encode(data, password)
        } finally {
            data.fill(0)
        }
    }

    internal data class Prepared(val preview: RelayBackupPreview, val state: RelayRestoreState)

    fun preview(
        input: InputStream,
        password: CharArray?,
        installed: Set<String>? = null,
        resourceAvailable: (String) -> Boolean = { false },
    ): RelayBackupPreview = prepare(input, password, installed, resourceAvailable).preview

    fun prepare(
        input: InputStream,
        password: CharArray?,
        installed: Set<String>? = null,
        resourceAvailable: (String) -> Boolean = { false },
    ): Prepared {
        val file = ByteArrayOutputStream()
        try {
            copyBounded(input, file, MAX_FILE_BYTES.toLong())
        } catch (_: java.io.IOException) {
            throw RelayBackupReadException(RelayBackupReadException.Reason.Read)
        } catch (_: IllegalArgumentException) {
            throw RelayBackupReadException(RelayBackupReadException.Reason.Damaged)
        }
        val data = try {
            RelayBackupEnvelope.decode(file.toByteArray(), password)
        } catch (error: RelayBackupReadException) {
            throw error
        } catch (_: javax.crypto.BadPaddingException) {
            throw RelayBackupReadException(RelayBackupReadException.Reason.Authentication)
        } catch (_: IllegalArgumentException) {
            throw RelayBackupReadException(RelayBackupReadException.Reason.Damaged)
        }
        try {
            val payload = gson.fromJson(data.decodeToString(throwOnInvalidSequence = true), com.google.gson.JsonObject::class.java)
            return Prepared(RelayBackupInspection.inspect(payload, installed, resourceAvailable, legacy = false),
                RelayRestoreState.from(payload))
        } catch (_: java.nio.charset.CharacterCodingException) {
            throw RelayBackupReadException(RelayBackupReadException.Reason.Content)
        } catch (_: RuntimeException) {
            throw RelayBackupReadException(RelayBackupReadException.Reason.Content)
        } finally {
            data.fill(0)
        }
    }

    private val legacyLimits = ZipUtil.ExtractionLimits(
        maxArchiveBytes = 32L * 1024 * 1024,
        maxEntries = 32,
        maxEntryBytes = 32L * 1024 * 1024,
        maxTotalBytes = 64L * 1024 * 1024,
        maxCompressionRatio = 1000.0,
    )

    fun prepareLegacy(context: Context, input: InputStream, installed: Set<String>?): Prepared {
        val directory = File(context.noBackupFilesDir, "relay-legacy-${java.util.UUID.randomUUID()}").also { check(it.mkdir()) }
        try {
            val archive = File(directory, "payload.zip")
            archive.outputStream().use { copyBounded(input, it, legacyLimits.maxArchiveBytes) }
            val mmkv = File(directory, "stores")
            ZipUtil.extractArchive(archive, mmkv, legacyLimits)
            val payload = MmkvManager.readLegacyBackup(mmkv)
            val assets = File(Utils.userAssetPath(context))
            val json = gson.toJsonTree(payload).asJsonObject
            return Prepared(RelayBackupInspection.inspect(json, installed, { name -> File(assets, name).isFile }, legacy = true),
                RelayRestoreState.from(json))
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun copyBounded(input: InputStream, output: OutputStream, limit: Long) {
        val buffer = ByteArray(16 * 1024)
        var remaining = limit
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(count <= remaining)
            output.write(buffer, 0, count)
            remaining -= count
        }
    }

    private val EXT_ASSET = Regex("ext:([A-Za-z0-9_][A-Za-z0-9_.-]{0,127}):", RegexOption.IGNORE_CASE)

    internal data class Payload(
        val createdAt: Long?,
        val appVersion: String?,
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
