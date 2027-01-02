package com.v2ray.ang.handler

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.v2ray.ang.AppConfig
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy

internal object RelayBackupInspection {
    private const val MAX_RECORDS = 20_000
    private val idPattern = Regex("[A-Za-z0-9._-]{1,128}")
    private val packagePattern = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
    private val assetPattern = Regex("ext:([A-Za-z0-9_][A-Za-z0-9_.-]{0,127}):", RegexOption.IGNORE_CASE)

    fun inspect(
        payload: JsonObject,
        installed: Set<String>?,
        resourceAvailable: (String) -> Boolean,
        legacy: Boolean,
    ): RelayBackupPreview {
        val settings = payload.getAsJsonObject("settings")
        require(settings.size() <= 128 && settings.entrySet().all { MmkvManager.isPortableSetting(it.key, it.value) })
        settings["relay_domain_selectors_v1"]?.asString?.let { json ->
            val groups = requireNotNull(com.v2ray.ang.util.JsonUtil.fromJson(json,
                Array<com.v2ray.ang.dto.entities.RulesetItem>::class.java))
            require(groups.size <= 1024 && groups.map { it.id }.distinct().size == groups.size)
            groups.forEach { group ->
                require(group.id.isNotBlank() && group.outboundTag.length <= 128)
                val names = requireNotNull(group.domain)
                require(com.v2ray.ang.core.Selectors.domains(names.joinToString(" ")) == names)
            }
        }
        settings["relay_glass_wallpaper"]?.asString?.let { require(it.length <= 1_500_000) }
        settings["relay_glass_brightness"]?.asString?.let { require(it.toInt() in 70..120) }
        settings["relay_glass_blur"]?.asString?.let { require(it.toInt() in 0..100) }
        val subscriptions = payload.getAsJsonArray("subscriptions")
        val servers = payload.getAsJsonObject("servers")
        val ordering = payload.getAsJsonObject("serverOrder")
        require(subscriptions.size() <= MAX_RECORDS && servers.size() <= MAX_RECORDS && ordering.size() <= MAX_RECORDS + 1)
        val subscriptionIds = subscriptions.map { item ->
            val subscription = item.asJsonObject
            require(subscription.getAsJsonObject("subscription") != null)
            subscription["guid"].asString.also { require(idPattern.matches(it)) }
        }
        require(subscriptionIds.distinct().size == subscriptionIds.size)
        val groupIds = subscriptionIds.toSet() + AppConfig.DEFAULT_SUBSCRIPTION_ID
        require(ordering.keySet() == groupIds)
        val indexed = mutableSetOf<String>()
        val rawSources = mutableListOf<String>()
        ordering.entrySet().forEach { (group, ids) ->
            val ordered = ids.asJsonArray
            require(ordered.size() <= MAX_RECORDS)
            ordered.forEach { id ->
                val guid = id.asString
                require(idPattern.matches(guid) && indexed.add(guid))
                val entry = servers.getAsJsonObject(guid)
                val profile = entry.getAsJsonObject("profile")
                val subscription = profile["subscriptionId"]?.asString.orEmpty()
                    .ifEmpty { AppConfig.DEFAULT_SUBSCRIPTION_ID }
                require(group == subscription)
                val type = EConfigType.valueOf(profile["configType"].asString)
                val raw = entry["raw"]?.takeUnless { it.isJsonNull }?.asString
                if (type == EConfigType.CUSTOM || type == EConfigType.CUSTOM_OUTBOUND) {
                    require(raw != null && JsonParser.parseString(raw).isJsonObject)
                }
                raw?.let(rawSources::add)
                profile["proxyChainProfileList"]?.takeUnless { it.isJsonNull }?.asJsonArray?.forEach {
                    require(servers.has(it.asString))
                }
            }
        }
        require(indexed == servers.keySet())
        payload["selectedServer"]?.takeUnless { it.isJsonNull }?.let { require(it.asString in indexed) }
        val favorites = settings[AppConfig.PREF_FAVORITE_SERVERS]?.asJsonArray?.map { it.asString }.orEmpty()
        val policy = ServerBrowserPolicy.decode(settings[AppConfig.PREF_SERVER_BROWSER]?.asString, favorites.toSet())
        val countFavorites = policy.favorites.count(indexed::contains)
        val danglingFavorites = policy.favorites.size - countFavorites
        val profiles = settings[AppConfig.PREF_CONNECTION_PROFILES]?.asString?.let { json ->
            require(json.length <= 32768 && JsonParser.parseString(json).asJsonObject["version"].asInt == 1)
            ConnectionProfilesStorage.decode(json)
        }
        val assignments = listOfNotNull(profiles?.wifi, profiles?.mobile).flatMap {
            listOfNotNull(it.primary) + it.reserves
        }.toSet()
        val missingProfiles = assignments.count { it !in indexed }
        val packageNames = settings[AppConfig.PREF_PER_APP_PROXY_SET]?.asJsonArray?.map { it.asString }.orEmpty().toMutableSet()
        settings["relay_smart_app_presets_v1"]?.asString?.let { json ->
            val presets = JsonParser.parseString(json).asJsonObject.getAsJsonArray("presets")
            require(presets.size() <= MAX_RECORDS)
            presets.forEach { preset ->
                preset.asJsonObject.getAsJsonArray("packages")?.forEach { packageNames.add(it.asString) }
            }
        }
        require(packageNames.size <= MAX_RECORDS && packageNames.all { it == "android" || packagePattern.matches(it) })
        settings[AppConfig.PREF_ROUTING_RULESET]?.asString?.let(rawSources::add)
        payload["customRouting"]?.takeUnless { it.isJsonNull }?.let { rawSources.add(it.toString()) }
        val assets = payload.getAsJsonArray("assetSources")
        require(assets.size() <= MAX_RECORDS)
        val assetIds = assets.map { entry ->
            val asset = entry.asJsonObject
            require(asset.getAsJsonObject("assetUrl") != null)
            asset["guid"].asString.also { require(idPattern.matches(it)) }
        }
        require(assetIds.distinct().size == assetIds.size)
        val files = mutableSetOf<String>()
        rawSources.forEach { raw ->
            assetPattern.findAll(raw).forEach { files.add(it.groupValues[1]) }
            if (raw.contains("geoip:", ignoreCase = true)) files.add("geoip.dat")
            if (raw.contains("geosite:", ignoreCase = true)) files.add("geosite.dat")
        }
        val date = payload["createdAt"]?.asLong?.takeIf { it > 0 }
        val version = payload["appVersion"]?.asString
        require(legacy || (date != null && version?.matches(Regex("[0-9][0-9A-Za-z._+-]{0,39}")) == true))
        return RelayBackupPreview(
            date, version, subscriptions.size(), servers.size(), countFavorites, profiles != null,
            payload["resourceWarning"]?.asBoolean == true || files.isNotEmpty(), files.count { !resourceAvailable(it) },
            missingApps = installed?.let { known -> packageNames.count { it !in known } },
            missingProfiles = missingProfiles,
            danglingFavorites = danglingFavorites,
            legacy = legacy,
        )
    }
}
