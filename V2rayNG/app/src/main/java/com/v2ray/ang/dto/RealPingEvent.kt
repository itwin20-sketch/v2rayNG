package com.v2ray.ang.dto

enum class PingVerificationIssue {
    ProfileMissing, NoPhysicalNetwork, ProxyRouteNotConfirmed, TcpUnsupported,
    TargetUnavailable, ProbeConfigUnavailable, NetworkChanged, NoUsableResult,
}

sealed class RealPingEvent : java.io.Serializable {
    data class Row(val guid: String, val active: Boolean) : RealPingEvent()

    /** Periodic progress update while the batch is still running. */
    data class Progress(val text: String) : RealPingEvent()

    /** A single server result is available. */
    data class Result(val guid: String, val delayMillis: Long, val network: String, val measuredAt: Long, val method: PingMethod,
        val failure: PingFailure?, val confirmed: Boolean, val verificationIssue: PingVerificationIssue? = null) : RealPingEvent()

    /** The entire batch has finished or been cancelled. */
    data class Finish(val status: String, val sortBatch: CatalogPingBatch? = null) : RealPingEvent()
}


data class CatalogPingBatch(
    val network: String,
    val method: PingMethod,
    val unverified: Map<String, PingMethod>,
) : java.io.Serializable
