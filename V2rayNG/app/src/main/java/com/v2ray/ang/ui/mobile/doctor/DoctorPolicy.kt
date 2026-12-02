package com.v2ray.ang.ui.mobile.doctor

import com.v2ray.ang.dto.DoctorProbe
import com.v2ray.ang.dto.DoctorSample
import com.v2ray.ang.dto.ProbeFailure
import com.v2ray.ang.handler.ServiceIssue

internal enum class DoctorCause { Physical, Server, Dns, Tls, Unstable, Region, Routing, Service, Tunnel, Tcp, Https, Timeout }
internal enum class DoctorFactor { Availability, Latency, Variability, Outages }

internal data class DoctorScore(val value: Int, val deductions: Map<DoctorFactor, Int>)

internal fun connectionScore(
    samples: List<DoctorSample>,
    now: Long = samples.maxOfOrNull(DoctorSample::at) ?: 0,
    observedOutages: Int = 0,
): DoctorScore? {
    val measured = samples.filter { it.at in (now - com.v2ray.ang.dto.PING_HISTORY_WINDOW)..now &&
        (it.latency != null || it.failure != null) }.distinctBy(DoctorSample::at)
    if (measured.size < 3) return null
    val sorted = measured.mapNotNull(DoctorSample::latency).sorted()
    val median = sorted.getOrNull(sorted.size / 2)
    val spread = if (sorted.size > 1) sorted.last() - sorted.first() else 0L
    val availability = 60 * (measured.size - sorted.size) / measured.size
    val latency = if (median == null) 25 else (((median - 100).coerceAtLeast(0) + 19) / 20).coerceAtMost(25).toInt()
    val variation = if (median == null) 15 else (((spread - 25).coerceAtLeast(0) + 14) / 15).coerceAtMost(15).toInt()
    val outages = minOf(observedOutages.coerceIn(0, 5) * 2, 100 - availability - latency - variation)
    val deductions = mapOf(DoctorFactor.Availability to availability, DoctorFactor.Latency to latency,
        DoctorFactor.Variability to variation, DoctorFactor.Outages to outages).filterValues { it > 0 }
    return DoctorScore(100 - deductions.values.sum(), deductions)
}

internal fun catalogConnectionScore(history: List<com.v2ray.ang.dto.PingHistorySample>?, now: Long): Int? =
    connectionScore(com.v2ray.ang.dto.retainPingHistory(history.orEmpty(), now).map {
        if (it.delayMillis > 0) DoctorSample(it.at, latency = it.delayMillis)
        else DoctorSample(it.at, failure = ProbeFailure.Other)
    }, now)?.value

internal fun likelyDoctorCauses(networkValidated: Boolean?, probe: DoctorProbe?): Set<DoctorCause> = buildSet {
    if (networkValidated == false) add(DoctorCause.Physical)
    if (probe == null) return@buildSet
    if (!probe.core || !probe.tunnel) add(DoctorCause.Tunnel)
    if (probe.core && probe.tunnel && !probe.diagnosticRoute) add(DoctorCause.Routing)
    val samples = probe.samples
    val issues = probe.services.values.mapNotNull { it.issue }
    if (samples.any { it.failure == ProbeFailure.Dns } || ServiceIssue.Dns in issues || ServiceIssue.DnsResolver in issues) {
        add(DoctorCause.Dns)
    }
    val stages = samples.mapNotNull { it.stage }
    if (com.v2ray.ang.dto.DoctorStage.Tcp in stages || ServiceIssue.Tcp in issues) add(DoctorCause.Tcp)
    if (com.v2ray.ang.dto.DoctorStage.Https in stages || ServiceIssue.Http in issues) add(DoctorCause.Https)
    if (samples.any { it.failure == ProbeFailure.Timeout } || ServiceIssue.Timeout in issues) add(DoctorCause.Timeout)
    if (samples.any { it.failure == ProbeFailure.Tls } || ServiceIssue.Tls in issues) add(DoctorCause.Tls)
    val successful = samples.count { it.latency != null }
    val failures = samples.count { it.failure != null }
    if (networkValidated == true && probe.tunnel && successful == 0 && failures >= 2 &&
        samples.count { it.failure == ProbeFailure.Unreachable } >= 2
    ) add(DoctorCause.Server)
    val variable = successful >= 2 && (connectionScore(samples)?.deductions?.get(DoctorFactor.Variability) ?: 0) >= 8
    if ((successful > 0 && failures > 0) || variable) {
        add(DoctorCause.Unstable)
    }
    if (probe.services.values.any { it.code == 451 && it.issue == ServiceIssue.AccessDenied }) add(DoctorCause.Region)
    if (probe.services.values.any { it.issue != null }) add(DoctorCause.Service)
}
