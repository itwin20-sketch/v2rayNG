package com.v2ray.ang.handler

import com.v2ray.ang.dto.GitHubRelease
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RelayOtaTest {
    private val abi = "arm64-v8a"

    private fun release(version: String, architecture: String = abi, draft: Boolean = false, pre: Boolean = false): GitHubRelease {
        val name = "RELAY-$version-$architecture.apk"
        val url = "${UpdateCheckerManager.REPOSITORY}/releases/download/relay-v$version/$name"
        return GitHubRelease("relay-v$version", "Changes", listOf(GitHubRelease.Asset(name, url, 32)), pre, draft)
    }

    @Test
    fun `published compatible releases only and respect skip`() {
        val releases = listOf(release("2.0.0", pre = true), release("2.1.0", draft = true),
            release("1.9.0", "x86"), release("1.8.0"), release("1.7.0"))
        assertEquals("1.8.0", UpdateCheckerManager.selectRelease(releases, "1.6.0", listOf(abi), null).latestVersion)
        assertEquals("1.7.0", UpdateCheckerManager.selectRelease(releases, "1.6.0", listOf(abi), "1.8.0").latestVersion)
        assertFalse(UpdateCheckerManager.selectRelease(releases, "1.9.0", listOf(abi), null).hasUpdate)
    }

    @Test
    fun `rejects untrusted origin and invalid published digest`() {
        assertTrue(UpdateCheckerManager.isTrustedTransport("https://release-assets.githubusercontent.com/path"))
        assertFalse(UpdateCheckerManager.isTrustedTransport("http://github.com/path"))
        assertFalse(UpdateCheckerManager.isTrustedTransport("https://github.com.example/path"))
        val digest = "ab".repeat(32)
        assertTrue(UpdateCheckerManager.checksumMatches(digest.uppercase(), digest))
        assertFalse(UpdateCheckerManager.checksumMatches("00".repeat(32), digest))
        assertFalse(UpdateCheckerManager.checksumMatches("invalid", digest))
    }

    @Test
    fun `version code Android ABI and debuggable status gate installation`() {
        fun eligible(code: Long = 4, minimum: Int = 24, debug: Boolean = false, abi: Boolean = true) =
            UpdateCheckerManager.isUpgrade("relay", "1.8.0", code, "relay", "1.7.0", 3, "1.8.0", minimum, 25, debug, abi)
        assertTrue(eligible())
        assertFalse(eligible(code = 3))
        assertFalse(eligible(minimum = 26))
        assertFalse(eligible(debug = true))
        assertFalse(eligible(abi = false))
    }

    @Test
    fun `automatic requests are throttled and recover after wall clock changes`() {
        val day = RelayUpdateSchedule.INTERVAL
        assertFalse(RelayUpdateSchedule.canCheck(100, day))
        assertTrue(RelayUpdateSchedule.canCheck(100, day + 100))
        assertTrue(RelayUpdateSchedule.canCheck(100, 99))
    }
}
