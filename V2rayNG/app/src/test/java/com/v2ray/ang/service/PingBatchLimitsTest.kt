package com.v2ray.ang.service

import com.v2ray.ang.enums.EConfigType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.management.ManagementFactory
import java.util.concurrent.atomic.AtomicInteger

class PingBatchLimitsTest {
    @Test
    fun modesRespectLegacyAndResourceLimits() {
        assertEquals(4, pingBatchWidth(16, false))
        assertEquals(2, pingBatchWidth(2, false))
        assertEquals(8, pingBatchWidth(8, false))
        assertEquals(12, pingBatchWidth(12, false))
        assertEquals(4, pingBatchWidth(12, true))
    }

    @Test
    fun proxyConcurrencyStaysAtFourEvenInFastMode() = runBlocking {
        var running = 0
        var peak = 0
        drainPingQueue((1..24).toList(), 12) {
            RealPingExecutionLimiter.run(EConfigType.VLESS) {
                peak = maxOf(peak, ++running)
                delay(5)
                running--
            }
        }
        assertEquals(4, peak)
    }

    @Test
    fun tcpSharesOnlyCompatibleProbesAndExpiresEvidence() = runBlocking {
        var now = 0L
        val cache = TcpBatchProbes<Int> { now }
        val key = TcpProbeKey(1, "same.example", 443, 500, 1000)
        val ready = CompletableDeferred<Unit>()
        var actual = 0
        val first = async { cache.measure(key) { actual++; ready.await(); 21 } }
        val other = async { cache.measure(key) { actual++; 99 } }
        ready.complete(Unit)
        assertEquals(21, first.await())
        assertEquals(21, other.await())
        assertEquals(1, actual)
        for (different in listOf(key.copy(networkRevision = 2), key.copy(port = 8443),
            key.copy(firstTimeoutMillis = 600), key.copy(retryTimeoutMillis = 1200), key.copy(host = "other.example"))) {
            assertEquals(99, cache.measure(different) { 99 })
        }
        now = 2_000
        assertEquals(35, cache.measure(key) { 35 })
    }

    @Test
    fun cancellationStopsQueueAndReleasesSharedWaiters() = runBlocking {
        val key = TcpProbeKey(1, "same.example", 443, 500, 1000)
        val cache = TcpBatchProbes<Int> { 0 }
        val reached = CompletableDeferred<Unit>()
        val entered = AtomicInteger()
        val batch = launch {
            drainPingQueue((1..100).toList(), 8) {
                if (entered.incrementAndGet() == 8) reached.complete(Unit)
                cache.measure(key) { awaitCancellation() }
            }
        }
        reached.await()
        batch.cancelAndJoin()
        assertEquals(8, entered.get())
        assertEquals(42, cache.measure(key) { 42 })
    }

    @Test
    fun progressEmitsFirstAndFinalWithoutOneEventPerFastProbe() {
        val cadence = PingProgressCadence()
        val published = (1..669).filter { cadence.shouldPublish(it, 669, it.toLong()) }
        assertEquals(1, published.first())
        assertEquals(669, published.last())
        assertTrue(published.size <= 7)
    }

    @Test
    fun syntheticQueueAtRequestedSubscriptionSizes() = runBlocking {
        val os = ManagementFactory.getPlatformMXBean(com.sun.management.OperatingSystemMXBean::class.java)
        for (count in listOf(100, 300, 669, 1000)) {
            for ((width, reuse) in listOf(4 to false, 4 to true, 8 to true, 12 to true)) {
                val cache = TcpBatchProbes<Int> { System.nanoTime() / 1_000_000 }
                val start = System.nanoTime()
                val cpu = os.processCpuTime
                var sockets = 0
                var completed = 0
                drainPingQueue((0 until count).toList(), width) { id ->
                    val connect: suspend () -> Int = { sockets++; delay(3); 40 }
                    if (reuse) cache.measure(TcpProbeKey(1, "synthetic.example", 10000 + id / 2, 500, 1000), connect)
                    else connect()
                    completed++
                }
                println("synthetic n=$count width=$width reuse=$reuse wallMs=${(System.nanoTime() - start) / 1_000_000} cpuMs=${(os.processCpuTime - cpu) / 1_000_000} probes=$sockets")
                assertEquals(count, completed)
                assertEquals(if (reuse) (count + 1) / 2 else count, sockets)
            }
        }
    }
}
