package com.v2ray.ang.ui.mobile.doctor

import com.v2ray.ang.dto.DoctorProbe
import com.v2ray.ang.dto.DoctorSample
import com.v2ray.ang.dto.ProbeFailure
import com.v2ray.ang.handler.ServiceIssue

internal enum class DoctorCause { Physical, Server, Dns, Tls, Unstable, Region, Routing, Service }
internal enum class DoctorFactor { Availability, Latency, Variability }

internal data class DoctorScore(val value: Int, val deductions: Map<DoctorFactor, Int>)

internal fun connectionScore(samples: List<DoctorSample>): DoctorScore? {
    val measured = samples.filter { it.latency != null || it.failure != null }
    if (measured.size < 3) return null
    val sorted = measured.mapNotNull(DoctorSample::latency).sorted()
    val median = sorted.getOrNull(sorted.size / 2)
    val spread = if (sorted.size > 1) sorted.last() - sorted.first() else 0L
    val availability = 60 * (measured.size - sorted.size) / measured.size
    val latency = if (median == null) 25 else (((median - 100).coerceAtLeast(0) + 19) / 20).coerceAtMost(25).toInt()
    val variation = if (median == null) 15 else (((spread - 25).coerceAtLeast(0) + 14) / 15).coerceAtMost(15).toInt()
    val deductions = mapOf(DoctorFactor.Availability to availability, DoctorFactor.Latency to latency,
        DoctorFactor.Variability to variation).filterValues { it > 0 }
    return DoctorScore(100 - deductions.values.sum(), deductions)
}

internal fun likelyDoctorCauses(networkValidated: Boolean?, probe: DoctorProbe?): Set<DoctorCause> = buildSet {
    if (networkValidated == false) add(DoctorCause.Physical)
    if (probe == null) return@buildSet
    if (probe.core && !probe.diagnosticRoute) add(DoctorCause.Routing)
    val samples = probe.samples
    val issues = probe.services.values.mapNotNull { it.issue }
    if (samples.any { it.failure == ProbeFailure.Dns } || ServiceIssue.Dns in issues || ServiceIssue.DnsResolver in issues) {
        add(DoctorCause.Dns)
    }
    if (samples.any { it.failure == ProbeFailure.Tls } || ServiceIssue.Tls in issues) add(DoctorCause.Tls)
    val successful = samples.count { it.latency != null }
    val failures = samples.count { it.failure != null }
    if (networkValidated == true && successful == 0 && failures >= 2 &&
        samples.none { it.failure == ProbeFailure.Dns || it.failure == ProbeFailure.Tls }
    ) add(DoctorCause.Server)
    val variable = successful >= 2 && (connectionScore(samples)?.deductions?.get(DoctorFactor.Variability) ?: 0) >= 8
    if ((successful > 0 && failures > 0) || variable) {
        add(DoctorCause.Unstable)
    }
    if (probe.services.values.any { it.code == 451 && it.issue == ServiceIssue.AccessDenied }) add(DoctorCause.Region)
    if (probe.services.values.any { it.issue != null }) add(DoctorCause.Service)
}
