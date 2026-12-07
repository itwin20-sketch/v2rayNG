package com.v2ray.ang.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

internal const val PROXY_PROBE_LIMIT = 4

internal fun pingBatchWidth(configured: Int, conserveResources: Boolean): Int =
    if (!conserveResources && (configured == 8 || configured == 12)) configured
    else configured.coerceIn(1, PROXY_PROBE_LIMIT)

internal suspend fun <T> drainPingQueue(targets: List<T>, width: Int, check: suspend (T) -> Unit) = coroutineScope {
    val next = AtomicInteger()
    repeat(minOf(width, targets.size)) {
        launch {
            while (isActive) {
                val item = targets.getOrNull(next.getAndIncrement()) ?: break
                check(item)
            }
        }
    }
}

internal class PingProgressCadence {
    private var lastUpdate = 0L

    fun shouldPublish(completed: Int, total: Int, nowMillis: Long): Boolean {
        if (completed != 1 && completed != total && nowMillis - lastUpdate < 125) return false
        lastUpdate = nowMillis
        return true
    }
}

internal data class TcpProbeKey(
    val networkRevision: Long,
    val host: String,
    val port: Int,
    val firstTimeoutMillis: Int,
    val retryTimeoutMillis: Int,
)

/** Only concurrent callers or callers within a short window on the same link share evidence. */
internal class TcpBatchProbes<T>(private val nowMillis: () -> Long) {
    private data class Entry<T>(val startedAt: Long, val result: CompletableDeferred<T>)

    private var nextCleanup = 0L
    private val probes = linkedMapOf<TcpProbeKey, Entry<T>>()

    suspend fun measure(key: TcpProbeKey, probe: suspend () -> T): T {
        val now = nowMillis()
        val entry = synchronized(probes) {
            if (now >= nextCleanup) {
                probes.entries.removeAll { it.value.result.isCompleted && now - it.value.startedAt >= 2_000 }
                nextCleanup = now + 2_000
            }
            val existing = probes[key]
            if (existing != null && (!existing.result.isCompleted || now - existing.startedAt < 2_000)) {
                return@synchronized existing to false
            }
            val created = Entry(now, CompletableDeferred<T>())
            probes[key] = created
            created to true
        }
        val (shared, owner) = entry
        if (!owner) return shared.result.await()
        try {
            return probe().also { shared.result.complete(it) }
        } catch (error: Throwable) {
            synchronized(probes) { probes.remove(key, shared) }
            shared.result.completeExceptionally(error)
            throw error
        }
    }
}
