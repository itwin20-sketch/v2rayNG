package com.v2ray.ang.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Orders native shutdown and network handovers for the daemon's single controller. */
internal class CoreTransition {
    private val mutex = Mutex()

    suspend fun <T> stop(close: () -> T): T = mutex.withLock { close() }

    suspend fun reload(isCurrent: () -> Boolean, reconnect: () -> Boolean): Boolean =
        mutex.withLock { isCurrent() && reconnect() }
}
