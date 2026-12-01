package com.v2ray.ang.handler

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType

internal object ServerDuplicateFinder {
    data class Match(val guid: String, val name: String, val subscription: String?)

    private data class Identity(
        val profile: ProfileItem,
        val config: JsonElement?,
        val before: String?,
        val after: String?,
    )

    fun find(): List<List<Match>> {
        val subscriptions = MmkvManager.decodeSubscriptions().associate { it.guid to it.subscription }
        return group(
            MmkvManager.decodeAllServerList().distinct(),
            MmkvManager::decodeServerConfig,
            MmkvManager::decodeServerRaw,
        ) { id -> subscriptions[id]?.let { it.prevProfile to it.nextProfile } }
            .map { matches ->
                matches.map { (id, profile) ->
                    Match(id, MmkvManager.serverAlias(id) ?: profile.remarks, subscriptions[profile.subscriptionId]?.let(::subscriptionDisplayName))
                }
            }
    }

    internal fun group(
        ids: List<String>,
        getProfile: (String) -> ProfileItem?,
        getRaw: (String) -> String?,
        getChain: (String) -> Pair<String?, String?>? = { null },
    ): List<List<Pair<String, ProfileItem>>> {
        val groups = linkedMapOf<Identity, MutableList<Pair<String, ProfileItem>>>()
        for (id in ids) {
            val profile = getProfile(id) ?: continue
            val config = when (profile.configType) {
                EConfigType.CUSTOM, EConfigType.CUSTOM_OUTBOUND -> {
                    val raw = getRaw(id) ?: continue
                    runCatching { JsonParser.parseString(raw) }.getOrNull()?.takeIf { it.isJsonObject } ?: continue
                }
                else -> null
            }
            val chain = getChain(profile.subscriptionId)
            val identity = Identity(profile.duplicateIdentity(), config,
                chain?.first?.takeIf(String::isNotBlank), chain?.second?.takeIf(String::isNotBlank))
            groups.getOrPut(identity, ::mutableListOf).add(id to profile)
        }
        return groups.values.filter { it.size > 1 }
    }
}
