package com.v2ray.ang.vm

import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.SmartEvent
import com.v2ray.ang.ui.mobile.main.SmartProbe
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SmartJournalTest {
    @Test
    fun `physical selection reasons survive journal storage`() {
        val choice = SmartJournalEntry(100L, SmartEvent.NetworkChoice,
            network = ProfileNetwork.Mobile, previousNetwork = ProfileNetwork.Wifi,
            observedNetwork = ProfileNetwork.Wifi,
            networkChoice = com.v2ray.ang.service.PhysicalChoice.ConfirmedWifiFailure)
        assertEquals(choice, SmartJournal.decodeEntry(SmartJournal.encodeEntry(choice)))
    }

    @Test
    fun `network and timed outcomes survive a round trip`() {
        val event = SmartJournalEntry(100L, SmartEvent.NetworkLost,
            network = ProfileNetwork.Mobile, mode = ProfileMode.Auto,
            previousNetwork = ProfileNetwork.Wifi, observedNetwork = ProfileNetwork.Wifi, validated = false)
        val attempt = SmartJournalEntry(200L, SmartEvent.RetryFailed, SmartProbe.Server,
            from = "previous", to = "target", actual = "loaded", network = ProfileNetwork.Mobile,
            profile = ProfileMode.Mobile, mode = ProfileMode.Auto, verified = false,
            failure = SmartJournalFailure.Server, previousNetwork = ProfileNetwork.Wifi,
            validated = false, durationMs = 2500L)
        for (entry in listOf(event, attempt)) {
            assertEquals(entry, SmartJournal.decodeEntry(SmartJournal.encodeEntry(entry)))
        }
    }

    @Test
    fun `the 1_8_3 format remains readable without inventing validation or duration`() {
        val entry = requireNotNull(SmartJournal.decodeEntry(
            "123|RetryFailed|Dns|previous|target|Mobile|Mobile|Auto|target|false|Dns"))
        assertEquals(ProfileNetwork.Mobile, entry.network)
        assertEquals("target", entry.actual)
        assertFalse(requireNotNull(entry.verified))
        assertNull(entry.previousNetwork)
        assertNull(entry.validated)
        assertNull(entry.durationMs)
    }
}
