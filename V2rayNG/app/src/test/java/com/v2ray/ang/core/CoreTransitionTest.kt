package com.v2ray.ang.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class CoreTransitionTest {
    @Test
    fun `shutdown follows an in-flight handover before releasing the listener`() = runBlocking {
        withTimeout(5_000) {
            val transition = CoreTransition()
            val reloading = CountDownLatch(1)
            val allowReloadToFinish = CountDownLatch(1)
            val operations = mutableListOf<String>()
            val reload = async(Dispatchers.IO) {
                transition.reload(isCurrent = { true }) {
                    reloading.countDown()
                    assertTrue(allowReloadToFinish.await(3, TimeUnit.SECONDS))
                    operations += "reload"
                    true
                }
            }
            try {
                assertTrue(reloading.await(3, TimeUnit.SECONDS))
                val stop = async { transition.stop { operations += "stop" } }
                kotlinx.coroutines.yield()
                assertFalse(stop.isCompleted)
                allowReloadToFinish.countDown()
                assertTrue(reload.await())
                stop.await()
                assertEquals(listOf("reload", "stop"), operations)
            } finally {
                allowReloadToFinish.countDown()
            }
        }
    }

    @Test
    fun `handover from a detached monitor cannot reopen the listener`() = runBlocking {
        val transition = CoreTransition()
        var current = true
        transition.stop { current = false }

        assertFalse(transition.reload(isCurrent = { current }) { error("Detached monitor reloaded the core") })
    }
}
