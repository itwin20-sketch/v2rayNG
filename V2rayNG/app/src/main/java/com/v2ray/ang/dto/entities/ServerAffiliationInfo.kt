package com.v2ray.ang.dto.entities

import com.v2ray.ang.dto.PingMeasurement

data class ServerAffiliationInfo(
    var testDelayMillis: Long = 0L,
    var pingMeasurements: Map<String, PingMeasurement>? = null,
)
