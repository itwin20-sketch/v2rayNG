package com.v2ray.ang.core

import com.v2ray.ang.service.SmartSwitchResult
import com.v2ray.ang.vm.SmartJournalFailure
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Orders native shutdown and network handovers for the daemon's single controller. */
internal class CoreTransition {
    private val mutex = Mutex()

    suspend fun <T> stop(close: () -> T): T = mutex.withLock { close() }

    suspend fun <T : Any> handover(
        blocked: () -> SmartJournalFailure?,
        tunnel: () -> T?,
        stopOldCore: () -> Unit,
        launch: (T, () -> Boolean) -> Boolean,
        commit: () -> Unit,
        finish: () -> Unit,
    ): SmartSwitchResult = mutex.withLock {
        blocked()?.let { return@withLock SmartSwitchResult.Blocked(it) }
        val descriptor = tunnel() ?: return@withLock SmartSwitchResult.Blocked(SmartJournalFailure.MissingTunnel)
        try {
            stopOldCore()
            blocked()?.let { return@withLock SmartSwitchResult.Blocked(it) }
            var refusal: SmartJournalFailure? = null
            val launched = launch(descriptor) { blocked().also { refusal = it } == null }
            if (!launched) return@withLock refusal?.let { SmartSwitchResult.Blocked(it) } ?: SmartSwitchResult.Failed
            blocked()?.let { return@withLock SmartSwitchResult.Blocked(it) }
            commit()
            SmartSwitchResult.Started
        } finally {
            finish()
        }
    }

    suspend fun reload(isCurrent: () -> Boolean, reconnect: () -> Boolean): Boolean =
        mutex.withLock { isCurrent() && reconnect() }
}
