package com.v2ray.ang.handler

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException

/** One lease per process and lock file, with reference counting for concurrent readers. */
internal object RelayRestoreAccess {
    private data class Held(val file: RandomAccessFile, val exclusive: Boolean, var count: Int)
    private val held = mutableMapOf<File, Held>()

    fun tryAcquire(directory: File, exclusive: Boolean, name: String = "relay-restore.lock"): Closeable? = synchronized(held) {
        val path = File(directory, name).canonicalFile
        val current = held[path]
        if (current != null) {
            if (exclusive || current.exclusive) return null
            current.count++
        } else {
            val file = RandomAccessFile(path, "rw")
            try {
                val lock = try {
                    file.channel.tryLock(0, Long.MAX_VALUE, !exclusive)
                } catch (_: OverlappingFileLockException) {
                    null
                }
                if (lock == null) {
                    file.close()
                    return null
                }
                held[path] = Held(file, exclusive, 1)
            } catch (error: Exception) {
                file.close()
                throw error
            }
        }
        var released = false
        Closeable {
            synchronized(held) {
                if (!released) {
                    released = true
                    val entry = checkNotNull(held[path])
                    if (--entry.count == 0) {
                        held.remove(path)
                        entry.file.close()
                    }
                }
            }
        }
    }
}
