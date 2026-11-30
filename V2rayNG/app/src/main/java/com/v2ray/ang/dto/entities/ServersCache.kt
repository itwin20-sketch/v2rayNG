package com.v2ray.ang.dto.entities

import com.v2ray.ang.dto.PingMeasurement

data class ServersCache(
    val guid: String,
    val profile: ProfileItem,
    val testDelayMillis: Long = 0L,
    val pingMeasurements: Map<String, PingMeasurement> = emptyMap(),
)
