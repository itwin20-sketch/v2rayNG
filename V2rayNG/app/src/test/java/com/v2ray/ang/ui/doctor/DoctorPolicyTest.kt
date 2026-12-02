package com.v2ray.ang.ui.doctor

import com.v2ray.ang.core.canProbeSmartRoute
import com.v2ray.ang.dto.DoctorEgress
import com.v2ray.ang.dto.DoctorProbe
import com.v2ray.ang.dto.DoctorSample
import com.v2ray.ang.dto.ProbeFailure
import com.v2ray.ang.handler.ServiceCheckResult
import com.v2ray.ang.ui.mobile.doctor.DOCTOR_DAY_MS
import com.v2ray.ang.ui.mobile.doctor.DOCTOR_RETENTION_MS
import com.v2ray.ang.ui.mobile.doctor.DoctorCause
import com.v2ray.ang.ui.mobile.doctor.DoctorFactor
import com.v2ray.ang.ui.mobile.doctor.DoctorHistoryEntry
import com.v2ray.ang.ui.mobile.doctor.DoctorObservation
import com.v2ray.ang.ui.mobile.doctor.DoctorReport
import com.v2ray.ang.ui.mobile.doctor.connectionScore
import com.v2ray.ang.ui.mobile.doctor.doctorBuckets
import com.v2ray.ang.ui.mobile.doctor.likelyDoctorCauses
import com.v2ray.ang.ui.mobile.doctor.retainDoctorHistory
import java.io.ByteArrayOutputStream
import java.io.ObjectOutputStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DoctorPolicyTest {
    @Test
    fun verifiedCustomProxyDoesNotReportAMissingRoute() {
        val probe = DoctorProbe(1, core = true, tunnel = true, lockdown = true, nativeRoute = false,
            transportAvailable = true, customConfiguration = true)
        assertEquals(true, probe.diagnosticRoute)
        assertEquals(emptySet<DoctorCause>(), likelyDoctorCauses(true, probe))
    }

    @Test
    fun scoresOnlyMeasuredSamples() {
        assertNull(connectionScore(listOf(DoctorSample(1, latency = 42), DoctorSample(2), DoctorSample(3))))
        assertEquals(100, connectionScore(listOf(40L, 50L, 60L).mapIndexed { index, time ->
            DoctorSample(index.toLong(), latency = time)
        })?.value)
        val down = List(3) { DoctorSample(it.toLong(), failure = ProbeFailure.Timeout) }
        assertEquals(0, connectionScore(down)?.value)
        val mixed = listOf(DoctorSample(1, 100), DoctorSample(2, 300), down.first())
        val score = requireNotNull(connectionScore(mixed))
        assertEquals(20, score.deductions[DoctorFactor.Availability])
        assertTrue(score.deductions.containsKey(DoctorFactor.Variability))
        assertEquals(100 - score.deductions.values.sum(), score.value)
    }

    @Test
    fun requiresEvidenceBeforeSuggestingACause() {
        val failed = DoctorProbe(1, core = true, tunnel = true, lockdown = true, nativeRoute = true,
            samples = List(3) { DoctorSample(it.toLong(), failure = ProbeFailure.Timeout) })
        assertFalse(DoctorCause.Server in likelyDoctorCauses(null, failed))
        assertEquals(setOf(DoctorCause.Physical, DoctorCause.Timeout), likelyDoctorCauses(false, failed))
        assertEquals(setOf(DoctorCause.Timeout), likelyDoctorCauses(true, failed))
        val dns = failed.copy(samples = listOf(DoctorSample(1, failure = ProbeFailure.Dns)))
        assertEquals(setOf(DoctorCause.Dns), likelyDoctorCauses(true, dns))
        assertFalse(DoctorCause.Region in likelyDoctorCauses(true,
            failed.copy(services = mapOf("site" to ServiceCheckResult.http(403, 12, 2)))))
        assertTrue(DoctorCause.Region in likelyDoctorCauses(true,
            failed.copy(services = mapOf("site" to ServiceCheckResult.http(451, 12, 2)))))
    }

    @Test
    fun separatesTunnelTcpHttpsAndActualProbeRoutes() {
        val noTunnel = DoctorProbe(1, core = true, tunnel = false, lockdown = null, nativeRoute = true)
        assertEquals(setOf(DoctorCause.Tunnel), likelyDoctorCauses(true, noTunnel))
        assertTrue(noTunnel.routes.isEmpty())
        val tcp = noTunnel.copy(tunnel = true, samples = List(2) {
            DoctorSample(it.toLong(), failure = ProbeFailure.Unreachable, stage = com.v2ray.ang.dto.DoctorStage.Tcp)
        })
        assertEquals(setOf(DoctorCause.Tcp, DoctorCause.Server), likelyDoctorCauses(true, tcp))
        assertEquals(setOf(com.v2ray.ang.dto.DoctorRoute.NativeOutbound), tcp.routes)
        val mixed = tcp.copy(transportAvailable = true, egress = DoctorEgress(ipv4 = "8.8.8.8"),
            services = mapOf("private-service" to ServiceCheckResult.http(503, 60, 2)))
        assertTrue(DoctorCause.Https in likelyDoctorCauses(true, mixed))
        val report = DoctorReport.from(mixed, emptySet(), mixed.samples)
        assertEquals(2, report.routes.size)
        assertEquals(1, report.servicesChecked)
        assertFalse("private-service" in report.toString())
        assertFalse("8.8.8.8" in report.toString())
    }

    @Test
    fun localProxyVerificationRejectsRiskyRoutes() {
        fun config(rule: String) = """
            {"outbounds":[{"tag":"proxy","protocol":"vless"},{"tag":"direct","protocol":"freedom"}],
             "routing":{"rules":[$rule]}}
        """.trimIndent()
        assertTrue(canProbeSmartRoute(config("""{"outboundTag":"direct","inboundTag":["socks"]}""")))
        assertFalse(canProbeSmartRoute(config("""{"outboundTag":"direct","inboundTag":["socks"]}"""), setOf("socks")))
        assertTrue(canProbeSmartRoute(config("""{"outboundTag":"direct","inboundTag":["tun"]}"""), setOf("socks")))
        assertFalse(canProbeSmartRoute(config("""{"outboundTag":"direct","domain":["geosite:private"]}"""), setOf("socks")))
    }

    @Test
    fun limitsRetentionAndKeepsGapsUnknown() {
        val now = 12 * DOCTOR_DAY_MS
        val old = DoctorHistoryEntry(now - DOCTOR_RETENTION_MS - 1, DoctorObservation.Failure)
        val future = DoctorHistoryEntry(now + 1, DoctorObservation.Failure)
        val current = DoctorHistoryEntry(now, DoctorObservation.Success, value = 75)
        val event = DoctorHistoryEntry(now, DoctorObservation.IpChange)
        val eligible = retainDoctorHistory(listOf(old, future, current, current, event), now)
        assertEquals(listOf(current, event), eligible)
        val buckets = doctorBuckets(eligible, now, DOCTOR_DAY_MS)
        assertNull(buckets.first().fraction)
        assertEquals(1f, buckets.last().fraction)
        assertEquals(1, buckets.sumOf { it.successes })
    }

    @Test
    fun exportsOnlyTypedObservationsAndSerializesDaemonResult() {
        val probe = DoctorProbe(1, true, true, true, true, samples = listOf(DoctorSample(2, 50)),
            egress = DoctorEgress("8.8.8.8", "2606:4700::1111", "SE", true),
            services = mapOf("private-site-name" to ServiceCheckResult.http(200, 1, 2)))
        val report = DoctorReport.from(probe, emptySet(), probe.samples)
        val text = report.toString()
        assertEquals(50L, report.averageLatency)
        assertFalse("8.8.8.8" in text)
        assertFalse("2606:4700" in text)
        assertFalse("private-site-name" in text)
        ByteArrayOutputStream().use { buffer ->
            ObjectOutputStream(buffer).use { it.writeObject(probe) }
            assertTrue(buffer.size() > 0)
        }
    }
}
