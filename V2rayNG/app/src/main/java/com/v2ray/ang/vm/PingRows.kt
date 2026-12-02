package com.v2ray.ang.vm

import com.v2ray.ang.dto.RealPingResult

internal data class PingRows(
    val waiting: Set<String> = emptySet(),
    val active: Set<String> = emptySet(),
    val results: Map<String, RealPingResult> = emptyMap(),
) {
    fun move(guid: String, running: Boolean): PingRows = copy(
        waiting = waiting - guid,
        active = if (running) active + guid else active - guid,
    )
}
