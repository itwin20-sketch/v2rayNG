package com.v2ray.ang.handler

import com.google.gson.JsonObject
import com.v2ray.ang.AppConfig

internal data class RelayRestoreState(
    val main: Map<String, String>,
    val subscriptions: Map<String, String>,
    val profiles: Map<String, String>,
    val raw: Map<String, String>,
    val ping: Map<String, String>,
    val assets: Map<String, String>,
    val settings: JsonObject,
    val aliases: Map<String, String>,
    val customRouting: String?,
) {
    companion object {
        const val SELECTED = "SELECTED_SERVER"
        const val SUBSCRIPTIONS = "SUB_IDS"
        const val INDEX_PREFIX = "SUB_SERVERS_"
        const val ALIAS_PREFIX = "relay_server_alias_"

        fun from(payload: JsonObject): RelayRestoreState {
            val subscriptions = payload.getAsJsonArray("subscriptions").map { it.asJsonObject }
            val servers = payload.getAsJsonObject("servers").entrySet()
                .associate { it.key to it.value.asJsonObject }
            val main = buildMap {
                put(SUBSCRIPTIONS, payload.getAsJsonArray("subscriptions").let { rows ->
                    com.google.gson.JsonArray().apply { rows.forEach { add(it.asJsonObject["guid"]) } }.toString()
                })
                payload.getAsJsonObject("serverOrder").entrySet().forEach { (id, value) ->
                    put(INDEX_PREFIX + id, value.toString())
                }
                payload["selectedServer"]?.takeUnless { it.isJsonNull }?.let { put(SELECTED, it.asString) }
            }
            val settings = payload.getAsJsonObject("settings").deepCopy()
            for (key in listOf(AppConfig.PREF_FAVORITE_SERVERS, AppConfig.PREF_PER_APP_PROXY_SET)) {
                settings[key]?.asJsonArray?.let { set ->
                    settings.add(key, com.google.gson.JsonArray().apply {
                        set.map { it.asString }.distinct().sorted().forEach { add(it) }
                    })
                }
            }
            return RelayRestoreState(
                main,
                subscriptions.associate { it["guid"].asString to it["subscription"].toString() },
                servers.mapValues { it.value["profile"].toString() },
                servers.mapNotNull { (id, entry) -> entry["raw"]?.takeUnless { it.isJsonNull }?.asString?.let { id to it } }.toMap(),
                servers.mapNotNull { (id, entry) -> entry["ping"]?.takeUnless { it.isJsonNull }?.toString()?.let { id to it } }.toMap(),
                payload.getAsJsonArray("assetSources").associate {
                    val asset = it.asJsonObject
                    asset["guid"].asString to asset["assetUrl"].toString()
                },
                settings,
                servers.mapNotNull { (id, entry) ->
                    entry["alias"]?.takeUnless { it.isJsonNull }?.asString?.let { ALIAS_PREFIX + id to it }
                }.toMap(),
                payload["customRouting"]?.takeUnless { it.isJsonNull }?.toString(),
            )
        }
    }
}
