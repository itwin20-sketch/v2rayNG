package com.v2ray.ang.handler

import com.v2ray.ang.fmt.VlessFmt
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RelayOptimizationTest {
    @Test
    fun keepsImportOrderAndProfileIdsAcrossSyntheticRefreshes() {
        for (size in listOf(100, 250, 500, 1000, 2000)) {
            val payload = List(size) { i ->
                "vless://00000000-0000-0000-0000-000000000001@server-$i.example.invalid:443?type=tcp#relay-$i"
            }
            val first = payload.mapIndexed { i, line -> "old-$i" to requireNotNull(VlessFmt.parse(line)) }.toMap()
            val second = payload.mapIndexed { i, line -> "new-$i" to requireNotNull(VlessFmt.parse(line)) }.toMap()
            val retained = ProfileReplacement.unchangedProfileIds(first, second) { _, _ -> true }
            assertEquals(size, retained.size)
            val actual = ProfileReplacement.prependNewProfiles(listOf("handmade"), second.keys.map(retained::getValue))
            assertEquals(first.keys.reversed() + "handmade", actual)
        }
    }

    @Test
    fun excludesUnrelatedAndCurrentFilesFromOtaCleanup() {
        val now = 200_000_000L
        assertTrue(UpdateCheckerManager.isExpiredOtaFile("relay-1234567.apk", 1, now))
        assertFalse(UpdateCheckerManager.isExpiredOtaFile("relay-1234567.apk", now, now))
        assertFalse(UpdateCheckerManager.isExpiredOtaFile("relay-backup.relay", 1, now))
        assertFalse(UpdateCheckerManager.isExpiredOtaFile("RELAY-1.9.0-arm64-v8a.apk", 1, now))
    }
}
