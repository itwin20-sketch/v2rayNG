package com.v2ray.ang.handler

import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.vm.RelayDownload
import com.v2ray.ang.vm.RelayDownloadPhase
import com.v2ray.ang.vm.relayDownloadPhase
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RelayBannerTest {
    @Test
    fun dismissalAppliesOnlyToTheSameReleaseAndUnconfirmedOffersStayHidden() {
        val update = CheckUpdateResult(true, "1.9.9", size = 8_000_000)
        assertEquals(update, RelayUpdateSchedule.visibleBanner(update, null))
        assertNull(RelayUpdateSchedule.visibleBanner(update, "1.9.9"))
        val next = update.copy(latestVersion = "1.9.10")
        assertEquals(next, RelayUpdateSchedule.visibleBanner(next, "1.9.9"))
        assertNull(RelayUpdateSchedule.visibleBanner(next.copy(hasUpdate = false), null))
    }

    @Test
    fun downloadingFailureRetryAndCompletedFileDriveTheBanner() {
        val progress = RelayDownload(500_000, 8_000_000, version = "1.9.9")
        assertEquals(RelayDownloadPhase.Idle, relayDownloadPhase(null, "1.9.9"))
        assertEquals(RelayDownloadPhase.Idle, relayDownloadPhase(progress, "1.9.10"))
        assertEquals(RelayDownloadPhase.Downloading, relayDownloadPhase(progress, "1.9.9"))
        assertEquals(RelayDownloadPhase.Failed, relayDownloadPhase(progress.copy(error = "download"), "1.9.9"))
        assertEquals(RelayDownloadPhase.Downloading, relayDownloadPhase(progress.copy(loaded = 0), "1.9.9"))
        assertEquals(RelayDownloadPhase.Ready, relayDownloadPhase(progress.copy(file = File("fixture.apk")), "1.9.9"))
    }

    @Test
    fun samplesMonotonicTimeAndRequiresAKnownTotalForEta() {
        val rate = RelayDownloadRate()
        assertNull(rate.sample(0, 8_000_000, 100))
        assertNull(rate.sample(500_000, 8_000_000, 300))
        assertEquals(RelayDownloadEstimate(2_000_000.0, 4), rate.sample(1_000_000, 8_000_000, 600))
        assertEquals(RelayDownloadEstimate(2_000_000.0, null), rate.sample(2_000_000, -1, 1100))
        assertNull(rate.sample(8_000_000, 8_000_000, 2100)?.secondsLeft)
    }
}
