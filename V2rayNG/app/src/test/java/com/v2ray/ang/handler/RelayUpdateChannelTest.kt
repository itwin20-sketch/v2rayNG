package com.v2ray.ang.handler

import com.v2ray.ang.dto.GitHubRelease
import com.v2ray.ang.dto.offerKey
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RelayUpdateChannelTest {
    private val abi = "arm64-v8a"
    private val base = "https://raw.githubusercontent.com/itwin20-sketch/v2rayNG/${"a".repeat(40)}"
    private val sha = "b".repeat(64)
    private val preview = GitHubRelease("relay-v2.0.4-preview-8", """
        ARM64 · versionCode `4000819`
        **SHA-256** `$sha`
        [APK]($base/RELAY-2.0.4-Preview-8-$abi.apk)
    """.trimIndent(), emptyList(), prerelease = true)
    private val stable = GitHubRelease("relay-v2.0.4", """
        versionCode `4000820`
        SHA-256 APK `$sha`
        [APK]($base/RELAY-2.0.4-$abi.apk)
    """.trimIndent(), emptyList())

    @Test
    fun previewIsOptInAndCanOfferAHigherBuildWithTheSameVersion() {
        assertFalse(UpdateCheckerManager.selectRelease(listOf(preview), "2.0.4", listOf(abi), null,
            installedCode = 4000818).hasUpdate)
        val result = UpdateCheckerManager.selectRelease(listOf(preview), "2.0.4", listOf(abi), null,
            preview = true, installedCode = 4000818)
        assertTrue(result.hasUpdate)
        assertEquals(sha, result.sha256)
        assertEquals("2.0.4@4000819", result.offerKey)
        assertFalse(UpdateCheckerManager.selectRelease(listOf(preview), "2.0.4", listOf(abi), null,
            preview = true, installedCode = 4000819).hasUpdate)
    }

    @Test
    fun automaticPreviewCheckStillConsultsLatestForStablePromotion() {
        for (manual in listOf(false, true)) {
            val result = UpdateCheckerManager.discoverRelease("2.0.4", listOf(abi), "2.0.4@4000819", manual,
                { listOf(preview) }, { stable }, preview = true, installedCode = 4000819)
            assertEquals(4000820L, result.versionCode)
            assertEquals("$base/RELAY-2.0.4-$abi.apk", result.downloadUrl)
        }
    }

    @Test
    fun malformedPreviewMetadataCannotBecomeAnOffer() {
        val invalid = listOf(preview.copy(draft = true), preview.copy(body = preview.body.replace(sha, "missing")),
            preview.copy(body = preview.body.replace("4000819", "missing")),
            preview.copy(body = preview.body.replace("itwin20-sketch", "foreign")))
        assertFalse(UpdateCheckerManager.selectRelease(invalid, "2.0.3", listOf(abi), null,
            preview = true, installedCode = 4000811).hasUpdate)
    }

    @Test
    fun archiveMustMatchDeclaredCodeAndCannotDowngrade() {
        fun accepted(code: Long, published: Long?) = UpdateCheckerManager.isUpgrade("pkg", "2.0.4", code,
            "pkg", "2.0.4", 4000819, "2.0.4", 24, 35, false, true, published)
        assertTrue(accepted(4000820, 4000820))
        assertFalse(accepted(4000821, 4000820))
        assertFalse(accepted(4000818, 4000818))
        assertFalse(accepted(4000820, null))
    }
}
