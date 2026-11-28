package com.v2ray.ang.dto

import java.io.Serializable

/** Traffic sampled from proxy outbounds in the daemon process. */
data class ProxyTrafficSample(
    val sessionId: Long,
    val downloadedBytes: Long,
    val uploadedBytes: Long,
    val downloadBytesPerSecond: Long,
    val uploadBytesPerSecond: Long,
) : Serializable

internal class ProxyTrafficMeter(private val sessionId: Long) {
    private var downloadedBytes = 0L
    private var uploadedBytes = 0L

    @Synchronized
    fun record(downlink: Long, uplink: Long, intervalMillis: Long): ProxyTrafficSample {
        downloadedBytes += downlink
        uploadedBytes += uplink
        return ProxyTrafficSample(
            sessionId = sessionId,
            downloadedBytes = downloadedBytes,
            uploadedBytes = uploadedBytes,
            downloadBytesPerSecond = (downlink * 1000.0 / intervalMillis).toLong(),
            uploadBytesPerSecond = (uplink * 1000.0 / intervalMillis).toLong(),
        )
    }
}
