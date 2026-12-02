package com.v2ray.ang.handler

import java.io.IOException

/** Storage adapter must flush changes and retain the journal until discard succeeds. */
internal class RelayRestoreTransaction<T>(
    private val hasJournal: () -> Boolean,
    private val readJournal: () -> T,
    private val saveJournal: (T) -> Unit,
    private val discardJournal: () -> Unit,
    private val capture: () -> T,
    private val replace: (T) -> Unit,
    private val hasSpace: (T, T) -> Boolean,
) {
    class InsufficientSpace : IOException()
    class RolledBack(cause: Throwable) : IOException(cause)
    class RecoveryRequired(cause: Throwable) : IOException(cause)

    fun recover() {
        if (!hasJournal()) return
        val original = readJournal()
        replace(original)
        check(capture() == original)
        discardJournal()
    }

    fun apply(target: T) {
        recover()
        val original = capture()
        if (!hasSpace(original, target)) throw InsufficientSpace()
        try {
            saveJournal(original)
            check(readJournal() == original)
        } catch (failure: Exception) {
            if (hasJournal()) discardJournal()
            throw failure
        }
        try {
            replace(target)
            check(capture() == target)
            discardJournal()
        } catch (failure: Exception) {
            try {
                recover()
            } catch (rollbackFailure: Exception) {
                failure.addSuppressed(rollbackFailure)
                throw RecoveryRequired(failure)
            }
            throw RolledBack(failure)
        }
    }
}
