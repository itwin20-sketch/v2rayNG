package com.v2ray.ang.handler

import android.content.Context
import android.graphics.Bitmap
import android.net.Network
import com.v2ray.ang.AngApplication
import android.text.TextUtils
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.dto.SubscriptionUpdateResult
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.dto.entities.SubscriptionUsageInfo
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isGroupType
import com.v2ray.ang.fmt.CustomFmt
import com.v2ray.ang.fmt.CustomOutboundFmt
import com.v2ray.ang.fmt.Hysteria2Fmt
import com.v2ray.ang.fmt.MasqueFmt
import com.v2ray.ang.fmt.ShadowsocksFmt
import com.v2ray.ang.fmt.SocksFmt
import com.v2ray.ang.fmt.TrojanFmt
import com.v2ray.ang.fmt.V2rayNFmt
import com.v2ray.ang.fmt.VlessFmt
import com.v2ray.ang.fmt.VmessFmt
import com.v2ray.ang.fmt.WireguardFmt
import com.v2ray.ang.util.SubscriptionHttpException
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.QRCodeDecoder
import com.v2ray.ang.util.Utils
import okhttp3.Headers
import java.net.URI
import java.io.File

object AngConfigManager {

    private data class ParsedProfile(
        val profile: ProfileItem,
        val rawConfig: String? = null,
    )

    // Parser mapping for different config types (lazy initialized)
    private val configFmtParsers: Map<String, (String) -> ProfileItem?> by lazy {
        mapOf(
            EConfigType.VMESS.protocolScheme to VmessFmt::parse,
            EConfigType.SHADOWSOCKS.protocolScheme to ShadowsocksFmt::parse,
            EConfigType.SOCKS.protocolScheme to SocksFmt::parse,
            AppConfig.SOCKS4 to SocksFmt::parse,
            AppConfig.SOCKS5 to SocksFmt::parse,
            EConfigType.TROJAN.protocolScheme to TrojanFmt::parse,
            EConfigType.VLESS.protocolScheme to VlessFmt::parse,
            EConfigType.WIREGUARD.protocolScheme to WireguardFmt::parse,
            EConfigType.HYSTERIA2.protocolScheme to Hysteria2Fmt::parse,
            EConfigType.MASQUE.protocolScheme to MasqueFmt::parse,
            AppConfig.HY2 to Hysteria2Fmt::parse,
        )
    }

    /**
     * Shares the configuration to the clipboard.
     *
     * @param context The context.
     * @param guid The GUID of the configuration.
     * @return The result code.
     */
    fun share2Clipboard(context: Context, guid: String): Int {
        try {
            val conf = shareConfig(guid)
            if (TextUtils.isEmpty(conf)) {
                return -1
            }

            Utils.setClipboard(context, conf)

        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to share config to clipboard", e)
            return -1
        }
        return 0
    }

    /**
     * Shares non-custom configurations to the clipboard.
     *
     * @param context The context.
     * @param serverList The list of server GUIDs.
     * @return The number of configurations shared.
     */
    fun shareNonCustomConfigsToClipboard(context: Context, serverList: List<String>): Int {
        try {
            val sb = StringBuilder()
            for (guid in serverList) {
                val url = shareConfig(guid)
                if (TextUtils.isEmpty(url)) {
                    continue
                }
                sb.append(url)
                sb.appendLine()
            }
            if (sb.count() > 0) {
                Utils.setClipboard(context, sb.toString())
            }
            return sb.lines().count() - 1
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to share non-custom configs to clipboard", e)
            return -1
        }
    }

    /**
     * Shares the configuration as a QR code.
     *
     * @param guid The GUID of the configuration.
     * @return The QR code bitmap.
     */
    fun share2QRCode(guid: String): Bitmap? {
        try {
            val conf = shareConfig(guid)
            if (TextUtils.isEmpty(conf)) {
                return null
            }
            return QRCodeDecoder.createQRCode(conf)

        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to share config as QR code", e)
            return null
        }
    }

    /**
     * Shares the full content of the configuration to the clipboard.
     *
     * @param context The context.
     * @param guid The GUID of the configuration.
     * @return The result code.
     */
    fun shareFullContent2Clipboard(context: Context, guid: String?): Int {
        try {
            if (guid == null) return -1
            val result = CoreConfigManager.getV2rayConfig(context, guid)
            if (result.status) {
                Utils.setClipboard(context, result.content)
            } else {
                return -1
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to share full content to clipboard", e)
            return -1
        }
        return 0
    }

    /**
     * Shares the configuration.
     *
     * @param guid The GUID of the configuration.
     * @return The configuration string.
     */
    private fun shareConfig(guid: String): String {
        try {
            val config = MmkvManager.decodeServerConfig(guid) ?: return ""

            return config.configType.protocolScheme + when (config.configType) {
                EConfigType.VMESS -> VmessFmt.toUri(config)
                EConfigType.SHADOWSOCKS -> ShadowsocksFmt.toUri(config)
                EConfigType.SOCKS -> SocksFmt.toUri(config)
                EConfigType.VLESS -> VlessFmt.toUri(config)
                EConfigType.TROJAN -> TrojanFmt.toUri(config)
                EConfigType.WIREGUARD -> WireguardFmt.toUri(config)
                EConfigType.HYSTERIA2 -> Hysteria2Fmt.toUri(config)
                EConfigType.MASQUE -> MasqueFmt.toUri(config)
                else -> {}
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to share config for GUID: $guid", e)
            return ""
        }
    }

    /**
     * Imports a batch of configurations.
     *
     * @param server The server string.
     * @param subid The subscription ID.
     * @param append Whether to append the configurations.
     * @return A pair containing the number of configurations and subscriptions imported.
     */
    fun importBatchConfig(
        server: String?,
        subid: String,
        append: Boolean,
        onSubscriptionUpdate: ((SubscriptionUpdateResult) -> Unit)? = null,
    ): Pair<Int, Int> {
        return try {
            val count = parseConfigViaSub(server, subid, append)
            val imported = subscriptionPayloads(server, Utils::decode)
                .firstNotNullOfOrNull { parseBatchSubscription(it).takeIf(List<SubscriptionCache>::isNotEmpty) }.orEmpty()
            if (imported.isNotEmpty()) {
                val result = imported.fold(SubscriptionUpdateResult()) { total, subscription ->
                    total + updateConfigViaSub(subscription)
                }
                onSubscriptionUpdate?.invoke(result)
            }

            count to imported.size
        } catch (e: ProfileStorageException) {
            LogUtil.e(AppConfig.TAG, "Failed to store imported profiles", e)
            0 to 0
        }
    }

    /**
     * Parses a batch of subscriptions.
     *
     * @param servers The servers string.
     * @return The number of subscriptions parsed.
     */
    private fun parseBatchSubscription(servers: String?): List<SubscriptionCache> {
        if (servers.isNullOrBlank()) return emptyList()
        val existing = MmkvManager.decodeSubscriptions().mapTo(hashSetOf()) {
            it.subscription.url.trim().substringBefore('#')
        }
        return servers.lineSequence().map { it.trim().trimStart('\uFEFF').trim() }
            .filter(String::isNotEmpty)
            .mapNotNull { url ->
                if (!Utils.isValidSubUrl(url)) return@mapNotNull null
                val uri = subscriptionLinkUri(url) ?: return@mapNotNull null
                if (!existing.add(url.substringBefore('#'))) return@mapNotNull null
                try {
                    importUrlAsSubscription(url, uri)
                } catch (error: Exception) {
                    LogUtil.e(AppConfig.TAG, "Failed to store a subscription: ${error.javaClass.simpleName}")
                    null
                }
            }.toList()
    }

    /**
     * Parses a batch of configurations.
     *
     * @param servers The servers string.
     * @param subid The subscription ID.
     * @param append Whether to append the configurations.
     * @return The number of configurations parsed.
     */
    private fun parseBatchConfig(servers: String?, subid: String, append: Boolean): Int {
        try {
            if (servers == null) {
                return 0
            }
            val subItem = MmkvManager.decodeSubscription(subid)

            val allConfigs = parseBatchProfiles(servers, subid, subItem?.filter, requireComplete = !append)
            if (allConfigs == null) {
                LogUtil.w(AppConfig.TAG, "Subscription $subid: rejected incomplete profile list")
                return 0
            }

            if (allConfigs.isNotEmpty()) {
                commitProfiles(
                    configs = allConfigs.map(::ParsedProfile),
                    subid = subid,
                    append = append,
                )
            }

            return allConfigs.size
        } catch (e: ProfileStorageException) {
            throw e
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to parse batch config (${e.javaClass.simpleName})")
        }
        return 0
    }

    /** A destructive replacement requires a complete batch. Manual append can import valid entries independently. */
    internal fun parseBatchProfiles(
        servers: String,
        subid: String,
        filter: String?,
        requireComplete: Boolean,
    ): List<ProfileItem>? {
        val configs = mutableListOf<ProfileItem>()
        val v2raynLines = mutableListOf<String>()
        val nameFilter = filter?.takeIf(String::isNotEmpty)?.let(::Regex)
        val lines = servers.lineSequence().map(::normalizeSubscriptionText).distinct().toList().asReversed()

        for (line in lines) {
            if (line.isEmpty() || line.startsWith('#') || line.startsWith(';') || line.startsWith("//")) continue
            if (line.startsWith(AppConfig.V2RAYNFMTS, ignoreCase = true)) {
                v2raynLines.add(line)
                continue
            }

            val profile = parseConfig(line, subid)
            if (profile == null) {
                if (requireComplete) return null
                continue
            }
            if (requireComplete && !profile.hasSubscriptionEndpoint()) return null
            if (nameFilter == null || profile.remarks.isEmpty() || nameFilter.containsMatchIn(profile.remarks)) {
                configs.add(profile)
            }
        }

        val groupedProfiles = if (requireComplete) {
            V2rayNFmt.parseBatch(v2raynLines, subid, requireComplete = true) ?: return null
        } else {
            V2rayNFmt.parse(v2raynLines, subid)
        }
        if (requireComplete && groupedProfiles.any {
                it.configType != EConfigType.CUSTOM && !it.configType.isGroupType() && !it.hasSubscriptionEndpoint()
            }) return null
        return groupedProfiles + configs
    }

    private fun ProfileItem.hasSubscriptionEndpoint(): Boolean =
        !server.isNullOrBlank() && serverPort?.toIntOrNull()?.let { it in 1..65535 } == true

    /**
     * Commits parsed profiles before removing the profiles they replace.
     *
     * @param configs The parsed profiles to save.
     * @param subid The subscription ID.
     * @param append Whether to append to the existing server list.
     */
    private fun commitProfiles(
        configs: List<ParsedProfile>,
        subid: String,
        append: Boolean,
    ) {
        val keyToProfile = linkedMapOf<String, ProfileItem>()
        val rawConfigs = mutableMapOf<String, String>()

        configs.forEach { parsed ->
            val key = Utils.getUuid()
            keyToProfile[key] = parsed.profile
            parsed.rawConfig?.let { raw -> rawConfigs[key] = raw }
        }

        MmkvManager.saveServerProfiles(
            profiles = keyToProfile,
            rawConfigs = rawConfigs,
            subscriptionId = subid,
            append = append,
        )
    }

    /**
     * Parses a custom configuration server.
     *
     * @param server The server string.
     * @param subid The subscription ID.
     * @param append Whether to append the configurations.
     * @return The number of configurations parsed.
     */
    private fun parseCustomConfigServer(server: String?, subid: String, append: Boolean): Int {
        if (server == null) {
            return 0
        }
        val trimmed = normalizeSubscriptionText(server)
        if (trimmed.startsWith('{') || trimmed.startsWith('[') && !trimmed.startsWith("[Interface]")) {
            val configs = try {
                customSubscriptionObjects(trimmed).asReversed().map { entry ->
                    val raw = if (trimmed.startsWith('{')) trimmed else JsonUtil.toJsonPretty(entry) ?: entry.toString()
                    val (config, payload) = if (entry.has("outbounds")) CustomFmt.parse(raw) to raw
                        else CustomOutboundFmt.parse(raw)
                    config.subscriptionId = subid
                    config.description = generateDescription(config)
                    ParsedProfile(config, payload)
                }
            } catch (error: Exception) {
                LogUtil.w(AppConfig.TAG, "Subscription JSON parsing failed: ${error.javaClass.simpleName}")
                return 0
            }
            if (configs.isNotEmpty()) commitProfiles(configs, subid, append)
            return configs.size
        } else if (trimmed.startsWith("[Interface]") && trimmed.contains("[Peer]")) {
            try {
                val config = WireguardFmt.parseWireguardConfFile(trimmed)
                if (!append && (!config.hasSubscriptionEndpoint() ||
                            config.secretKey.isNullOrBlank() || config.publicKey.isNullOrBlank())) return 0
                config.subscriptionId = subid
                config.description = generateDescription(config)
                commitProfiles(
                    configs = listOf(ParsedProfile(config, server)),
                    subid = subid,
                    append = append,
                )
                return 1
            } catch (e: ProfileStorageException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to parse WireGuard config file (${e.javaClass.simpleName})")
            }
            return 0
        } else {
            return 0
        }
    }

    /**
     * Parses the configuration from a QR code or string.
     * Only parses and returns ProfileItem, does not save.
     *
     * @param str The configuration string.
     * @param subid The subscription ID.
     * @return The parsed ProfileItem or null if parsing fails.
     */
    private fun parseConfig(
        str: String,
        subid: String,
    ): ProfileItem? {
        try {
            val config = configFmtParsers.firstNotNullOfOrNull { (scheme, parser) ->
                if (str.startsWith(scheme)) parser(str) else null
            } ?: return null

            config.subscriptionId = subid
            config.description = generateDescription(config)

            return config
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to parse config (${e.javaClass.simpleName})")
            return null
        }
    }

    /**
     * Updates the configuration via all subscriptions.
     *
     * @return Detailed result of the subscription update operation.
     */
    fun updateConfigViaSubAll(): SubscriptionUpdateResult {
        return try {
            val subscriptions = MmkvManager.decodeSubscriptions()
            subscriptions.fold(SubscriptionUpdateResult()) { acc, subscription ->
                acc + updateConfigViaSub(subscription)
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to update config via all subscriptions", e)
            SubscriptionUpdateResult()
        }
    }

    /**
     * Updates the configuration via a subscription.
     *
     * @param it The subscription item.
     * @return Subscription update result.
     */
    fun updateConfigViaSub(it: SubscriptionCache, network: Network? = null): SubscriptionUpdateResult {
        if (it.guid.isBlank()) return SubscriptionUpdateResult(skipCount = 1)
        val locks = File(AngApplication.application.filesDir, "subscription-refresh")
        MmkvManager.traceCatalogRefresh(it.guid, CatalogRefreshPhase.Started)
        val result = try {
            val lease = RelayBackupRestore.enterBackground(AngApplication.application)
            lease?.use { _ ->
                SubscriptionRefreshLock.tryRun(locks, it.guid) {
                    val current = MmkvManager.decodeSubscription(it.guid) ?: return@tryRun SubscriptionUpdateResult(skipCount = 1)
                    refreshSubscription(SubscriptionCache(it.guid, current), network)
                }
            } ?: SubscriptionUpdateResult(skipCount = 1)
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "Subscription ${it.guid}: refresh lock failed (${e.javaClass.simpleName})")
            SubscriptionUpdateResult(failureCount = 1)
        }
        val phase = when {
            result.successCount > 0 -> CatalogRefreshPhase.Applied
            result.failureCount > 0 -> CatalogRefreshPhase.Failed
            else -> CatalogRefreshPhase.Skipped
        }
        MmkvManager.traceCatalogRefresh(it.guid, phase, result.configCount)
        return result
    }

    private fun refreshSubscription(it: SubscriptionCache, network: Network?): SubscriptionUpdateResult {
        try {
            // Check if disabled
            if (!it.subscription.enabled) {
                return SubscriptionUpdateResult(skipCount = 1)
            }

            // Validate subscription info
            if (TextUtils.isEmpty(it.guid)
                || TextUtils.isEmpty(it.subscription.url)
            ) {
                return SubscriptionUpdateResult(skipCount = 1)
            }

            val url = HttpUtil.toIdnUrl(it.subscription.url.trim())
            if (!Utils.isValidUrl(url)) {
                return SubscriptionUpdateResult(failureCount = 1)
            }
            if (!it.subscription.allowInsecureUrl) {
                if (!Utils.isValidSubUrl(url)) {
                    return SubscriptionUpdateResult(failureCount = 1)
                }
            }
            val userAgent = it.subscription.userAgent
            val requestHeaders = it.subscription.requestHeaders
            val proxyUsername = SettingsManager.getSocksUsername()
            val proxyPassword = SettingsManager.getSocksPassword()

            // Account info (traffic, expiry, support link) the panel sends in the response headers.
            var usageInfo: SubscriptionUsageInfo? = null
            val captureUsageInfo: (Headers) -> Unit = { headers ->
                usageInfo = SubscriptionInfoParser.parse(
                    userInfo = headers["Subscription-Userinfo"],
                    profileTitle = headers["Profile-Title"],
                    supportUrl = headers["Support-Url"],
                    webPageUrl = headers["Profile-Web-Page-Url"],
                )
            }

            var configText = try {
                val httpPort = if (network == null) SettingsManager.getHttpPort() else 0
                HttpUtil.getUrlContentWithUserAgent(
                    UrlContentRequest(
                        url = url,
                        userAgent = userAgent,
                        requestHeaders = requestHeaders,
                        timeout = 15000,
                        httpPort = httpPort,
                        proxyUsername = proxyUsername,
                        proxyPassword = proxyPassword,
                        network = network,
                    ),
                    it.subscription.allowInsecureUrl,
                    captureUsageInfo
                )
            } catch (rejected: SubscriptionHttpException) {
                LogUtil.w(AppConfig.TAG, "Subscription ${it.guid}: HTTP ${rejected.status}")
                return SubscriptionUpdateResult(failureCount = 1,
                    unsupportedClientCount = if (isUnsupportedSubscriptionClient(rejected.responseText)) 1 else 0)
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Subscription ${it.guid}: proxy request failed (${e.javaClass.simpleName})")
                ""
            }
            if (configText.isEmpty() && network == null) {
                configText = try {
                    HttpUtil.getUrlContentWithUserAgent(
                        UrlContentRequest(
                            url = url,
                            userAgent = userAgent,
                            requestHeaders = requestHeaders
                        ),
                        it.subscription.allowInsecureUrl,
                        captureUsageInfo
                    )
                } catch (rejected: SubscriptionHttpException) {
                    LogUtil.w(AppConfig.TAG, "Subscription ${it.guid}: HTTP ${rejected.status}")
                    return SubscriptionUpdateResult(failureCount = 1,
                        unsupportedClientCount = if (isUnsupportedSubscriptionClient(rejected.responseText)) 1 else 0)
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Subscription ${it.guid}: direct request failed (${e.javaClass.simpleName})")
                    ""
                }
            }
            if (configText.isEmpty()) {
                return SubscriptionUpdateResult(failureCount = 1)
            }

            if (subscriptionPayloads(configText, Utils::decode).any(::isUnsupportedSubscriptionClient)) {
                return SubscriptionUpdateResult(failureCount = 1, unsupportedClientCount = 1)
            }
            val latest = MmkvManager.decodeSubscription(it.guid)
            if (latest == null || !latest.enabled || latest.url != it.subscription.url) {
                return SubscriptionUpdateResult(skipCount = 1)
            }
            val count = parseConfigViaSub(configText, it.guid, false)
            if (count > 0) {
                val updated = MmkvManager.recordSubscriptionRefresh(it.guid, it.subscription.url, usageInfo)
                if (updated != null) {
                    runCatching { SubscriptionUpdater.syncExpiry(it.guid, updated) }
                        .onFailure { error -> LogUtil.w(AppConfig.TAG, "Subscription ${it.guid}: expiry work failed (${error.javaClass.simpleName})") }
                }
                LogUtil.i(AppConfig.TAG, "Subscription ${it.guid} updated: $count configs")
                return SubscriptionUpdateResult(
                    configCount = count,
                    successCount = 1
                )
            } else {
                // Got response but no valid configs parsed
                return SubscriptionUpdateResult(failureCount = 1)
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Subscription ${it.guid}: update failed (${e.javaClass.simpleName})")
            return SubscriptionUpdateResult(failureCount = 1)
        }
    }

    /**
     * Removes invalid server configurations for a subscription.
     *
     * @param subId The subscription ID.
     */
    fun removeInvalidServer(subId: String) {
        val serverList = MmkvManager.decodeServerList(subId)
        val invalidServers = serverList.filter {
            val aff = MmkvManager.decodeServerAffiliationInfo(it)
            aff != null && aff.testDelayMillis < 0L
        }
        MmkvManager.removeServers(invalidServers, subId)
    }

    /**
     * Sorts servers by test results for a subscription.
     *
     * @param subId The subscription ID.
     */
    fun sortByTestResultsForSub(subId: String) {
        MmkvManager.sortServersByTestDelay(subId)
    }

    /**
     * Parses the configuration via a subscription.
     *
     * @param server The server string.
     * @param subid The subscription ID.
     * @param append Whether to append the configurations.
     * @return The number of configurations parsed.
     */
    internal fun parseConfigViaSub(server: String?, subid: String, append: Boolean): Int {
        for (payload in subscriptionPayloads(server, Utils::decode)) {
            if (isUnsupportedSubscriptionClient(payload)) return 0
            val count = if (payload.startsWith('{') || payload.startsWith('[')) {
                parseCustomConfigServer(payload, subid, append)
            } else {
                parseBatchConfig(payload, subid, append)
            }
            if (count > 0) return count
        }
        return 0
    }

    private fun importUrlAsSubscription(url: String, uri: URI): SubscriptionCache {
        val item = SubscriptionItem(remarks = uri.fragment?.trim()?.takeIf(String::isNotEmpty) ?: uri.host, url = url)
        val guid = Utils.getUuid()
        MmkvManager.encodeSubscription(guid, item)
        return SubscriptionCache(guid, item)
    }

    /** Generates a description for the profile.
     *
     * @param profile The profile item.
     * @return The generated description.
     */
    fun generateDescription(profile: ProfileItem): String {
        // Hide xxx:xxx:***/xxx.xxx.xxx.***
        val server = profile.server
        val port = profile.serverPort
        if (server.isNullOrBlank() && port.isNullOrBlank()) return ""

        val addrPart = server?.let {
            if (it.contains(":"))
                it.split(":").take(2).joinToString(":", postfix = ":***")
            else
                it.split('.').dropLast(1).joinToString(".", postfix = ".***")
        } ?: ""

        return "$addrPart : ${port ?: ""}"
    }
}
