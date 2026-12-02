package com.v2ray.ang.ui.mobile.doctor

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val DOCTOR_DAY_MS = 86_400_000L
internal const val DOCTOR_RETENTION_MS = 7 * DOCTOR_DAY_MS
private const val HISTORY_LIMIT = 4000

internal enum class DoctorObservation { Success, Failure, Outage, Reconnect, Session, IpChange }

internal data class DoctorHistoryEntry(
    val at: Long,
    val type: DoctorObservation,
    val network: ProfileNetwork = ProfileNetwork.Other,
    val value: Long? = null,
)

/** Persists observations rather than configurations, server identifiers or endpoint addresses. */
internal object DoctorHistory {
    private val mutex = Mutex()
    private val gson = Gson()
    private val entriesType = object : TypeToken<List<DoctorHistoryEntry>>() {}.type

    suspend fun read(): List<DoctorHistoryEntry> = update(emptyList())

    suspend fun update(entries: List<DoctorHistoryEntry>): List<DoctorHistoryEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = decode(MmkvManager.decodeSettingsString(AppConfig.PREF_DOCTOR_HISTORY))
            val next = retainDoctorHistory(current + entries, System.currentTimeMillis())
            if (next != current && !write(next)) return@withLock current
            next
        }
    }

    suspend fun clear(): Boolean = withContext(Dispatchers.IO) { mutex.withLock { write(emptyList()) } }

    private fun decode(raw: String?): List<DoctorHistoryEntry> {
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            gson.fromJson<List<DoctorHistoryEntry?>>(raw, entriesType).orEmpty().filterNotNull()
        } catch (error: RuntimeException) {
            LogUtil.w(AppConfig.TAG, "Failed to decode Doctor history", error)
            emptyList()
        }
    }

    private fun write(entries: List<DoctorHistoryEntry>): Boolean =
        MmkvManager.encodeSettings(AppConfig.PREF_DOCTOR_HISTORY, gson.toJson(entries)).also { saved ->
            if (!saved) LogUtil.w(AppConfig.TAG, "Failed to save Doctor history")
        }
}

internal fun retainDoctorHistory(entries: List<DoctorHistoryEntry>, now: Long): List<DoctorHistoryEntry> =
    entries.filter { it.at in (now - DOCTOR_RETENTION_MS)..now }
        .distinct().sortedBy(DoctorHistoryEntry::at).takeLast(HISTORY_LIMIT)

internal data class DoctorBucket(val successes: Int, val failures: Int) {
    val fraction: Float? get() = (successes + failures).takeIf { it > 0 }?.let { successes.toFloat() / it }
}

internal fun doctorBuckets(
    entries: List<DoctorHistoryEntry>,
    now: Long,
    duration: Long,
    slots: Int = 12,
): List<DoctorBucket> {
    val start = now - duration
    val counts = Array(slots) { IntArray(2) }
    entries.forEach { entry ->
        if (entry.at in start..now && entry.type in setOf(DoctorObservation.Success, DoctorObservation.Failure)) {
            val index = ((entry.at - start) * slots / duration).toInt().coerceAtMost(slots - 1)
            counts[index][if (entry.type == DoctorObservation.Success) 0 else 1]++
        }
    }
    return counts.map { DoctorBucket(it[0], it[1]) }
}

/** Closed export schema. Live IPs, profile names, logs and other raw strings are never inputs. */
internal data class DoctorReport(
    val score: Int?,
    val attempts: Int,
    val successful: Int,
    val averageLatency: Long?,
    val core: Boolean?,
    val tunnel: Boolean?,
    val lockdown: Boolean?,
    val causes: Set<DoctorCause>,
    val routes: Set<com.v2ray.ang.dto.DoctorRoute>,
    val network: ProfileNetwork?,
    val servicesChecked: Int,
) {
    companion object {
        fun from(
            probe: com.v2ray.ang.dto.DoctorProbe?, causes: Set<DoctorCause>, samples: List<com.v2ray.ang.dto.DoctorSample>, observedOutages: Int = 0, network: ProfileNetwork? = null,
        ): DoctorReport {
            val good = samples.mapNotNull { it.latency }
            return DoctorReport(connectionScore(samples, now = System.currentTimeMillis(), observedOutages = observedOutages)?.value, samples.size, good.size,
                good.takeIf { it.isNotEmpty() }?.average()?.toLong(), probe?.core, probe?.tunnel, probe?.lockdown, causes, probe?.routes.orEmpty(), network, probe?.services?.size ?: 0)
        }
    }
}
