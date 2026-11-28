package com.v2ray.ang.dto

import com.v2ray.ang.handler.ServiceCheckResult
import java.io.Serializable

internal enum class DoctorRequest { Quick, Deep, Monitor, Latency }
internal enum class ProbeFailure { Dns, Tls, Timeout, Other }

internal data class DoctorSample(val at: Long, val latency: Long? = null, val failure: ProbeFailure? = null) : Serializable

internal data class DoctorEgress(
    val ipv4: String? = null,
    val ipv6: String? = null,
    val country: String? = null,
    val dns: Boolean? = null,
) : Serializable

internal data class DoctorProbe(
    val at: Long,
    val core: Boolean,
    val tunnel: Boolean,
    val lockdown: Boolean?,
    val nativeRoute: Boolean,
    val samples: List<DoctorSample> = emptyList(),
    val egress: DoctorEgress? = null,
    val services: Map<String, ServiceCheckResult> = emptyMap(),
) : Serializable
