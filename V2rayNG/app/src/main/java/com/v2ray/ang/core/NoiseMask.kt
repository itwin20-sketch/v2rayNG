package com.v2ray.ang.core

import com.google.gson.JsonArray
import com.google.gson.JsonPrimitive
import com.v2ray.ang.dto.V2rayConfig.OutboundBean.StreamSettingsBean.FinalMaskBean.MaskBean.MaskSettingsBean.NoiseMaskBean

internal fun noiseRange(value: String?, bounds: IntRange): String? {
    val parts = value.orEmpty().trim().split('-', limit = 3)
    val from = parts.first().toIntOrNull()?.takeIf { it in bounds } ?: return null
    if (parts.size == 1) return from.toString()
    if (parts.size != 2) return null
    val to = parts[1].toIntOrNull()?.takeIf { it in from..bounds.last } ?: return null
    return "$from-$to"
}

internal fun buildNoiseMaskItem(
    type: String?, packet: String?, delay: String?, rand: String?, randRange: String?,
): NoiseMaskBean {
    val safeDelay = noiseRange(delay, 0..Int.MAX_VALUE) ?: "10-16"
    val bytes = packet.orEmpty().trim()
    if (type == "hex" && bytes.isNotEmpty() && bytes.length % 2 == 0 &&
        bytes.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    ) {
        return NoiseMaskBean(type = "hex", packet = JsonPrimitive(bytes), delay = safeDelay)
    }
    if (type == "array" && bytes.isNotEmpty()) {
        val values = bytes.split(',').map { it.trim().toIntOrNull()?.takeIf { byte -> byte in 0..255 } }
        if (values.all { it != null }) {
            val array = JsonArray()
            values.filterNotNull().forEach { array.add(it) }
            return NoiseMaskBean(type = "array", packet = array, delay = safeDelay)
        }
    }
    return NoiseMaskBean(
        rand = noiseRange(rand, 1..8192) ?: "10-20",
        randRange = noiseRange(randRange, 0..255),
        delay = safeDelay,
    )
}
