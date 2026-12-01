package com.v2ray.ang.handler

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class RelayRestoreTransactionTest {
    @TempDir
    lateinit var directory: File

    @Test
    fun rejectsConcurrentReadersAndWriters() {
        val first = checkNotNull(RelayRestoreAccess.tryAcquire(directory, false))
        val second = checkNotNull(RelayRestoreAccess.tryAcquire(directory, false))
        first.close()
        assertNull(RelayRestoreAccess.tryAcquire(directory, true))
        second.close()
        checkNotNull(RelayRestoreAccess.tryAcquire(directory, true)).use {
            assertNull(RelayRestoreAccess.tryAcquire(directory, false))
            assertNull(RelayRestoreAccess.tryAcquire(directory, true))
        }
        assertNotNull(RelayRestoreAccess.tryAcquire(directory, true)?.use { true })
    }

    @Test
    fun preservesGuidsAndSettingsFromPreparedPayload() {
        val payload = JsonParser.parseString("""
            {"createdAt":1000,"appVersion":"1.8.9",
             "subscriptions":[{"guid":"sub-id","subscription":{"enabled":true}}],
             "servers":{"server-id":{"profile":{"subscriptionId":"sub-id","configType":"VLESS"},"alias":"name"}},
             "serverOrder":{"__default_subscription__":[],"sub-id":["server-id"]},"assetSources":[],
             "selectedServer":"server-id","settings":{"pref_favorite_servers":["server-id"],
             "relay_smart_app_presets_v1":"{\"presets\":[]}",
             "pref_connection_profiles":"{\"version\":1,\"wifi\":{\"primary\":\"server-id\"}}"}}
        """.trimIndent()).asJsonObject
        RelayBackupInspection.inspect(payload, null, { false }, false)
        val state = RelayRestoreState.from(payload)
        val disk = FakeDisk(state.copy(main = emptyMap()))
        disk.transaction().apply(state)
        assertEquals(state, disk.value)
        assertEquals("server-id", state.main[RelayRestoreState.SELECTED])
        assertEquals("[\"server-id\"]", state.main[RelayRestoreState.INDEX_PREFIX + "sub-id"])
        assertEquals("name", state.aliases[RelayRestoreState.ALIAS_PREFIX + "server-id"])
        assertEquals(payload["settings"], state.settings)
    }

    @Test
    fun rollsBackPartialWriteAndRecoversAfterAbruptInterruption() {
        val disk = FakeDisk("original")
        disk.failure = IOException("disk write")
        assertThrows(RelayRestoreTransaction.RolledBack::class.java) { disk.transaction().apply("new") }
        assertEquals("original", disk.value)
        assertNull(disk.journal)

        disk.failure = AssertionError("process exited")
        assertThrows(AssertionError::class.java) { disk.transaction().apply("new") }
        assertEquals("new", disk.value)
        assertEquals("original", disk.journal)
        disk.transaction().recover()
        assertEquals("original", disk.value)
        assertNull(disk.journal)
    }

    @Test
    fun insufficientSpaceDoesNotCreateJournalOrWrite() {
        val disk = FakeDisk("original")
        assertThrows(RelayRestoreTransaction.InsufficientSpace::class.java) { disk.transaction(false).apply("new") }
        assertEquals("original", disk.value)
        assertNull(disk.journal)
    }

    @Test
    fun rejectsUnreadableInsuranceBeforeReplacement() {
        val disk = FakeDisk("original")
        disk.unreadable = true
        assertThrows(IOException::class.java) { disk.transaction().apply("new") }
        assertEquals("original", disk.value)
        assertNull(disk.journal)
    }

    private class FakeDisk<T>(var value: T) {
        var journal: T? = null
        var failure: Throwable? = null
        var unreadable = false

        fun transaction(space: Boolean = true) = RelayRestoreTransaction(
            hasJournal = { journal != null },
            readJournal = { if (unreadable) throw IOException("unreadable journal") else checkNotNull(journal) },
            saveJournal = { journal = it },
            discardJournal = { journal = null },
            capture = { value },
            replace = { updated ->
                value = updated
                failure?.let {
                    failure = null
                    throw it
                }
            },
            hasSpace = { _, _ -> space },
        )
    }
}
