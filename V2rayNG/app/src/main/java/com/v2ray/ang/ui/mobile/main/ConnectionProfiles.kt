package com.v2ray.ang.ui.mobile.main

import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.PingMethod
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

internal enum class ProfileMode { Auto, Wifi, Mobile }
internal enum class ProfileNetwork { Offline, Wifi, Mobile, Other }
internal fun profileMeasurementNetwork(profile: ProfileMode): ProfileNetwork? = when (profile) {
    ProfileMode.Wifi -> ProfileNetwork.Wifi
    ProfileMode.Mobile -> ProfileNetwork.Mobile
    ProfileMode.Auto -> null
}

internal enum class TrustedWifiAction { Keep, WifiProfile, NoAutoConnect }
internal enum class ProfileNetworkAction { Hold, Connect, ProtectedSwitch, RequireProtection }

internal fun profileNetworkAction(
    running: Boolean,
    lockdown: Boolean?,
    foreground: Boolean,
    wantsConnection: Boolean,
    trusted: Boolean,
): ProfileNetworkAction = when {
    running && lockdown == true -> ProfileNetworkAction.ProtectedSwitch
    running -> ProfileNetworkAction.RequireProtection
    foreground && wantsConnection && !trusted -> ProfileNetworkAction.Connect
    else -> ProfileNetworkAction.Hold
}

internal data class ProfileRules(
    val primary: String? = null,
    val reserves: List<String> = emptyList(),
    val excludedRegions: Set<ServerRegion> = emptySet(),
    val excludedCountries: Set<String> = emptySet(),
    val keepCountry: Boolean = false,
    val lastCountry: String? = null,
    val autoConnect: Boolean = false,
    val smart: SmartOptions = SmartOptions(),
    val autoSelect: Boolean = false,
) {
    val hasAssignedServers: Boolean get() = primary != null || reserves.isNotEmpty()
    val configured: Boolean get() = hasAssignedServers || autoSelect

    val filtersCatalog: Boolean
        get() = configured || excludedCountries.isNotEmpty() || excludedRegions.isNotEmpty() ||
            (keepCountry && lastCountry != null)

    fun allowsCountry(country: String?): Boolean {
        if (keepCountry && lastCountry != null && country != lastCountry) return false
        if (country == null) return excludedCountries.isEmpty() && excludedRegions.isEmpty()
        return country !in excludedCountries &&
            (ServerRegion.forCountry(country)?.let { it !in excludedRegions } ?: excludedRegions.isEmpty())
    }

    fun candidates(servers: Map<String, ProfileServer>): List<ProfileServer> =
        (listOfNotNull(primary) + reserves).distinct().mapNotNull(servers::get).filter { allowsCountry(it.country) }

    fun ranked(servers: Map<String, ProfileServer>, network: ProfileNetwork, now: Long): List<ProfileServer> {
        val assigned = candidates(servers)
        if (hasAssignedServers || !autoSelect) {
            if (!autoSelect) return assigned
            val primaryServer = assigned.firstOrNull { it.guid == primary }
            val reserves = assigned.filter { it.guid != primary }.sortedBy {
                when (val delay = it.freshDelay(network, now)) {
                    -1L -> Long.MAX_VALUE
                    null, 0L -> Long.MAX_VALUE - 1
                    else -> delay
                }
            }
            return listOfNotNull(primaryServer) + reserves
        }
        return servers.values.filter {
            allowsCountry(it.country) && (it.freshDelay(network, now) ?: 0) > 0 &&
                when (network) {
                    ProfileNetwork.Wifi -> it.category == CatalogNetwork.Wifi || it.category == CatalogNetwork.Both
                    ProfileNetwork.Mobile -> it.category == CatalogNetwork.Mobile || it.category == CatalogNetwork.Both
                    else -> false
                }
        }.sortedWith(compareBy({ it.freshDelay(network, now) }, { it.guid })).take(ConnectionProfilesStorage.MAX_RESERVES + 1)
    }
}

internal data class ProfileServer(
    val guid: String, val title: String, val country: String?,
    val subscriptionId: String = "",
    val category: CatalogNetwork = CatalogNetwork.Wifi,
    val favorite: Boolean = false,
    val measurements: Map<String, PingMeasurement> = emptyMap(),
    val subscriptionName: String? = null,
) {
    fun measurement(network: ProfileNetwork): PingMeasurement? =
        measurements[PingMeasurement.key(network.name, PingMethod.Real)]
            ?: measurements[PingMeasurement.key(network.name, PingMethod.Tcp)]

    fun freshDelay(network: ProfileNetwork, now: Long): Long? =
        measurements[PingMeasurement.key(network.name, PingMethod.Real)]?.takeUnless { it.isStale(now) || it.failure == com.v2ray.ang.dto.PingFailure.Unverified }?.delayMillis
}

internal data class ConnectionProfiles(
    val mode: ProfileMode = ProfileMode.Auto,
    val wifi: ProfileRules = ProfileRules(),
    val mobile: ProfileRules = ProfileRules(),
    val trustedWifi: Set<String> = emptySet(),
    val trustedEnabled: Boolean = trustedWifi.isNotEmpty(),
    val trustedActions: Map<String, TrustedWifiAction> = emptyMap(),
    val requireLockdown: Boolean = false,
) {
    fun applyEditor(
        initial: ConnectionProfiles, current: ConnectionProfiles, protectionChoice: Boolean?, modeChoice: ProfileMode? = null,
    ): ConnectionProfiles =
        copy(
            mode = modeChoice ?: current.mode,
            requireLockdown = protectionChoice ?: current.requireLockdown,
            wifi = wifi.copy(lastCountry = if (wifi.lastCountry == initial.wifi.lastCountry) current.wifi.lastCountry else wifi.lastCountry),
            mobile = mobile.copy(lastCountry = if (mobile.lastCountry == initial.mobile.lastCountry) current.mobile.lastCountry else mobile.lastCountry),
        )

    fun profile(network: ProfileNetwork): ProfileMode? {
        if (network == ProfileNetwork.Offline) return null
        return if (mode != ProfileMode.Auto) mode else when (network) {
            ProfileNetwork.Wifi -> ProfileMode.Wifi
            ProfileNetwork.Mobile -> ProfileMode.Mobile
            else -> null
        }
    }

    fun rules(profile: ProfileMode) = if (profile == ProfileMode.Wifi) wifi else mobile

    fun edit(profile: ProfileMode, rules: ProfileRules): ConnectionProfiles =
        if (profile == ProfileMode.Wifi) copy(wifi = rules) else copy(mobile = rules)

    fun trustedAction(network: ProfileNetwork, ssid: String?): TrustedWifiAction? =
        if (trustedEnabled && network == ProfileNetwork.Wifi && ssid != null && ssid in trustedWifi)
            trustedActions[ssid] ?: TrustedWifiAction.NoAutoConnect else null

    fun renameTrustedWifi(previous: String, replacement: String): ConnectionProfiles {
        val name = ConnectionProfilesStorage.normalizedSsid(replacement) ?: return this
        if (previous !in trustedWifi || name in trustedWifi) return this
        val action = trustedActions[previous]
        return copy(trustedWifi = trustedWifi - previous + name,
            trustedActions = (trustedActions - previous) + if (action == null) emptyMap() else mapOf(name to action))
    }

    fun effectiveProfile(network: ProfileNetwork, ssid: String?): ProfileMode? =
        if (trustedAction(network, ssid) == TrustedWifiAction.WifiProfile) ProfileMode.Wifi else profile(network)

    fun isTrusted(network: ProfileNetwork, ssid: String?): Boolean =
        trustedAction(network, ssid)?.let { it != TrustedWifiAction.WifiProfile } == true

    fun canAutoConnect(profile: ProfileMode, network: ProfileNetwork, ssid: String?): Boolean =
        rules(profile).autoConnect && !isTrusted(network, ssid)
}

/** List browsing uses the physical network for Auto without changing the saved VPN mode. */
internal fun catalogProfileRules(settings: ConnectionProfiles?, network: ProfileNetwork, filter: ProfileMode): ProfileRules? =
    when (filter) {
        ProfileMode.Auto -> settings?.copy(mode = ProfileMode.Auto)?.let { profiles ->
            profiles.profile(network)?.let(profiles::rules)?.takeIf(ProfileRules::filtersCatalog)
        }
        ProfileMode.Wifi, ProfileMode.Mobile -> settings?.rules(filter)?.takeIf(ProfileRules::filtersCatalog)
    }

internal object ConnectionProfilesStorage {
    const val MAX_RESERVES = 8
    const val MAX_TRUSTED = 24

    fun encode(profiles: ConnectionProfiles): String = JsonObject().apply {
        addProperty("version", 1)
        addProperty("mode", profiles.mode.name)
        addProperty("requireLockdown", profiles.requireLockdown)
        add("wifi", encodeRules(profiles.wifi))
        add("mobile", encodeRules(profiles.mobile))
        add("trusted", array(profiles.trustedWifi))
        addProperty("trustedEnabled", profiles.trustedEnabled)
        add("trustedActions", JsonObject().apply {
            profiles.trustedActions.filterKeys { it in profiles.trustedWifi }.forEach { (name, action) ->
                addProperty(name, action.name)
            }
        })
    }.toString()

    fun decode(value: String?): ConnectionProfiles {
        if (value.isNullOrBlank() || value.length > 32768) return ConnectionProfiles()
        val root = runCatching { JsonParser.parseString(value).asJsonObject }.getOrNull() ?: return ConnectionProfiles()
        if (runCatching { root.get("version").asInt }.getOrNull() != 1) return ConnectionProfiles()
        val mode = ProfileMode.entries.find { it.name == root.text("mode") } ?: ProfileMode.Auto
        val names = root.strings("trusted").mapNotNull(::normalizedSsid).take(MAX_TRUSTED).toSet()
        val actions = root.objectAt("trustedActions")
        return ConnectionProfiles(
            mode,
            decodeRules(root.objectAt("wifi")),
            decodeRules(root.objectAt("mobile")),
            names,
            root.text("trustedEnabled")?.toBooleanStrictOrNull() ?: names.isNotEmpty(),
            names.mapNotNull { name -> TrustedWifiAction.entries.find { it.name == actions.text(name) }?.let { name to it } }.toMap(),
            requireLockdown = root.flag("requireLockdown"),
        )
    }

    private fun encodeRules(rules: ProfileRules): JsonObject = JsonObject().apply {
        addProperty("primary", rules.primary)
        add("reserves", array(rules.reserves))
        add("regions", array(rules.excludedRegions.map { it.id }))
        add("countries", array(rules.excludedCountries))
        addProperty("remember", rules.keepCountry)
        addProperty("last", rules.lastCountry)
        addProperty("connect", rules.autoConnect)
        addProperty("autoSelect", rules.autoSelect)
        add("smart", JsonObject().apply {
            addProperty("enabled", rules.smart.enabled)
            addProperty("interval", rules.smart.intervalSeconds)
            addProperty("attempts", rules.smart.maxAttempts)
            addProperty("battery", rules.smart.saveBattery)
        })
    }

    private fun decodeRules(data: JsonObject): ProfileRules {
        val primary = data.text("primary")?.takeIf { it.length in 1..128 }
        val smart = data.objectAt("smart")
        return ProfileRules(
            primary = primary,
            reserves = data.strings("reserves").filter { it != primary && it.length in 1..128 }.distinct().take(MAX_RESERVES),
            excludedRegions = data.strings("regions").mapNotNull { id -> ServerRegion.entries.find { it.id == id } }.toSet(),
            excludedCountries = data.strings("countries").filterTo(mutableSetOf()) { it in serverCountryCodes },
            keepCountry = data.flag("remember"),
            lastCountry = data.text("last")?.takeIf { it in serverCountryCodes },
            autoConnect = data.flag("connect"),
            autoSelect = data.flag("autoSelect"),
            smart = SmartOptions(
                enabled = smart.flag("enabled"),
                intervalSeconds = smart.text("interval")?.toIntOrNull() ?: 45,
                maxAttempts = smart.text("attempts")?.toIntOrNull() ?: 3,
                saveBattery = smart.text("battery")?.toBooleanStrictOrNull() ?: true,
            ).normalized(),
        )
    }

    fun normalizedSsid(value: String): String? = value.trim().removeSurrounding("\"").takeIf {
        it.isNotBlank() && !it.equals("<unknown ssid>", ignoreCase = true) && it.toByteArray(Charsets.UTF_8).size <= 32 && it.none(Char::isISOControl)
    }

    private fun array(values: Iterable<String>) = JsonArray().apply { values.forEach { add(it) } }
    private fun JsonObject.objectAt(key: String) = runCatching { getAsJsonObject(key) }.getOrNull() ?: JsonObject()
    private fun JsonObject.text(key: String) = runCatching { get(key)?.asString }.getOrNull()
    private fun JsonObject.flag(key: String) = runCatching { get(key)?.asBoolean }.getOrNull() == true
    private fun JsonObject.strings(key: String) = runCatching { getAsJsonArray(key)?.toList().orEmpty() }
        .getOrDefault(emptyList()).mapNotNull { runCatching { it.asString }.getOrNull() }
}
