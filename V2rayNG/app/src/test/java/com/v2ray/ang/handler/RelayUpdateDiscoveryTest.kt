package com.v2ray.ang.handler

import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.dto.GitHubRelease
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RelayUpdateDiscoveryTest {
    private val abi = "arm64-v8a"
    private fun release(version: String) = GitHubRelease(
        "relay-v$version", "", listOf(GitHubRelease.Asset("RELAY-$version-$abi.apk",
            "${UpdateCheckerManager.REPOSITORY}/releases/download/relay-v$version/RELAY-$version-$abi.apk", 100)),
    )

    @Test
    fun fallsBackWhenListLacksNewVersionAndAcceptsFourPartTags() {
        var requests = 0
        val result = UpdateCheckerManager.discoverRelease("1.9.2", listOf(abi), null, false,
            { listOf(release("1.9.1")) }, { requests++; release("1.9.2.1") })
        assertEquals("1.9.2.1", result.latestVersion)
        assertTrue(result.hasUpdate)
        assertEquals(1, requests)
    }

    @Test
    fun manualChecksBothSourcesAndChoosesNewestCompatibleStableVersion() {
        fun find(manual: Boolean, latest: GitHubRelease?) = UpdateCheckerManager.discoverRelease(
            "1.9.2", listOf(abi), null, manual,
            { listOf(release("1.9.2.1")) }, { check(manual); latest })
        assertEquals("1.9.2.1", find(false, null).latestVersion)
        assertEquals("1.9.3", find(true, release("1.9.3")).latestVersion)
        assertEquals("1.9.2.1", find(true, release("1.9.3").copy(prerelease = true)).latestVersion)
    }

    @Test
    fun aWorkingSourceSurvivesFailureOfTheOther() {
        val failed: () -> Nothing = { throw IOException() }
        val candidate = release("1.9.2.1")
        assertTrue(UpdateCheckerManager.discoverRelease("1.9.2", listOf(abi), null, false,
            failed, { candidate }).hasUpdate)
        assertTrue(UpdateCheckerManager.discoverRelease("1.9.2", listOf(abi), null, true,
            { listOf(candidate) }, failed).hasUpdate)
        assertThrows(IOException::class.java) {
            UpdateCheckerManager.discoverRelease("1.9.2", listOf(abi), null, true, failed, failed)
        }
    }

    @Test
    fun negativeCacheExpiresAfterSixHoursAndCanThenDiscoverUpdate() {
        val saved = RelayUpdateSnapshot(1000, CheckUpdateResult(false))
        val sixHours = 21_600_000L
        assertFalse(RelayUpdateSchedule.shouldRefresh(saved, 999 + sixHours, false))
        assertTrue(RelayUpdateSchedule.shouldRefresh(saved, 1000 + sixHours, false))
        assertTrue(RelayUpdateSchedule.shouldRefresh(saved, 1000, true))
        assertTrue(RelayUpdateSchedule.shouldRefresh(saved.copy(result = CheckUpdateResult(true)), 1000 + sixHours, false))
        assertTrue(UpdateCheckerManager.discoverRelease("1.9.2", listOf(abi), null, false,
            { listOf(release("1.9.2")) }, { release("1.9.2.1") }).hasUpdate)
    }

    @Test
    fun foregroundRechecksAfterThirtyMinutesWithoutAdvancingTheWorker() {
        val checkedAt = 1000L
        val thirtyMinutes = 30 * 60_000L
        for (hasUpdate in listOf(false, true)) {
            val cached = RelayUpdateSnapshot(checkedAt, CheckUpdateResult(hasUpdate))
            assertFalse(RelayUpdateSchedule.shouldRefresh(cached, checkedAt + thirtyMinutes - 1, false, foreground = true))
            assertTrue(RelayUpdateSchedule.shouldRefresh(cached, checkedAt + thirtyMinutes, false, foreground = true))
            assertFalse(RelayUpdateSchedule.shouldRefresh(cached, checkedAt + thirtyMinutes, false))
            assertTrue(RelayUpdateSchedule.shouldRefresh(cached, checkedAt, true, foreground = true))
            val refreshed = cached.copy(checkedAt = checkedAt + thirtyMinutes)
            assertFalse(RelayUpdateSchedule.shouldRefresh(refreshed, refreshed.checkedAt, false, foreground = true))
        }
    }

    @Test
    fun unavailableSourceCannotBeCachedAsNoUpdate() {
        val failed: () -> Nothing = { throw IOException() }
        val installed = release("2.0.6")
        assertThrows(IOException::class.java) {
            UpdateCheckerManager.discoverRelease("2.0.6", listOf(abi), null, false,
                failed, { installed }, preview = true, installedCode = 4000830)
        }
        assertThrows(IOException::class.java) {
            UpdateCheckerManager.discoverRelease("2.0.6", listOf(abi), null, false,
                { listOf(installed) }, failed, preview = true, installedCode = 4000830)
        }
    }

    @Test
    fun failedCheckExpiresEarlyAndPreviousInstallationDoesNotBlockStartup() {
        val failed = RelayUpdateSnapshot(1000, CheckUpdateResult(false, error = "failed"))
        assertFalse(RelayUpdateSchedule.shouldRefresh(failed, 300_999, false))
        assertTrue(RelayUpdateSchedule.shouldRefresh(failed, 301_000, false))
        assertFalse(RelayUpdateSchedule.shouldRefresh(failed, 300_999, false, foreground = true))
        assertTrue(RelayUpdateSchedule.shouldRefresh(failed, 301_000, false, foreground = true))
        assertTrue(RelayUpdateSchedule.shouldRefresh(failed.copy(installedCode = 0), 1000, false))
    }

    @Test
    fun manualCheckWaitsForTheWorkerWithoutStartingASecondConcurrentCheck() = runBlocking {
        var locked = true
        var waits = 0
        var networkChecks = 0
        val check = {
            if (locked) null else ++networkChecks
        }
        assertNull(RelayUpdateSchedule.runCheckWhenAvailable(manual = false, wait = { waits++ }, check = check))
        assertEquals(0, waits)
        assertEquals(1, RelayUpdateSchedule.runCheckWhenAvailable(manual = true, wait = {
            waits++
            locked = false
        }, check = check))
        assertEquals(1, networkChecks)
    }

    @Test
    fun manualCheckStopsWaitingIfTheWorkerDoesNotReleaseTheLock() = runBlocking {
        var waits = 0
        assertNull(RelayUpdateSchedule.runCheckWhenAvailable(manual = true, wait = { waits++ }) { null as Int? })
        assertEquals(40, waits)
    }
}
