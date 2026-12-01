package com.v2ray.ang.handler

import com.v2ray.ang.util.JsonUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

class RelayAutomaticBackupTest {
    @Test
    fun scheduleStartsDisabledAndRejectsWorkersFromPreviousSettings() {
        val defaults = RelayAutoBackupState()
        assertFalse(defaults.enabled)
        assertFalse(defaults.configured)
        assertNull(defaults.nextEstimated)

        val active = defaults.copy(enabled = true, scheduleId = "current", estimateFrom = 10,
            interval = RelayBackupInterval.Weekly)
        assertTrue(active.acceptsWorker("current"))
        assertFalse(active.acceptsWorker("previous"))
        assertFalse(active.copy(enabled = false).acceptsWorker("current"))
        assertEquals(10L + TimeUnit.DAYS.toMillis(7), active.nextEstimated)
        assertEquals(TimeUnit.DAYS.toMillis(30), RelayBackupInterval.Monthly.next(0))
    }

    @Test
    fun rotatesOnlyRegisteredAutomaticBackupsInTheSelectedFolder() {
        val records = (1L..8L).map { age -> RelayOwnedBackup("folder-a", "auto-$age", "digest", age) }
        val other = RelayOwnedBackup("folder-b", "other", "digest", 0)
        val state = RelayAutoBackupState(tree = "folder-a", keep = 5, owned = records.reversed() + other)
        assertEquals(setOf("auto-1", "auto-2", "auto-3"), state.outdated().map { it.document }.toSet())
        assertTrue(state.copy(tree = "folder-b").outdated().isEmpty())
        assertTrue(state.copy(keep = 10).outdated().isEmpty())
    }

    @Test
    fun persistedSettingsAndOwnedCopiesRoundTrip() {
        val state = RelayAutoBackupState(
            enabled = true, tree = "content://provider/tree/folder", passwordCiphertext = "sealed",
            interval = RelayBackupInterval.Monthly, keep = 3, scheduleId = "same-after-restart",
            estimateFrom = 321, lastSuccess = 301, result = RelayAutoBackupResult.Saved,
            owned = listOf(RelayOwnedBackup("content://provider/tree/folder", "content://provider/tree/folder/document/a", "digest", 301)),
        )
        assertEquals(state, JsonUtil.fromJsonSafe(JsonUtil.toJson(state), RelayAutoBackupState::class.java))
    }

    @Test
    fun scheduledEnvelopeUsesTheExistingManualRestoreReader() {
        val data = """
            {"createdAt":1000,"appVersion":"1.8.9",
             "subscriptions":[],"servers":{},"serverOrder":{"__default_subscription__":[]},
             "assetSources":[],"settings":{"relay_compact_catalog":true}}
        """.trimIndent()
        val password = "Переносимая копия".toCharArray()
        try {
            val archive = RelayBackupEnvelope.encode(data.encodeToByteArray(), password)
            val prepared = RelayPortableBackup.prepare(archive.inputStream(), password)
            assertTrue(prepared.state.settings["relay_compact_catalog"].asBoolean)
            assertEquals(0, prepared.preview.servers)
        } finally {
            password.fill('\u0000')
        }
    }

}
