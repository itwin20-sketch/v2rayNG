package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RelayUpdateTest {
    @Test
    fun onlyRelayTagsAreCandidates() {
        assertEquals("1.5.0", UpdateCheckerManager.relayVersion("relay-v1.5.0"))
        assertNull(UpdateCheckerManager.relayVersion("v2.4.3"))
        assertTrue(UpdateCheckerManager.newerVersion("1.10.0", "1.9.0"))
        assertFalse(UpdateCheckerManager.newerVersion("1.5.0", "1.5.0"))
    }

    @Test
    fun requiresAnImmutableOfficialApkOfTheRequestedArchitecture() {
        val expected = "https://raw.githubusercontent.com/itwin20-sketch/v2rayNG/${"a".repeat(40)}/RELAY-1.5.0-arm64-v8a.apk"
        assertEquals(expected, UpdateCheckerManager.relayDownload("[APK]($expected)", "1.5.0", "arm64-v8a"))
        assertNull(UpdateCheckerManager.relayDownload(expected.replace("itwin20-sketch", "2dust"), "1.5.0", "arm64-v8a"))
        assertNull(UpdateCheckerManager.relayDownload(expected, "1.5.0", "x86_64"))
        assertNull(UpdateCheckerManager.relayDownload(expected + ".zip", "1.5.0", "arm64-v8a"))
    }
}
