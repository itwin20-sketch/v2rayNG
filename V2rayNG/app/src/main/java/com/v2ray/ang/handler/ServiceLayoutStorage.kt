package com.v2ray.ang.handler

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

internal object ServiceLayoutStorage {
    const val MAX_CUSTOM = 32
    const val MAX_NAME_LENGTH = 36

    fun encode(layout: ServiceLayout): String = JsonObject().apply {
        addProperty("version", 1)
        addProperty("rows", layout.rows)
        add("order", strings(layout.order))
        add("hidden", strings(layout.hidden))
        add("custom", JsonArray().apply {
            layout.custom.forEach { item ->
                add(JsonObject().apply {
                    addProperty("id", item.id)
                    addProperty("name", item.name)
                    addProperty("url", item.url)
                })
            }
        })
    }.toString()

    fun decode(value: String?): ServiceLayout {
        if (value.isNullOrEmpty() || value.length > 65_536) return ServiceLayout()
        val root = runCatching { JsonParser.parseString(value).asJsonObject }.getOrNull() ?: return ServiceLayout()
        if (runCatching { root.get("version").asInt }.getOrNull() != 1) return ServiceLayout()

        val custom = runCatching { root.getAsJsonArray("custom")?.toList().orEmpty() }.getOrDefault(emptyList())
            .take(MAX_CUSTOM).mapNotNull { element ->
                runCatching {
                    val json = element.asJsonObject
                    val id = json.get("id").asString
                    val name = json.get("name").asString.trim()
                    val url = ServiceCatalog.normalizeUrl(json.get("url").asString)
                    if (!id.matches(customId) || url == null || name.length !in 1..MAX_NAME_LENGTH) null
                    else InternetService(id, name, url, ServiceCategory.Custom)
                }.getOrNull()
            }.distinctBy(InternetService::id)
        return ServiceLayout(
            order = readStrings(root, "order"),
            hidden = readStrings(root, "hidden").toSet(),
            rows = runCatching { root.get("rows").asInt }.getOrDefault(2),
            custom = custom,
        ).normalized()
    }

    private val customId = Regex("custom-[0-9a-f-]{36}")

    private fun strings(values: Iterable<String>) = JsonArray().apply { values.forEach { add(it) } }

    private fun readStrings(json: JsonObject, key: String): List<String> =
        runCatching { json.getAsJsonArray(key)?.toList().orEmpty().mapNotNull { it.takeIf { value -> value.isJsonPrimitive }?.asString } }
            .getOrDefault(emptyList())
}
