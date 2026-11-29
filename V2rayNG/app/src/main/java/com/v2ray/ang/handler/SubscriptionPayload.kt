package com.v2ray.ang.handler

import com.google.gson.JsonObject
import com.google.gson.JsonParser

internal fun normalizeSubscriptionText(text: String): String = text.trim().trimStart('\uFEFF').trim()

internal fun subscriptionPayloads(raw: String?, decode: (String) -> String): List<String> {
    val text = normalizeSubscriptionText(raw.orEmpty())
    if (text.isEmpty()) return emptyList()
    val compact = text.filterNot(Char::isWhitespace)
    val base64 = compact.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it in "+/=_-" }
    return if (base64) listOf(text, normalizeSubscriptionText(decode(compact))).filter(String::isNotEmpty).distinct()
    else listOf(text)
}

internal fun customSubscriptionObjects(payload: String): List<JsonObject> {
    val json = runCatching { JsonParser.parseString(payload) }.getOrNull() ?: return emptyList()
    val objects = when {
        json.isJsonObject -> listOf(json.asJsonObject)
        json.isJsonArray -> json.asJsonArray.map { if (it.isJsonObject) it.asJsonObject else return emptyList() }
        else -> return emptyList()
    }
    return objects.takeIf { it.all(JsonObject::isVpnConfiguration) }.orEmpty()
}

private fun JsonObject.hasProtocol(): Boolean =
    get("protocol")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.isNotBlank() == true

private fun JsonObject.isVpnConfiguration(): Boolean {
    val outbounds = get("outbounds") ?: return hasProtocol()
    if (!outbounds.isJsonArray || outbounds.asJsonArray.isEmpty) return false
    if (has("inbounds") && !get("inbounds").isJsonArray) return false
    if (has("routing") && !get("routing").isJsonObject) return false
    return outbounds.asJsonArray.all { it.isJsonObject && it.asJsonObject.hasProtocol() }
}

internal fun isUnsupportedSubscriptionClient(payload: String): Boolean {
    val text = normalizeSubscriptionText(payload)
    val json = if (text.startsWith('{')) runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() else null
    val messages = if (json == null) listOf(text) else listOf("message", "error", "detail").mapNotNull { key ->
        json.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
    }
    return messages.any {
        it.trim().trimEnd('.', '!').equals("application not supported", ignoreCase = true) ||
            it.trim().trimEnd('.', '!').equals("app not supported", ignoreCase = true) ||
            it.trim().trimEnd('.', '!').equals("приложение не поддерживается", ignoreCase = true)
    }
}
