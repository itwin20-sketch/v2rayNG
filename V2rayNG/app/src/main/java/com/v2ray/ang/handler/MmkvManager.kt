package com.v2ray.ang.handler

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import com.tencent.mmkv.MMKV
import com.tencent.mmkv.MMKVHandler
import com.tencent.mmkv.MMKVLogLevel
import com.tencent.mmkv.MMKVRecoverStrategic
import com.v2ray.ang.AppConfig
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.AppConfig.DEFAULT_SUBSCRIPTION_ID
import com.v2ray.ang.AppConfig.PREF_CONNECTION_PROFILES
import com.v2ray.ang.AppConfig.PREF_SMART_JOURNAL
import com.v2ray.ang.AppConfig.PREF_IS_BOOTED
import com.v2ray.ang.AppConfig.PREF_ROUTING_RULESET
import com.v2ray.ang.AppConfig.TAG
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.dto.entities.AssetUrlCache
import com.v2ray.ang.dto.entities.AssetUrlItem
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.PingMethod
import com.v2ray.ang.dto.CatalogPingBatch
import com.v2ray.ang.dto.CatalogPingOrder
import com.v2ray.ang.dto.catalogPingStatus
import com.v2ray.ang.dto.supportsTcpPing
import com.v2ray.ang.dto.entities.ServerAffiliationInfo
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.dto.entities.SubscriptionUsageInfo
import com.v2ray.ang.dto.entities.WebDavConfig
import com.v2ray.ang.extension.moveGuid
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop

internal class ProfileStorageException(message: String) : IllegalStateException(message)

object MmkvManager {

    //region private

    private const val ID_MAIN = "MAIN"
    private const val ID_PROFILE_FULL_CONFIG = "PROFILE_FULL_CONFIG"
    private const val ID_SERVER_RAW = "SERVER_RAW"
    private const val ID_SERVER_AFF = "SERVER_AFF"
    private const val ID_SUB = "SUB"
    private const val ID_ASSET = "ASSET"
    private const val ID_SETTING = "SETTING"
    private const val KEY_SELECTED_SERVER = "SELECTED_SERVER"
    private const val KEY_ANG_CONFIGS = "ANG_CONFIGS"
    private const val KEY_SUB_SERVER_PREFIX = "SUB_SERVERS_"
    private const val KEY_SUB_IDS = "SUB_IDS"
    private const val KEY_WEBDAV_CONFIG = "WEBDAV_CONFIG"

    private val recoveryHandler = object : MMKVHandler {
        override fun onMMKVCRCCheckFail(mmapID: String) =
            recoverFromStorageError(mmapID, "CRC check")

        override fun onMMKVFileLengthError(mmapID: String) =
            recoverFromStorageError(mmapID, "file length check")

        override fun wantLogRedirecting(): Boolean = false

        override fun mmkvLog(
            level: MMKVLogLevel,
            file: String,
            line: Int,
            function: String,
            message: String
        ) = Unit
    }

    private val mainStorage by lazy { MMKV.mmkvWithID(ID_MAIN, MMKV.MULTI_PROCESS_MODE) }
    private val profileFullStorage by lazy { MMKV.mmkvWithID(ID_PROFILE_FULL_CONFIG, MMKV.MULTI_PROCESS_MODE) }
    private val serverRawStorage by lazy { MMKV.mmkvWithID(ID_SERVER_RAW, MMKV.MULTI_PROCESS_MODE) }
    private val serverAffStorage by lazy { MMKV.mmkvWithID(ID_SERVER_AFF, MMKV.MULTI_PROCESS_MODE) }
    private val subStorage by lazy { MMKV.mmkvWithID(ID_SUB, MMKV.MULTI_PROCESS_MODE) }
    private val assetStorage by lazy { MMKV.mmkvWithID(ID_ASSET, MMKV.MULTI_PROCESS_MODE) }
    private val settingsStorage by lazy { MMKV.mmkvWithID(ID_SETTING, MMKV.MULTI_PROCESS_MODE) }

    private inline fun <T> withProfileIndexLock(block: () -> T): T {
        return synchronized(mainStorage) {
            mainStorage.lock()
            try {
                block()
            } finally {
                mainStorage.unlock()
            }
        }
    }

    internal fun updateConnectionProfiles(update: (String?) -> String): String? = synchronized(settingsStorage) {
        settingsStorage.lock()
        try {
            val previous = settingsStorage.decodeString(PREF_CONNECTION_PROFILES)
            val next = update(previous)
            next.takeIf { it == previous || settingsStorage.encode(PREF_CONNECTION_PROFILES, it) }
        } finally {
            settingsStorage.unlock()
        }
    }

    internal fun portableBackupSettings(): Map<String, Any> = readPortableSettings(settingsStorage)

    private val portableStrings = listOf(
        AppConfig.PREF_RELAY_CONTROL_PANEL,
        AppConfig.PREF_RELAY_FONT_SIZE,
        "relay_domain_selectors_v1", "relay_glass_wallpaper", "relay_glass_brightness", "relay_glass_blur",
        AppConfig.PREF_RELAY_ACCENT,
        AppConfig.PREF_RELAY_STYLE,
        AppConfig.PREF_RELAY_OPACITY,
        AppConfig.PREF_RELAY_SUB_INTERVAL,
        AppConfig.PREF_LOCAL_DNS_PORT,
        AppConfig.PREF_VPN_DNS,
        AppConfig.PREF_VPN_BYPASS_LAN,
        AppConfig.PREF_VPN_INTERFACE_ADDRESS_CONFIG_INDEX,
        AppConfig.PREF_VPN_MTU,
        AppConfig.PREF_ROUTING_DOMAIN_STRATEGY,
        AppConfig.PREF_ROUTING_RULESET,
        AppConfig.PREF_MUX_CONCURRENCY,
        AppConfig.PREF_MUX_XUDP_CONCURRENCY,
        AppConfig.PREF_MUX_XUDP_QUIC,
        AppConfig.PREF_RELAY_NOISE_TYPE,
        AppConfig.PREF_RELAY_NOISE_PACKET,
        AppConfig.PREF_RELAY_NOISE_DELAY,
        AppConfig.PREF_RELAY_NOISE_RAND,
        AppConfig.PREF_RELAY_NOISE_RAND_RANGE,
        AppConfig.PREF_FRAGMENT_PACKETS,
        AppConfig.PREF_FRAGMENT_LENGTH,
        AppConfig.PREF_FRAGMENT_INTERVAL,
        AppConfig.PREF_FRAGMENT_MAXSPLIT,
        AppConfig.PREF_HYSTERIA_PORT_HOPPING_INTERVAL,
        AppConfig.PREF_OBSERVATORY_LEAST_PING_INTERVAL,
        AppConfig.PREF_OBSERVATORY_LEAST_LOAD_INTERVAL,
        AppConfig.PREF_OBSERVATORY_LEAST_LOAD_METHOD,
        AppConfig.PREF_OBSERVATORY_LEAST_LOAD_SAMPLING,
        AppConfig.PREF_OBSERVATORY_LEAST_LOAD_TIMEOUT,
        AppConfig.PREF_HOME_LAYOUT, // Preserve legacy layout data in portable backups.
        AppConfig.PREF_CONNECTION_PROFILES,
        AppConfig.PREF_SERVICE_LAYOUT,
        AppConfig.PREF_SERVER_BROWSER,
        AppConfig.PREF_LANGUAGE,
        AppConfig.PREF_UI_MODE_NIGHT,
        AppConfig.PREF_SOCKS_PORT,
        AppConfig.PREF_SOCKS_USERNAME,
        AppConfig.PREF_SOCKS_PASSWORD,
        AppConfig.PREF_REMOTE_DNS,
        AppConfig.PREF_DOMESTIC_DNS,
        AppConfig.PREF_DNS_HOSTS,
        AppConfig.PREF_DELAY_TEST_URL,
        AppConfig.PREF_IP_API_URL,
        AppConfig.PREF_LOGLEVEL,
        AppConfig.PREF_OUTBOUND_DOMAIN_RESOLVE_METHOD,
        AppConfig.PREF_MODE,
        AppConfig.PREF_CHECK_UPDATE_PRE_RELEASE,
        AppConfig.PREF_GEO_FILES_SOURCES,
        AppConfig.PREF_HEV_TUNNEL_LOGLEVEL,
        AppConfig.PREF_HEV_TUNNEL_RW_TIMEOUT,
        AppConfig.PREF_AUTO_REMOVE_INVALID_AFTER_TEST,
        AppConfig.PREF_PING_METHOD,
        AppConfig.PREF_PING_TIMEOUT,
        AppConfig.PREF_SMART_PING_ENDPOINT,
        AppConfig.PREF_SMART_PING_CUSTOM_URL,
        AppConfig.PREF_REAL_PING_CONCURRENCY,
        "relay_smart_app_presets_v1", "relay_ota_skip", RECENT_SERVERS_KEY,
    )
    private val portableSwitches = listOf(
        "relay_clean_catalog", "relay_modern_interface",
        AppConfig.PREF_SNIFFING_ENABLED,
        AppConfig.PREF_ROUTE_ONLY_ENABLED,
        AppConfig.PREF_PER_APP_PROXY,
        AppConfig.PREF_BYPASS_APPS,
        AppConfig.PREF_LOCAL_DNS_ENABLED,
        AppConfig.PREF_FAKE_DNS_ENABLED,
        AppConfig.PREF_APPEND_HTTP_PROXY,
        AppConfig.PREF_MUX_ENABLED,
        AppConfig.PREF_RELAY_NOISE_ENABLED,
        AppConfig.PREF_FRAGMENT_ENABLED,
        AppConfig.PREF_RELAY_COUNTRY_GROUPS,
        AppConfig.PREF_RELAY_COMPACT_CATALOG,
        AppConfig.PREF_RELAY_TAB_SWIPES,
        AppConfig.PREF_RELAY_SECURE_SCREEN,
        AppConfig.PREF_RELAY_GESTURES,
        AppConfig.PREF_RELAY_HAPTICS,
        AppConfig.PREF_SPEED_ENABLED,
        AppConfig.PREF_DOCTOR_MONITOR,
        AppConfig.PREF_CONFIRM_REMOVE,
        AppConfig.PREF_DOUBLE_COLUMN_DISPLAY,
        AppConfig.PREF_GROUP_ALL_DISPLAY,
        AppConfig.PREF_DYNAMIC_COLOR,
        AppConfig.PREF_IPV6_ENABLED,
        AppConfig.PREF_PREFER_IPV6,
        AppConfig.PREF_PROXY_SHARING,
        AppConfig.PREF_ENABLE_LOCAL_PROXY,
        AppConfig.PREF_DYNAMIC_SOCKS_PORT,
        AppConfig.PREF_SOCKS_ENABLE_UDP,
        AppConfig.PREF_DNS_VALIDATE_REGION,
        AppConfig.PREF_DNS_PARALLEL_QUERY,
        AppConfig.PREF_DNS_SERVE_STALE,
        AppConfig.PREF_ROOT_MODE_ENABLE,
        AppConfig.PREF_ROOT_LAN_SHARING,
        AppConfig.PREF_USE_HEV_TUNNEL,
        AppConfig.PREF_UPDATE_SUBSCRIPTION,
        AppConfig.PREF_AUTO_TEST_AFTER_UPDATE_SUBSCRIPTION,
        AppConfig.PREF_AUTO_SORT_AFTER_TEST,
        AppConfig.PREF_PING_UNAVAILABLE_LAST,
        "relay_ota_automatic",
    )

    internal fun isPortableSetting(key: String, value: com.google.gson.JsonElement): Boolean = when (key) {
        in portableStrings -> value.isJsonPrimitive && value.asJsonPrimitive.isString
        in portableSwitches -> value.isJsonPrimitive && value.asJsonPrimitive.isBoolean
        AppConfig.PREF_PER_APP_PROXY_SET, AppConfig.PREF_FAVORITE_SERVERS ->
            value.isJsonArray && value.asJsonArray.size() <= 20_000 &&
                value.asJsonArray.all { it.isJsonPrimitive && it.asJsonPrimitive.isString && it.asString.length <= 255 }
        else -> false
    }

    private fun readPortableSettings(store: MMKV): Map<String, Any> = buildMap {
        portableStrings.forEach { key -> store.decodeString(key)?.let { put(key, it) } }
        portableSwitches.forEach { key -> if (store.containsKey(key)) put(key, store.decodeBool(key)) }
        store.decodeStringSet(AppConfig.PREF_PER_APP_PROXY_SET)?.let { put(AppConfig.PREF_PER_APP_PROXY_SET, it.sorted()) }
        store.decodeStringSet(AppConfig.PREF_FAVORITE_SERVERS)?.let { put(AppConfig.PREF_FAVORITE_SERVERS, it.toList()) }
    }

    internal fun portableBackupCatalog(): Triple<List<SubscriptionCache>, Map<String, List<String>>, Map<String, RelayBackupServer>> =
        withProfileIndexLock {
            val ids = decodeSubsList().ifEmpty { subStorage.allKeys().orEmpty().toList() }
            val subscriptions = ids.map { id -> SubscriptionCache(id, checkNotNull(decodeSubscription(id))) }
            val order = (listOf(DEFAULT_SUBSCRIPTION_ID) + subscriptions.map { it.guid }).distinct()
                .associateWith { decodeServerList(it).toList() }
            val servers = order.values.flatten().distinct().associateWith { guid ->
                val profile = checkNotNull(decodeServerConfig(guid))
                RelayBackupServer(profile, decodeServerRaw(guid), serverAlias(guid), decodeServerAffiliationInfo(guid))
            }
            Triple(subscriptions, order, servers)
        }

    internal fun <T> withRestoreStores(run: () -> T): T {
        val stores = listOf(mainStorage, subStorage, profileFullStorage, serverRawStorage, serverAffStorage, assetStorage, settingsStorage)
        val locked = mutableListOf<MMKV>()
        try {
            for (store in stores) {
                if (!store.tryLock()) throw RelayBackupRestore.Busy(RelayBackupRestore.Blocker.Storage)
                locked.add(store)
            }
            return run()
        } finally {
            locked.asReversed().forEach(MMKV::unlock)
        }
    }

    private fun isRestoreIndex(key: String) =
        key == KEY_SELECTED_SERVER || key == KEY_SUB_IDS || key == KEY_ANG_CONFIGS || key.startsWith(KEY_SUB_SERVER_PREFIX)

    private fun snapshotStrings(store: MMKV, include: (String) -> Boolean = { true }): Map<String, String> =
        store.allKeys().orEmpty().filter(include).associateWith { key -> checkNotNull(store.decodeString(key)) }

    internal fun captureRestoreState(customRouting: String?): RelayRestoreState {
        val settings = readPortableSettings(settingsStorage).toMutableMap()
        decodeSettingsStringSet(AppConfig.PREF_FAVORITE_SERVERS)?.let { settings[AppConfig.PREF_FAVORITE_SERVERS] = it.sorted() }
        return RelayRestoreState(
            snapshotStrings(mainStorage, ::isRestoreIndex),
            snapshotStrings(subStorage),
            snapshotStrings(profileFullStorage),
            snapshotStrings(serverRawStorage),
            snapshotStrings(serverAffStorage),
            snapshotStrings(assetStorage),
            com.google.gson.Gson().toJsonTree(settings).asJsonObject,
            snapshotStrings(settingsStorage) { it.startsWith(RelayRestoreState.ALIAS_PREFIX) },
            customRouting,
        )
    }

    internal fun applyRestoreState(state: RelayRestoreState) {
        fun replace(store: MMKV, values: Map<String, String>, include: (String) -> Boolean = { true }) {
            val stale = store.allKeys().orEmpty().filter { include(it) && it !in values }
            if (stale.isNotEmpty()) store.removeValuesForKeys(stale.toTypedArray())
            values.forEach { (key, value) -> check(include(key) && store.encode(key, value)) }
        }

        replace(subStorage, state.subscriptions)
        replace(profileFullStorage, state.profiles)
        replace(serverRawStorage, state.raw)
        replace(serverAffStorage, state.ping)
        replace(assetStorage, state.assets)
        replace(settingsStorage, state.aliases) { it.startsWith(RelayRestoreState.ALIAS_PREFIX) }
        val preferences = portableStrings + portableSwitches + AppConfig.PREF_PER_APP_PROXY_SET + AppConfig.PREF_FAVORITE_SERVERS
        preferences.filterNot(state.settings::has).forEach(settingsStorage::removeValueForKey)
        state.settings.entrySet().forEach { (key, value) ->
            check(isPortableSetting(key, value))
            check(when {
                value.isJsonArray -> settingsStorage.encode(key, value.asJsonArray.map { it.asString }.toSet())
                value.asJsonPrimitive.isBoolean -> settingsStorage.encode(key, value.asBoolean)
                else -> settingsStorage.encode(key, value.asString)
            })
        }
        replace(mainStorage, state.main, ::isRestoreIndex)
        listOf(mainStorage, subStorage, profileFullStorage, serverRawStorage, serverAffStorage, assetStorage, settingsStorage)
            .forEach(MMKV::sync)
    }

    internal fun readLegacyBackup(directory: java.io.File): RelayPortableBackup.Payload {
        val opened = mutableListOf<MMKV>()
        fun store(id: String): MMKV? {
            val data = directory.resolve(id)
            if (!data.exists()) return null
            check(data.isFile && directory.resolve("$id.crc").isFile)
            check(MMKV.isFileValid(id, directory.absolutePath))
            return checkNotNull(MMKV.mmkvWithID(id, MMKV.SINGLE_PROCESS_MODE, null, directory.absolutePath))
                .also(opened::add)
        }

        return try {
            val main = store(ID_MAIN)
            val subscriptions = store(ID_SUB)
            val profiles = store(ID_PROFILE_FULL_CONFIG)
            val raw = store(ID_SERVER_RAW)
            val affiliation = store(ID_SERVER_AFF)
            val assetUrls = store(ID_ASSET)
            val settings = store(ID_SETTING)
            check(opened.isNotEmpty())
            fun index(key: String) = main?.decodeString(key)?.let {
                checkNotNull(JsonUtil.fromJsonSafe(it, Array<String>::class.java)).toList()
            }.orEmpty()
            val ids = index(KEY_SUB_IDS).ifEmpty { subscriptions?.allKeys().orEmpty().toList() }
            val subscriptionsList = ids.map { id ->
                SubscriptionCache(id, checkNotNull(JsonUtil.fromJsonSafe(
                    checkNotNull(subscriptions?.decodeString(id)), SubscriptionItem::class.java,
                )))
            }
            val order = (listOf(DEFAULT_SUBSCRIPTION_ID) + ids).distinct().associateWith { index(serverListKey(it)) }
            val migratedOrder = if (order.values.all(List<String>::isEmpty) && index(KEY_ANG_CONFIGS).isNotEmpty()) {
                mapOf(DEFAULT_SUBSCRIPTION_ID to index(KEY_ANG_CONFIGS)) + order.filterKeys { it != DEFAULT_SUBSCRIPTION_ID }
            } else order
            val servers = migratedOrder.values.flatten().distinct().associateWith { guid ->
                val profile = checkNotNull(JsonUtil.fromJsonSafe(
                    checkNotNull(profiles?.decodeString(guid)), ProfileItem::class.java,
                ))
                RelayBackupServer(profile, raw?.decodeString(guid), settings?.decodeString("relay_server_alias_$guid"),
                    affiliation?.decodeString(guid)?.let { JsonUtil.fromJsonSafe(it, ServerAffiliationInfo::class.java) })
            }
            val preferences = settings?.let(::readPortableSettings).orEmpty()
            val assets = assetUrls?.allKeys().orEmpty().map { id ->
                AssetUrlCache(id, checkNotNull(JsonUtil.fromJsonSafe(
                    checkNotNull(assetUrls?.decodeString(id)), AssetUrlItem::class.java,
                )))
            }
            RelayPortableBackup.Payload(
                directory.lastModified(), null, subscriptionsList, migratedOrder, servers, preferences,
                assets, main?.decodeString(KEY_SELECTED_SERVER), 0, null,
                assets.isNotEmpty() || servers.values.any { it.raw != null }, 0,
            )
        } finally {
            opened.asReversed().forEach(MMKV::close)
        }
    }

    private const val RECENT_SERVERS_KEY = "relay_recent_servers"
    private val recentServerDispatcher = Dispatchers.IO.limitedParallelism(1)
    // Persistence owns these writes so stopping a VPN session cannot discard its history entry.
    private val recentServerWrites = CoroutineScope(SupervisorJob() + recentServerDispatcher)

    private fun readRecentServers(): List<String> =
        recentServerOrder(settingsStorage.decodeString(RECENT_SERVERS_KEY).orEmpty().lines())

    internal suspend fun recentServers(): List<String> = withContext(recentServerDispatcher) { readRecentServers() }

    internal fun serverAlias(guid: String): String? =
        decodeSettingsString("relay_server_alias_$guid")?.takeIf(String::isNotBlank)

    internal fun setServerAlias(guid: String, alias: String?): Boolean =
        encodeSettings("relay_server_alias_$guid", alias?.trim()?.take(100)?.takeIf(String::isNotBlank))

    internal fun recordRecentServer(guid: String) {
        recentServerWrites.launch { updateRecentServers(guid) }
    }

    internal suspend fun clearRecentServers() = withContext(recentServerDispatcher) { updateRecentServers(null) }

    private fun updateRecentServers(guid: String?): Unit = synchronized(settingsStorage) {
        settingsStorage.lock()
        try {
            val entries = if (guid == null) emptyList() else recentServerOrder(listOf(guid) + readRecentServers())
            if (!settingsStorage.encode(RECENT_SERVERS_KEY, entries.joinToString("\n"))) {
                com.v2ray.ang.util.LogUtil.w(message = "Unable to update recent servers")
            }
        } finally {
            settingsStorage.unlock()
        }
    }

    internal fun updateSmartJournal(update: (String) -> String): Boolean = synchronized(settingsStorage) {
        settingsStorage.lock()
        try {
            settingsStorage.encode(PREF_SMART_JOURNAL, update(settingsStorage.decodeString(PREF_SMART_JOURNAL).orEmpty()))
        } finally {
            settingsStorage.unlock()
        }
    }

    private fun removeProfilePayloads(guids: Collection<String>) {
        if (guids.isEmpty()) return
        val keys = guids.toTypedArray()
        profileFullStorage.removeValuesForKeys(keys)
        serverAffStorage.removeValuesForKeys(keys)
        serverRawStorage.removeValuesForKeys(keys)
    }

    private fun requireStorageWrite(success: Boolean, message: String) {
        if (!success) throw ProfileStorageException(message)
    }

    private fun persistServerList(serverList: List<String>, subscriptionId: String): Boolean {
        return mainStorage.encode(serverListKey(subscriptionId), JsonUtil.toJson(serverList))
    }

    private fun serverListKey(subscriptionId: String): String {
        return "$KEY_SUB_SERVER_PREFIX${getSubscriptionId(subscriptionId)}"
    }

    /**
     * Returns every server referenced outside the target group, or null if the raw indexes
     * cannot provide a complete view.
     */
    private fun decodeServersReferencedByOtherGroups(subscriptionId: String): Set<String>? {
        val targetKey = serverListKey(subscriptionId)
        val keys = mainStorage.allKeys() ?: return null
        if (targetKey !in keys) return null

        val referencedServers = mutableSetOf<String>()
        for (key in keys) {
            if (!key.startsWith(KEY_SUB_SERVER_PREFIX) || key == targetKey) continue

            val json = mainStorage.decodeString(key)
            if (json.isNullOrBlank()) return null
            val serverIds = JsonUtil.fromJsonSafe(json, Array<String>::class.java) ?: return null
            referencedServers.addAll(serverIds)
        }
        return referencedServers
    }

    //endregion

    /**
     * Initializes MMKV with best-effort recovery so a damaged store is not silently discarded.
     */
    fun initialize(context: Context) {
        val logLevel = if (BuildConfig.DEBUG) {
            MMKVLogLevel.LevelDebug
        } else {
            MMKVLogLevel.LevelInfo
        }
        MMKV.initialize(
            context,
            context.filesDir.resolve("mmkv").absolutePath,
            null,
            logLevel,
            recoveryHandler
        )
    }

    private fun recoverFromStorageError(mmapID: String, error: String): MMKVRecoverStrategic {
        Log.e(TAG, "MMKV $error failed for $mmapID; attempting data recovery")
        return MMKVRecoverStrategic.OnErrorRecover
    }

    //region Server

    /**
     * Reads the legacy server list from KEY_ANG_CONFIGS for migration.
     * This method is for migration purposes only.
     *
     * @return The JSON string of legacy server list, or null if not exists.
     */
    fun readLegacyServerList(): String? {
        return mainStorage.decodeString(KEY_ANG_CONFIGS)
    }


    /**
     * Gets the selected server GUID.
     *
     * @return The selected server GUID.
     */
    fun getSelectServer(): String? {
        return mainStorage.decodeString(KEY_SELECTED_SERVER)
    }

    /**
     * Sets the selected server GUID.
     *
     * @param guid The server GUID.
     */
    fun setSelectServer(guid: String) {
        withProfileIndexLock {
            mainStorage.encode(KEY_SELECTED_SERVER, guid)
        }
    }

    /**
     * Encodes the server list for a given subscription.
     * Saves to the subscription's serverList (including default subscription for ungrouped servers).
     *
     * @param serverList The list of server GUIDs.
     * @param subscriptionId The subscription ID.
     */
    fun encodeServerList(serverList: MutableList<String>, subscriptionId: String) {
        withProfileIndexLock {
            persistServerList(serverList, subscriptionId)
        }
    }

    /** Reorder the complete stored index without replacing it with a filtered or stale UI snapshot. */
    internal fun moveServerInGroup(groupId: String, fromGuid: String, toGuid: String): List<String>? =
        withProfileIndexLock {
            val order = decodeServerList(groupId)
            if (!order.moveGuid(fromGuid, toGuid)) return@withProfileIndexLock null
            requireStorageWrite(persistServerList(order, groupId), "Failed to save profile order")
            order
        }

    internal fun sortServersByTestDelay(subscriptionId: String, batch: CatalogPingBatch? = null) {
        withProfileIndexLock {
            // Read and publish under the same lock as refresh/import so sorting cannot restore a stale index.
            val order = decodeServerList(subscriptionId)
            if (order.isEmpty()) return@withProfileIndexLock

            val affiliations = order.associateWith(::decodeServerAffiliationInfo)
            val requested = batch?.method ?: SettingsManager.getPingMethod()
            val now = System.currentTimeMillis()
            // An explicit sort without a running batch uses one common network for the whole group.
            val network = batch?.network ?: affiliations.values.asSequence()
                .flatMap { it?.pingMeasurements.orEmpty().asSequence() }
                .filter { it.value.measuredAt <= now }
                .maxByOrNull { it.value.measuredAt }?.key?.substringBefore(':')
            val keys = affiliations.mapValues { (guid, affiliation) ->
                val samples = affiliation?.pingMeasurements.orEmpty()
                val tcp = network?.let { samples[PingMeasurement.key(it, PingMethod.Tcp)] }
                val proxy = network?.let { samples[PingMeasurement.key(it, PingMethod.Real)] }
                val unsupportedTcp = (requested == PingMethod.Tcp || tcp != null && proxy == null) &&
                    decodeServerConfig(guid)?.supportsTcpPing() == false
                val unverified = batch?.unverified?.get(guid)
                val canUseTcpFallback = proxy == null && !unsupportedTcp && unverified != PingMethod.Real &&
                    (tcp != null || unverified == PingMethod.Tcp)
                val method = if (requested == PingMethod.Tcp || canUseTcpFallback) PingMethod.Tcp else PingMethod.Real
                val sample = if (method == PingMethod.Tcp) tcp else proxy
                val status = catalogPingStatus(sample, now,
                    affiliation?.testDelayMillis?.takeIf { method == PingMethod.Real && samples.isEmpty() } ?: 0,
                    (method == PingMethod.Tcp && unsupportedTcp) || unverified == method)
                CatalogPingOrder(status, method, sample?.delayMillis ?: 0)
            }
            val sorted = order.sortedBy(keys::getValue)
            if (sorted != order && !persistServerList(sorted, subscriptionId)) {
                LogUtil.w(TAG, "Failed to save profile order: $subscriptionId")
            }
        }
    }


    /**
     * Decodes the server list for a given subscription.
     * If subscriptionId is empty, returns ungrouped servers.
     * Otherwise, returns servers from the specified subscription's serverList.
     *
     * @param subscriptionId The subscription ID.
     * @return The list of server GUIDs.
     */
    fun decodeServerList(subscriptionId: String): MutableList<String> {
        val json = mainStorage.decodeString(serverListKey(subscriptionId))
        return if (json.isNullOrBlank()) {
            mutableListOf()
        } else {
            JsonUtil.fromJsonSafe(json, Array<String>::class.java)?.toMutableList() ?: mutableListOf()
        }
    }

    /**
     * Decodes all server list (merged from all subscriptions including default subscription).
     * Use this when you need the complete server list.
     *
     * @return The list of all server GUIDs.
     */
    fun decodeAllServerList(): MutableList<String> {
        val allServers = mutableListOf<String>()
        val subsList = decodeSubsList()

        // If DEFAULT_SUBSCRIPTION_ID is not in the subscriptions list, add its servers
        if (!subsList.contains(DEFAULT_SUBSCRIPTION_ID)) {
            allServers.addAll(decodeServerList(DEFAULT_SUBSCRIPTION_ID))
        }

        // Add servers from all subscriptions
        subsList.forEach { guid ->
            allServers.addAll(decodeServerList(guid))
        }

        return allServers
    }

    internal fun readCatalogProfiles(groupId: String): List<Pair<String, ProfileItem>> =
        readCatalogIndex(groupId).mapNotNull { (guid, profile) -> profile?.let { guid to it } }

    internal fun readCatalogIndex(groupId: String, requestedGuids: List<String>? = null): Map<String, ProfileItem?> =
        withProfileIndexLock {
            val guids = if (groupId.isEmpty()) decodeAllServerList() else decodeServerList(groupId)
            val selected = if (requestedGuids == null) guids else {
                val indexed = guids.toHashSet()
                requestedGuids.filter(indexed::contains)
            }
            selected.distinct().associateWith(::decodeServerConfig)
        }


    /**
     * Decodes the server configuration.
     *
     * @param guid The server GUID.
     * @return The server configuration.
     */
    fun decodeServerConfig(guid: String): ProfileItem? {
        if (guid.isBlank()) {
            return null
        }
        val json = profileFullStorage.decodeString(guid)
        if (json.isNullOrBlank()) {
            return null
        }
        return JsonUtil.fromJsonSafe(json, ProfileItem::class.java)
    }


    /**
     * Encodes the server configuration.
     *
     * @param guid The server GUID.
     * @param config The server configuration.
     * @return The server GUID.
     */
    fun encodeServerConfig(guid: String, config: ProfileItem): String {
        val key = guid.ifBlank { Utils.getUuid() }
        withProfileIndexLock {
            requireStorageWrite(
                profileFullStorage.encode(key, JsonUtil.toJson(config)),
                "Failed to save profile payload",
            )

            // Use default subscription for servers without subscription
            val subId = getSubscriptionId(config.subscriptionId)
            val serverList = decodeServerList(subId)

            if (!serverList.contains(key)) {
                serverList.add(0, key)
                requireStorageWrite(
                    persistServerList(serverList, subId),
                    "Failed to publish profile index",
                )
                if (getSelectServer().isNullOrBlank()) {
                    requireStorageWrite(
                        mainStorage.encode(KEY_SELECTED_SERVER, key),
                        "Failed to update selected profile",
                    )
                }
            }
        }

        return key
    }

    /**
     * Saves a profile batch before publishing its group index and removing replaced payloads.
     *
     * @param profiles Generated GUIDs and parsed profiles, in insertion order.
     * @param rawConfigs Optional raw configuration payloads keyed by profile GUID.
     * @param subscriptionId The destination subscription ID.
     * @param append Whether to append to the existing group index.
     */
    internal fun saveServerProfiles(
        profiles: Map<String, ProfileItem>,
        rawConfigs: Map<String, String>,
        subscriptionId: String,
        append: Boolean,
    ) {
        if (profiles.isEmpty()) return

        withProfileIndexLock {
            val isSubscription = subscriptionId.isNotBlank() && subscriptionId != DEFAULT_SUBSCRIPTION_ID
            if (isSubscription && decodeSubscription(subscriptionId) == null) {
                throw ProfileStorageException("Subscription was removed before profile storage")
            }
            val previousOrder = decodeServerList(subscriptionId).toList()
            val replacedServers = if (append) emptyList() else previousOrder
            val previous = replacedServers.associateWith(::decodeServerConfig)
            val retained = ProfileReplacement.unchangedProfileIds(previous, profiles) { old, fresh ->
                ProfileReplacement.sameRawPayload(
                    serverRawStorage.decodeString(old), rawConfigs[fresh],
                    ignoreRemarks = profiles[fresh]?.configType == EConfigType.CUSTOM,
                )
            }
            val replacementProfiles = profiles.entries.associate { (guid, profile) ->
                (retained[guid] ?: guid) to profile
            }
            val previousSelection = getSelectServer()
            // A background refresh must not change the daemon's selected profile.
            val replacementSelection = previousSelection?.takeIf { it in retained.values || isSubscription }
                ?: ProfileReplacement.findSelectedReplacement(
                    profiles = replacementProfiles,
                    currentSelection = previousSelection,
                    selectedProfile = previousSelection?.let(previous::get),
                )

            val existing = if (append) {
                previousOrder
            } else {
                ProfileReplacement.findKeptGroups(replacedProfiles = previous, profiles = profiles.values)
            }
            val serverList = ProfileReplacement.prependNewProfiles(existing, replacementProfiles.keys)

            val renamedPayloads = mutableMapOf<String, String>()
            val renamedRawPayloads = mutableMapOf<String, String>()
            var indexPublished = false
            try {
                profiles.forEach { (guid, profile) ->
                    if (guid in retained) return@forEach
                    requireStorageWrite(
                        profileFullStorage.encode(guid, JsonUtil.toJson(profile)),
                        "Failed to save profile payload",
                    )
                    rawConfigs[guid]?.let { raw ->
                        requireStorageWrite(
                            serverRawStorage.encode(guid, raw),
                            "Failed to save raw profile payload",
                        )
                    }
                }

                retained.forEach { (fresh, old) ->
                    val oldProfile = checkNotNull(previous[old])
                    val name = profiles.getValue(fresh).remarks
                    if (name == oldProfile.remarks) return@forEach
                    renamedPayloads[old] = profileFullStorage.decodeString(old)
                        ?: throw ProfileStorageException("Missing retained profile payload")
                    requireStorageWrite(
                        profileFullStorage.encode(old, JsonUtil.toJson(oldProfile.copy(remarks = name))),
                        "Failed to save retained profile name",
                    )
                    rawConfigs[fresh]?.let { raw ->
                        renamedRawPayloads[old] = serverRawStorage.decodeString(old)
                            ?: throw ProfileStorageException("Missing retained raw profile payload")
                        requireStorageWrite(serverRawStorage.encode(old, raw), "Failed to save retained raw profile name")
                    }
                }

                requireStorageWrite(
                    persistServerList(serverList, subscriptionId),
                    "Failed to publish profile index",
                )
                indexPublished = true
                replacementSelection?.takeIf { it != previousSelection }?.let { guid ->
                    requireStorageWrite(
                        mainStorage.encode(KEY_SELECTED_SERVER, guid),
                        "Failed to update selected profile",
                    )
                }
            } catch (error: ProfileStorageException) {
                val restored = !indexPublished || persistServerList(previousOrder, subscriptionId)
                if (restored) {
                    renamedPayloads.forEach { (guid, payload) ->
                        if (!profileFullStorage.encode(guid, payload)) {
                            LogUtil.e(TAG, "Failed to restore retained profile name: $guid")
                        }
                    }
                    renamedRawPayloads.forEach { (guid, payload) ->
                        if (!serverRawStorage.encode(guid, payload)) {
                            LogUtil.e(TAG, "Failed to restore retained raw profile name: $guid")
                        }
                    }
                    removeProfilePayloads(profiles.keys - retained.keys)
                } else LogUtil.e(TAG, "Failed to restore subscription index: $subscriptionId")
                throw error
            }
            if (replacedServers.isEmpty()) return@withProfileIndexLock

            val protectedServer = replacementSelection ?: previousSelection
            val referencedByOtherGroups = decodeServersReferencedByOtherGroups(subscriptionId)
            val removablePayloads = ProfileReplacement.findRemovablePayloads(
                replacedServers = replacedServers,
                replacementServers = serverList.toSet(),
                protectedServer = protectedServer,
                serversReferencedByOtherGroups = referencedByOtherGroups,
            )
            removeProfilePayloads(removablePayloads)
        }
    }

    /**
     * Removes the server configuration.
     *
     * @param guid The server GUID.
     */
    fun removeServer(guid: String) {
        if (guid.isBlank()) {
            return
        }

        // Get config to determine which subscription to update
        val config = decodeServerConfig(guid)
        val subId = getSubscriptionId(config?.subscriptionId)

        // Remove from appropriate server list
        val serverList = decodeServerList(subId)
        serverList.remove(guid)
        encodeServerList(serverList, subId)

        // Clean up storage
        if (getSelectServer() == guid) {
            mainStorage.remove(KEY_SELECTED_SERVER)
        }
        profileFullStorage.remove(guid)
        serverAffStorage.remove(guid)
    }

    /**
     * Removes the server configurations via subscription ID.
     *
     * @param subscriptionId The subscription ID.
     */
    fun removeServerViaSubid(subscriptionId: String?) {
        val subId = getSubscriptionId(subscriptionId)
        val serverList = decodeServerList(subId)

        // Remove all servers in the list
        serverList.forEach { guid ->
            if (getSelectServer() == guid) {
                mainStorage.remove(KEY_SELECTED_SERVER)
            }
            profileFullStorage.remove(guid)
            serverAffStorage.remove(guid)
        }

        serverList.clear()
        encodeServerList(serverList, subId)
    }

    /**
     * Removes multiple server configurations from a subscription.
     *
     * @param guids The list of server GUIDs.
     * @param subscriptionId The subscription ID.
     */
    fun removeServers(guids: List<String>, subscriptionId: String) {
        if (guids.isEmpty()) return
        val subId = getSubscriptionId(subscriptionId)
        val serverList = decodeServerList(subId)
        if (serverList.removeAll(guids)) {
            encodeServerList(serverList, subId)
        }

        val selectedServer = getSelectServer()
        guids.forEach { guid ->
            if (selectedServer == guid) {
                mainStorage.remove(KEY_SELECTED_SERVER)
            }
            profileFullStorage.remove(guid)
            serverAffStorage.remove(guid)
            serverRawStorage.remove(guid)
        }
    }

    /**
     * Decodes the server affiliation information.
     *
     * @param guid The server GUID.
     * @return The server affiliation information.
     */
    fun decodeServerAffiliationInfo(guid: String): ServerAffiliationInfo? {
        if (guid.isBlank()) {
            return null
        }
        val json = serverAffStorage.decodeString(guid)
        if (json.isNullOrBlank()) {
            return null
        }
        return JsonUtil.fromJsonSafe(json, ServerAffiliationInfo::class.java)
    }

    @Synchronized
    fun recordServerPing(guid: String, network: String, method: PingMethod, delay: Long, now: Long,
        failure: com.v2ray.ang.dto.PingFailure? = null, confirmed: Boolean = false): Long {
        serverAffStorage.lock()
        try {
            if (decodeServerConfig(guid) == null) return 0
            val aff = decodeServerAffiliationInfo(guid) ?: ServerAffiliationInfo()
            val key = PingMeasurement.key(network, method)
            val measurements = aff.pingMeasurements.orEmpty()
            val previous = measurements[key]
            if ((previous?.measuredAt ?: 0) > now) return 0
            val measurement = PingMeasurement.record(previous, delay, now, failure, confirmed)
            val result = if (method == PingMethod.Real && network in setOf("Wifi", "Mobile")) {
                val history = previous?.history.orEmpty() + com.v2ray.ang.dto.PingHistorySample(now, if (delay < 0) -1 else delay.coerceAtLeast(1))
                measurement.copy(history = com.v2ray.ang.dto.retainPingHistory(history, now))
            } else measurement
            aff.pingMeasurements = measurements + (key to result)
            // Keep TCP out of the existing real-delay ranking and deletion criteria.
            if (method == PingMethod.Real && !result.failedOnce) aff.testDelayMillis = result.delayMillis
            if (!serverAffStorage.encode(guid, JsonUtil.toJson(aff))) return 0
            return if (result.isStale(now)) 0 else result.delayMillis
        } finally {
            serverAffStorage.unlock()
        }
    }

    /**
     * Clears all test delay results.
     *
     * @param keys The list of server GUIDs.
     */
    fun clearAllTestDelayResults(keys: List<String>?) {
        keys?.forEach { key ->
            decodeServerAffiliationInfo(key)?.let { aff ->
                aff.testDelayMillis = 0
                aff.pingMeasurements = null
                serverAffStorage.encode(key, JsonUtil.toJson(aff))
            }
        }
    }

    /**
     * Removes all server configurations.
     *
     * @return The number of server configurations removed.
     */
    fun removeAllServer(): Int {
        val count = profileFullStorage.allKeys()?.count() ?: 0
        profileFullStorage.clearAll()
        serverAffStorage.clearAll()
        serverRawStorage.clearAll()

        decodeSubscriptions().forEach { sub ->
            encodeServerList(mutableListOf(), sub.guid)
        }
        return count
    }

    /**
     * Removes invalid server configurations.
     *
     * @param guid The server GUID.
     * @return The number of server configurations removed.
     */
    fun removeInvalidServer(guid: String): Int {
        var count = 0
        if (guid.isNotEmpty()) {
            decodeServerAffiliationInfo(guid)?.let { aff ->
                if (aff.testDelayMillis < 0L) {
                    removeServer(guid)
                    count++
                }
            }
        } else {
            serverAffStorage.allKeys()?.forEach { key ->
                decodeServerAffiliationInfo(key)?.let { aff ->
                    if (aff.testDelayMillis < 0L) {
                        removeServer(key)
                        count++
                    }
                }
            }
        }
        return count
    }

    /**
     * Encodes the raw server configuration.
     *
     * @param guid The server GUID.
     * @param config The raw server configuration.
     */
    fun encodeServerRaw(guid: String, config: String) {
        serverRawStorage.encode(guid, config)
    }

    /**
     * Decodes the raw server configuration.
     *
     * @param guid The server GUID.
     * @return The raw server configuration.
     */
    fun decodeServerRaw(guid: String): String? {
        return serverRawStorage.decodeString(guid)
    }

    /**
     * Removes profile payloads that are provably absent from their raw SUB_SERVERS_* index.
     *
     * SUB_IDS and SUB are intentionally ignored: either store can be missing after MMKV
     * recovery while the group indexes still identify live profiles. If any group index or
     * profile payload needed for a decision is unreadable, that data is preserved.
     *
     * @return The number of profile payloads removed, or null if cleanup could not run safely.
     */
    internal fun removeOrphanedServerProfiles(): Int? = synchronized(mainStorage) {
        mainStorage.lock()
        try {
            val indexedServersBySubscription = mainStorage.allKeys().orEmpty()
                .asSequence()
                .filter { key -> key.startsWith(KEY_SUB_SERVER_PREFIX) }
                .associate { key ->
                    val subscriptionId = key.removePrefix(KEY_SUB_SERVER_PREFIX)
                    val json = mainStorage.decodeString(key)
                    val serverIds = if (json.isNullOrBlank()) {
                        null
                    } else {
                        JsonUtil.fromJsonSafe(json, Array<String>::class.java)?.toSet()
                    }
                    subscriptionId to serverIds
                }

            val profiles = profileFullStorage.allKeys().orEmpty().map { guid ->
                StoredProfileReference(
                    guid = guid,
                    subscriptionId = decodeServerConfig(guid)?.subscriptionId,
                )
            }
            val orphans = OrphanProfileCleaner.findOrphans(
                profiles = profiles,
                indexedServersBySubscription = indexedServersBySubscription,
                selectedServer = getSelectServer(),
            ) ?: return@synchronized null

            if (orphans.isNotEmpty()) {
                val keys = orphans.toTypedArray()
                profileFullStorage.removeValuesForKeys(keys)
                serverAffStorage.removeValuesForKeys(keys)
                serverRawStorage.removeValuesForKeys(keys)
            }
            orphans.size
        } finally {
            mainStorage.unlock()
        }
    }

    //endregion

    //region Subscriptions

    private fun getSubscriptionId(subscriptionId: String?): String {
        return subscriptionId?.ifEmpty { DEFAULT_SUBSCRIPTION_ID } ?: DEFAULT_SUBSCRIPTION_ID
    }

    /**
     * Initializes the subscription list.
     */
    private fun initSubsList() {
        val subsList = decodeSubsList()
        if (subsList.isNotEmpty()) {
            return
        }
        subStorage.allKeys()?.forEach { key ->
            subsList.add(key)
        }
        encodeSubsList(subsList)
    }

    /**
     * Decodes the subscriptions.
     *
     * @return The list of subscriptions.
     */
    fun decodeSubscriptions(): List<SubscriptionCache> {
        initSubsList()

        val subscriptions = mutableListOf<SubscriptionCache>()
        decodeSubsList().forEach { key ->
            val json = subStorage.decodeString(key)
            if (!json.isNullOrBlank()) {
                val item = JsonUtil.fromJsonSafe(json, SubscriptionItem::class.java) ?: SubscriptionItem()
                subscriptions.add(SubscriptionCache(key, item))
            }
        }
        return subscriptions
    }

    /**
     * Removes the subscription.
     *
     * @param subid The subscription ID.
     */
    fun removeSubscription(subid: String) {
        withSubscriptionLock {
            subStorage.remove(subid)
            val subsList = decodeSubsList()
            subsList.remove(subid)
            encodeSubsList(subsList)
        }
        SubscriptionCatalogState.remove(subid)
        removeServerViaSubid(subid)
    }

    private inline fun <T> withSubscriptionLock(block: () -> T): T = synchronized(subStorage) {
        subStorage.lock()
        try {
            block()
        } finally {
            subStorage.unlock()
        }
    }

    internal fun recordSubscriptionRefresh(id: String, url: String, usage: SubscriptionUsageInfo?): SubscriptionItem? =
        withSubscriptionLock {
            val current = decodeSubscription(id)?.takeIf { it.url == url } ?: return@withSubscriptionLock null
            current.lastUpdated = System.currentTimeMillis()
            current.usageInfo = usage
            if (subStorage.encode(id, JsonUtil.toJson(current))) current else {
                LogUtil.w(TAG, "Failed to persist subscription refresh metadata for $id")
                null
            }
        }

    internal fun updateSubscriptionPresentation(id: String, edit: (SubscriptionItem) -> SubscriptionItem): Boolean =
        withSubscriptionLock {
            val current = decodeSubscription(id) ?: return@withSubscriptionLock false
            storeSubscription(id, edit(current))
            true
        }

    internal fun subscriptionUsedBySmartConnect(id: String): Boolean {
        val profiles = com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage.decode(decodeSettingsString(PREF_CONNECTION_PROFILES))
        val assigned = setOfNotNull(profiles.wifi.primary, profiles.mobile.primary) +
            profiles.wifi.reserves + profiles.mobile.reserves
        return decodeServerList(id).any(assigned::contains)
    }

    internal fun saveSubscriptionSettings(id: String, settings: SubscriptionItem) = withSubscriptionLock {
        val previous = decodeSubscription(id)?.takeIf { it.url == settings.url }
        storeSubscription(id, settings.copy(lastUpdated = previous?.lastUpdated ?: 0L, usageInfo = previous?.usageInfo))
    }

    /**
     * Encodes the subscription.
     *
     * @param guid The subscription GUID.
     * @param subItem The subscription item.
     */
    fun encodeSubscription(guid: String, subItem: SubscriptionItem) = withSubscriptionLock {
        storeSubscription(guid.ifBlank(Utils::getUuid), subItem)
    }

    private fun storeSubscription(key: String, subItem: SubscriptionItem) {
        subStorage.encode(key, JsonUtil.toJson(subItem))

        val subsList = decodeSubsList()
        if (!subsList.contains(key)) {
            subsList.add(key)
            encodeSubsList(subsList)
        }
    }

    /**
     * Decodes the subscription.
     *
     * @param subscriptionId The subscription ID.
     * @return The subscription item.
     */
    fun decodeSubscription(subscriptionId: String): SubscriptionItem? {
        val json = subStorage.decodeString(subscriptionId) ?: return null
        return JsonUtil.fromJsonSafe(json, SubscriptionItem::class.java)
    }

    /**
     * Encodes the subscription list.
     *
     * @param subsList The list of subscription IDs.
     */
    fun encodeSubsList(subsList: MutableList<String>) {
        mainStorage.encode(KEY_SUB_IDS, JsonUtil.toJson(subsList))
    }

    /**
     * Decodes the subscription list.
     *
     * @return The list of subscription IDs.
     */
    fun decodeSubsList(): MutableList<String> {
        val json = mainStorage.decodeString(KEY_SUB_IDS)
        return if (json.isNullOrBlank()) {
            mutableListOf()
        } else {
            // Keep the first occurrence so a damaged index cannot produce duplicate Compose keys.
            JsonUtil.fromJsonSafe(json, Array<String>::class.java)?.distinct()?.toMutableList() ?: mutableListOf()
        }
    }

    //endregion

    //region Asset

    /**
     * Decodes the asset URLs.
     *
     * @return The list of asset URLs.
     */
    fun decodeAssetUrls(): List<AssetUrlCache> {
        val assetUrlItems = mutableListOf<AssetUrlCache>()
        assetStorage.allKeys()?.forEach { key ->
            val json = assetStorage.decodeString(key)
            if (!json.isNullOrBlank()) {
                val item = JsonUtil.fromJsonSafe(json, AssetUrlItem::class.java) ?: AssetUrlItem()
                assetUrlItems.add(AssetUrlCache(key, item))
            }
        }
        return assetUrlItems.sortedBy { it.assetUrl.addedTime }
    }

    /**
     * Removes the asset URL.
     *
     * @param assetid The asset ID.
     */
    fun removeAssetUrl(assetid: String) {
        assetStorage.remove(assetid)
    }

    /**
     * Encodes the asset.
     *
     * @param assetid The asset ID.
     * @param assetItem The asset item.
     */
    fun encodeAsset(assetid: String, assetItem: AssetUrlItem) {
        val key = assetid.ifBlank { Utils.getUuid() }
        assetStorage.encode(key, JsonUtil.toJson(assetItem))
    }

    /**
     * Decodes the asset.
     *
     * @param assetid The asset ID.
     * @return The asset item.
     */
    fun decodeAsset(assetid: String): AssetUrlItem? {
        val json = assetStorage.decodeString(assetid) ?: return null
        return JsonUtil.fromJsonSafe(json, AssetUrlItem::class.java)
    }

    //endregion

    //region Routing

    /**
     * Decodes the routing rulesets.
     *
     * @return The list of routing rulesets.
     */
    fun decodeRoutingRulesets(): MutableList<RulesetItem>? {
        val ruleset = settingsStorage.decodeString(PREF_ROUTING_RULESET)
        if (ruleset.isNullOrEmpty()) return null
        return JsonUtil.fromJsonSafe(ruleset, Array<RulesetItem>::class.java)?.toMutableList() ?: mutableListOf()
    }

    /**
     * Encodes the routing rulesets.
     *
     * @param rulesetList The list of routing rulesets.
     */
    fun encodeRoutingRulesets(rulesetList: MutableList<RulesetItem>?) {
        if (rulesetList.isNullOrEmpty())
            encodeSettings(PREF_ROUTING_RULESET, "")
        else
            encodeSettings(PREF_ROUTING_RULESET, JsonUtil.toJson(rulesetList))
    }

    //endregion

    //region settings
    /**
     * Encodes the settings.
     *
     * @param key The settings key.
     * @param value The settings value.
     * @return Whether the encoding was successful.
     */
    fun encodeSettings(key: String, value: String?): Boolean {
        return settingsStorage.encode(key, value)
    }

    /**
     * Encodes the settings.
     *
     * @param key The settings key.
     * @param value The settings value.
     * @return Whether the encoding was successful.
     */
    fun encodeSettings(key: String, value: Int): Boolean {
        return settingsStorage.encode(key, value)
    }

    /**
     * Encodes the settings.
     *
     * @param key The settings key.
     * @param value The settings value.
     * @return Whether the encoding was successful.
     */
    fun encodeSettings(key: String, value: Long): Boolean {
        return settingsStorage.encode(key, value)
    }

    /**
     * Encodes the settings.
     *
     * @param key The settings key.
     * @param value The settings value.
     * @return Whether the encoding was successful.
     */
    fun encodeSettings(key: String, value: Float): Boolean {
        return settingsStorage.encode(key, value)
    }

    /**
     * Encodes the settings.
     *
     * @param key The settings key.
     * @param value The settings value.
     * @return Whether the encoding was successful.
     */
    fun encodeSettings(key: String, value: Boolean): Boolean {
        return settingsStorage.encode(key, value)
    }

    /**
     * Encodes the settings.
     *
     * @param key The settings key.
     * @param value The settings value.
     * @return Whether the encoding was successful.
     */
    fun encodeSettings(key: String, value: MutableSet<String>): Boolean {
        return settingsStorage.encode(key, value)
    }

    /**
     * Decodes the settings string.
     *
     * @param key The settings key.
     * @return The settings value.
     */
    fun decodeSettingsString(key: String): String? {
        return settingsStorage.decodeString(key)
    }

    /**
     * Decodes the settings string.
     *
     * @param key The settings key.
     * @param defaultValue The default value.
     * @return The settings value.
     */
    fun decodeSettingsString(key: String, defaultValue: String?): String? {
        return settingsStorage.decodeString(key, defaultValue)
    }

    /**
     * Decodes the settings integer.
     *
     * @param key The settings key.
     * @param defaultValue The default value.
     * @return The settings value.
     */
    fun decodeSettingsInt(key: String, defaultValue: Int): Int {
        return settingsStorage.decodeInt(key, defaultValue)
    }

    /**
     * Decodes the settings long.
     *
     * @param key The settings key.
     * @param defaultValue The default value.
     * @return The settings value.
     */
    fun decodeSettingsLong(key: String, defaultValue: Long): Long {
        return settingsStorage.decodeLong(key, defaultValue)
    }

    /**
     * Decodes the settings float.
     *
     * @param key The settings key.
     * @param defaultValue The default value.
     * @return The settings value.
     */
    fun decodeSettingsFloat(key: String, defaultValue: Float): Float {
        return settingsStorage.decodeFloat(key, defaultValue)
    }

    /**
     * Decodes the settings boolean.
     *
     * @param key The settings key.
     * @return The settings value.
     */
    fun decodeSettingsBool(key: String): Boolean {
        return settingsStorage.decodeBool(key, false)
    }

    /**
     * Decodes the settings boolean.
     *
     * @param key The settings key.
     * @param defaultValue The default value.
     * @return The settings value.
     */
    fun decodeSettingsBool(key: String, defaultValue: Boolean): Boolean {
        return settingsStorage.decodeBool(key, defaultValue)
    }

    fun decodeOptionalSettingsBool(key: String): Boolean? =
        if (settingsStorage.containsKey(key)) settingsStorage.decodeBool(key, false) else null


    /**
     * Decodes the settings string set.
     *
     * @param key The settings key.
     * @return The settings value.
     */
    fun decodeSettingsStringSet(key: String): MutableSet<String>? {
        return settingsStorage.decodeStringSet(key)
    }


    /**
     * Encodes the start on boot setting.
     *
     * @param startOnBoot Whether to start on boot.
     */
    fun encodeStartOnBoot(startOnBoot: Boolean) {
        encodeSettings(PREF_IS_BOOTED, startOnBoot)
    }

    /**
     * Decodes the start on boot setting.
     *
     * @return Whether to start on boot.
     */
    fun decodeStartOnBoot(): Boolean {
        return decodeSettingsBool(PREF_IS_BOOTED, false)
    }

    //endregion

    //region WebDAV

    /**
     * Encodes the WebDAV config as JSON into storage.
     */
    fun encodeWebDavConfig(config: WebDavConfig): Boolean {
        return mainStorage.encode(KEY_WEBDAV_CONFIG, JsonUtil.toJson(config))
    }

    /**
     * Decodes the WebDAV config from storage.
     */
    fun decodeWebDavConfig(): WebDavConfig? {
        val json = mainStorage.decodeString(KEY_WEBDAV_CONFIG) ?: return null
        return JsonUtil.fromJsonSafe(json, WebDavConfig::class.java)
    }

    //endregion

    //region Compose helpers for Settings

    /**
     * MMKV-backed String state, auto-persists and notifies on change.
     */
    @Composable
    fun rememberMmkvString(
        key: String,
        default: String = ""
    ): MutableState<String> {
        val state = remember(key) {
            mutableStateOf(decodeSettingsString(key, default) ?: default)
        }

        LaunchedEffect(key) {
            snapshotFlow { state.value }
                .drop(1)
                .distinctUntilChanged()
                .collectLatest { value ->
                    encodeSettings(key, value)
                    SettingsChangeManager.notifySettingChanged(key)
                }
        }
        return state
    }

    /**
     * MMKV-backed Boolean state, auto-persists and notifies on change.
     */
    @Composable
    fun rememberMmkvBool(
        key: String,
        default: Boolean = false
    ): MutableState<Boolean> {
        val state = remember(key) {
            mutableStateOf(decodeSettingsBool(key, default))
        }

        LaunchedEffect(key) {
            snapshotFlow { state.value }
                .drop(1)
                .distinctUntilChanged()
                .collectLatest { value ->
                    encodeSettings(key, value)
                    SettingsChangeManager.notifySettingChanged(key)
                }
        }
        return state
    }

    //endregion
}

internal fun recentServerOrder(guids: List<String>): List<String> =
    guids.filter(String::isNotBlank).distinct().take(10)
