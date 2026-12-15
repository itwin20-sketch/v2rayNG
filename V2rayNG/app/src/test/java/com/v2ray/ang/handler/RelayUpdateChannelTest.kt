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

    @Test
    fun explicitCheckCanRecoverASkippedPreviewWithoutRelaxingChannelOrVersionRules() {
        val candidate = preview.copy(tagName = "relay-v2.0.5-preview-5",
            body = preview.body.replace("4000819", "4000826").replace("2.0.4-Preview-8", "2.0.5-Preview-5"))
        fun find(manual: Boolean, previewChannel: Boolean, installedCode: Long) =
            UpdateCheckerManager.discoverRelease("2.0.5", listOf(abi), "2.0.5@4000826", manual,
                { listOf(candidate) }, { null }, preview = previewChannel, installedCode = installedCode)

        val automatic = find(false, true, 4000825)
        assertFalse(automatic.hasUpdate)
        assertEquals("skipped", automatic.error)
        assertEquals(4000826L, find(true, true, 4000825).versionCode)
        assertTrue(find(true, true, 4000825).hasUpdate)
        assertFalse(find(true, false, 4000825).hasUpdate)
        assertFalse(find(true, true, 4000826).hasUpdate)
    }

    @Test
    fun stable205IsANewerBuildForTheSameVersionOnBothChannels() {
        val candidate = stable.copy(tagName = "relay-v2.0.5",
            body = stable.body.replace("4000820", "4000827").replace("2.0.4-", "2.0.5-"))
        for (manual in listOf(false, true)) {
            for (previewChannel in listOf(false, true)) {
                val result = UpdateCheckerManager.discoverRelease("2.0.5", listOf(abi), null, manual,
                    { emptyList() }, { candidate }, preview = previewChannel, installedCode = 4000826)
                assertTrue(result.hasUpdate)
                assertEquals(4000827L, result.versionCode)
                assertEquals(sha, result.sha256)
            }
        }
        assertTrue(UpdateCheckerManager.selectRelease(listOf(candidate), "2.0.4", listOf(abi), null,
            installedCode = 4000820).hasUpdate)
    }
}
