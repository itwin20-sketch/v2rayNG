package com.v2ray.ang.handler

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A subscription can be refreshed by the activity, the task process or WorkManager. */
internal object SubscriptionRefreshLock {
    private val localLocks = ConcurrentHashMap.newKeySet<File>()

    fun <T : Any> tryRun(directory: File, id: String, block: () -> T): T? {
        directory.mkdirs()
        val name = UUID.nameUUIDFromBytes(id.toByteArray(Charsets.UTF_8)).toString()
        val path = File(directory, name).canonicalFile
        if (!localLocks.add(path)) return null
        try {
            return RandomAccessFile(path, "rw").use { file ->
                val lock = try {
                    file.channel.tryLock()
                } catch (_: OverlappingFileLockException) {
                    null
                }
                lock?.use { block() }
            }
        } finally {
            localLocks.remove(path)
        }
    }
}
