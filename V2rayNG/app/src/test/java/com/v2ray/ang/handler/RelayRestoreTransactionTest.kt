package com.v2ray.ang.handler

import com.google.gson.JsonParser
import com.v2ray.ang.AppConfig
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
    fun idleProcessLeaseEndsAndWaitingRestorePreventsNewWork() {
        RelayRestoreAccess.tryAcquire(directory, false)!!.use {
            val denied = assertThrows(RelayBackupRestore.Busy::class.java) {
                RelayBackupRestore.withRestoreLease(directory, waitMillis = 0, now = { 0 }) { error("overlap") }
            }
            assertEquals(RelayBackupRestore.Blocker.BackgroundWork, denied.blocker)
        }

        RelayBackupRestore.withRestoreLease(directory, now = { 0 }) {
            assertNull(RelayRestoreAccess.tryAcquire(directory, false))
            assertNull(RelayRestoreAccess.tryAcquire(directory, false, "relay-restore-admission.lock"))
            val duplicate = assertThrows(RelayBackupRestore.Busy::class.java) {
                RelayBackupRestore.withRestoreLease(directory, now = { 0 }) { error("overlap") }
            }
            assertEquals(RelayBackupRestore.Blocker.OtherRestore, duplicate.blocker)
        }
        assertNotNull(RelayRestoreAccess.tryAcquire(directory, false, "relay-restore-admission.lock")?.use { true })
    }

    @Test
    fun liveCoreGetsSpecificBlockerAndReleasedCoreAllowsRestore() {
        RelayRestoreAccess.tryAcquire(directory, false, "relay-restore-core.lock")!!.use {
            val denied = assertThrows(RelayBackupRestore.Busy::class.java) {
                RelayBackupRestore.withRestoreLease(directory, now = { 0 }) { error("overlap") }
            }
            assertEquals(RelayBackupRestore.Blocker.Core, denied.blocker)
        }
        assertEquals("restored", RelayBackupRestore.withRestoreLease(directory, now = { 0 }) { "restored" })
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
        payload.getAsJsonObject("settings").add(
            AppConfig.PREF_PER_APP_PROXY_SET, JsonParser.parseString("""["android","com.example.client"]""")
        )
        val password = "тестовый пароль".toCharArray()
        val original = RelayRestoreState.from(payload).copy(main = emptyMap())
        val disk = FakeDisk(original)
        for (version in listOf("1.8.9", "1.8.10")) {
            payload.addProperty("appVersion", version)
            val backup = RelayPortableBackup.encode(payload, password)
            val document = File(directory, "fixture-$version.relay")
            document.outputStream().use { it.write(backup) }
            val prepared = document.inputStream().use {
                RelayPortableBackup.prepare(it, password, setOf("android", "com.example.client"))
            }
            assertEquals(version, prepared.preview.appVersion)
            assertEquals(1, prepared.preview.servers)
            assertEquals(0, prepared.preview.missingApps)
            disk.failure = IOException("disk write")
            assertThrows(RelayRestoreTransaction.RolledBack::class.java) {
                disk.transaction().apply(prepared.state)
            }
            assertEquals(original, disk.value)
        }
        val state = directory.resolve("fixture-1.8.10.relay").inputStream().use {
            RelayPortableBackup.prepare(it, password).state
        }
        RelayBackupRestore.withRestoreLease(directory, now = { 0 }) {
            val cleanInstall = FakeDisk(state.copy(main = emptyMap(), settings = com.google.gson.JsonObject()))
            cleanInstall.transaction().apply(state)
            assertEquals(state, cleanInstall.value)
            disk.transaction().apply(state)
        }
        assertEquals(state, disk.value)
        assertEquals("server-id", state.main[RelayRestoreState.SELECTED])
        assertEquals("[\"server-id\"]", state.main[RelayRestoreState.INDEX_PREFIX + "sub-id"])
        assertEquals("name", state.aliases[RelayRestoreState.ALIAS_PREFIX + "server-id"])
        assertEquals(payload["settings"], state.settings)
    }

    @Test
    fun reportsReadAuthenticationFormatAndContentFailuresSeparately() {
        val password = "test password".toCharArray()
        val invalidContents = RelayPortableBackup.encode(emptyMap<String, Any>(), password)

        fun assertReason(reason: RelayBackupReadException.Reason, block: () -> Unit) {
            assertEquals(reason, assertThrows(RelayBackupReadException::class.java) { block() }.reason)
        }

        assertReason(RelayBackupReadException.Reason.Authentication) {
            RelayPortableBackup.prepare(invalidContents.inputStream(), "wrong password".toCharArray())
        }
        assertReason(RelayBackupReadException.Reason.Damaged) {
            RelayPortableBackup.prepare(invalidContents.copyOf(invalidContents.size - 1).inputStream(), password)
        }
        assertReason(RelayBackupReadException.Reason.Unsupported) {
            val unsupported = invalidContents.copyOf().apply { this[4] = 127 }
            RelayPortableBackup.prepare(unsupported.inputStream(), password)
        }
        assertReason(RelayBackupReadException.Reason.Content) {
            RelayPortableBackup.prepare(invalidContents.inputStream(), password)
        }
        assertReason(RelayBackupReadException.Reason.Read) {
            RelayPortableBackup.prepare(object : java.io.InputStream() {
                override fun read(): Int = throw IOException("test read error")
            }, password)
        }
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
