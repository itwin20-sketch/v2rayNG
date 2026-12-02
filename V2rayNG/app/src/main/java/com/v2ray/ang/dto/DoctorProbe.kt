package com.v2ray.ang.dto

import com.v2ray.ang.handler.ServiceCheckResult
import java.io.Serializable

internal enum class DoctorRequest { Quick, Deep, Monitor, Latency, Services }
internal enum class ProbeFailure { Dns, Tls, Timeout, Other, Unreachable }

internal enum class DoctorRoute { NativeOutbound, LoopbackProxy }
internal enum class DoctorStage { Dns, Tcp, Tls, Https, Timeout }

internal data class DoctorSample(val at: Long, val latency: Long? = null, val failure: ProbeFailure? = null,
    val stage: DoctorStage? = null) : Serializable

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
    val transportAvailable: Boolean = false,
    val customConfiguration: Boolean = false,
) : Serializable {
    val routes: Set<DoctorRoute> get() = buildSet {
        if (samples.isNotEmpty() && nativeRoute) add(DoctorRoute.NativeOutbound)
        if (transportAvailable && (egress != null || services.isNotEmpty())) add(DoctorRoute.LoopbackProxy)
    }
    val diagnosticRoute: Boolean get() = nativeRoute || transportAvailable
}

/** Only catalog identifiers cross IPC. The daemon resolves the URLs from its own catalog. */
internal data class DoctorServiceRequest(val guid: String, val ids: Set<String>) {
    fun encode(): String = listOf(DoctorRequest.Services.name, guid, ids.joinToString(",")).joinToString("|")

    companion object {
        private val identifier = Regex("[a-zA-Z0-9_-]{1,64}")

        fun decode(value: String?): DoctorServiceRequest? {
            val parts = value?.split('|', limit = 4) ?: return null
            if (parts.size != 3 || parts[0] != DoctorRequest.Services.name || !identifier.matches(parts[1])) return null
            val ids = if (parts[2].isEmpty()) emptyList() else parts[2].split(',')
            if (ids.size > 32 || ids.any { !identifier.matches(it) }) return null
            return DoctorServiceRequest(parts[1], ids.toSet())
        }
    }
}
