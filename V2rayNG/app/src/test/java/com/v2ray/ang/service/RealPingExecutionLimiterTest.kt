package com.v2ray.ang.service

import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.vm.ProfileLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class RealPingExecutionLimiterTest {

    @Test
    fun customConfigMeasurementsAreSerializedAcrossWorkers() {
        runBlocking {
            val active = AtomicInteger(0)
            val maxActive = AtomicInteger(0)

            List(8) {
                async(Dispatchers.Default) {
                    RealPingExecutionLimiter.run(EConfigType.CUSTOM) {
                        val current = active.incrementAndGet()
                        maxActive.accumulateAndGet(current, ::maxOf)
                        Thread.sleep(20)
                        active.decrementAndGet()
                    }
                }
            }.awaitAll()

            assertEquals(1, maxActive.get())
        }
    }

    @Test
    fun generatedConfigMeasurementsRemainConcurrent() {
        runBlocking {
            val entered = CountDownLatch(2)
            val release = CountDownLatch(1)

            val jobs = List(2) {
                async(Dispatchers.Default) {
                    RealPingExecutionLimiter.run(EConfigType.VMESS) {
                        entered.countDown()
                        release.await(5, TimeUnit.SECONDS)
                    }
                }
            }

            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS))
            } finally {
                release.countDown()
            }
            jobs.awaitAll()
        }
    }

    @Test
    fun aCancelledBatchDrainsItsNativeJobBeforeTheNextBatchCanStart() = runBlocking {
        val enteredNative = CountDownLatch(1)
        val releaseNative = CountDownLatch(1)
        val nextEntered = CompletableDeferred<Unit>()
        val gate = RealPingExecutionLimiter.batch
        val previous = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.withLock {
                coroutineScope {
                    launch(Dispatchers.IO) {
                        enteredNative.countDown()
                        releaseNative.await(3, TimeUnit.SECONDS)
                    }
                }
            }
        }
        try {
            assertTrue(enteredNative.await(3, TimeUnit.SECONDS))
            previous.cancel()
            val next = launch(start = CoroutineStart.UNDISPATCHED) {
                gate.withLock { nextEntered.complete(Unit) }
            }
            assertFalse(nextEntered.isCompleted)
            releaseNative.countDown()
            next.join()
            assertTrue(nextEntered.isCompleted)
        } finally {
            releaseNative.countDown()
        }
    }

    @Test
    fun aProbeStartedBeforeAHandoverRemainsInvalidEvenWhenTheOriginalNetworkReturns() {
        val wifi = ProfileLink(ProfileNetwork.Wifi, 1)
        val initial = ProbeLink().update(wifi)
        val mobile = initial.update(ProfileLink(ProfileNetwork.Mobile, 2))
        val returned = mobile.update(wifi)
        assertEquals(initial, initial.update(wifi.copy(validated = true)))
        assertFalse(initial == mobile)
        assertFalse(initial == returned)
        assertEquals(initial.link, returned.link)
    }
}
