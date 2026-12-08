package com.v2ray.ang.vm

import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.main.component.vpnStatusLabel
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
    fun `indicator uses confirmed checks only for the matching VPN session`() {
        val session = com.v2ray.ang.dto.VpnSession("lte", 100L)
        val state = com.v2ray.ang.ui.mobile.main.MainUiState(
            isRunning = true, runningServerGuid = "lte", connectedAtElapsedMillis = 100L,
        )
        val update = SmartStatusUpdate(null, session, true)
        val verified = update.verificationFor(state.runningServerGuid, state.connectedAtElapsedMillis)
        val label = ::vpnStatusLabel
        assertEquals(R.string.relay_journal_verified, label(state, null, verified))
        assertEquals(R.string.relay_vpn_tunnel_running, label(state, null, update.verificationFor("lte", 200L)))
        assertNull(update.verificationFor("wifi", 100L))
        assertEquals(R.string.smart_recovering, label(state, com.v2ray.ang.ui.mobile.main.SmartPhase.Recovering, false))
        assertEquals(R.string.relay_journal_check_failed, label(state, com.v2ray.ang.ui.mobile.main.SmartPhase.Error, false))
        assertEquals(R.string.relay_vpn_tunnel_running, label(state, com.v2ray.ang.ui.mobile.main.SmartPhase.Error, null))
    }

    @Test
    fun `existing journal evidence distinguishes check outcomes and recovery`() {
        val switched = SmartJournalEntry(100L, SmartEvent.SwitchedMobile, to = "mobile", actual = "mobile")
        assertEquals(R.string.relay_journal_unverified, switched.checkStatusLabel())
        assertEquals(R.string.relay_journal_verified, switched.copy(verified = true).checkStatusLabel())
        assertEquals(R.string.relay_journal_verified, switched.copy(event = SmartEvent.Recovered).checkStatusLabel())
        assertEquals(R.string.relay_journal_check_failed,
            switched.copy(event = SmartEvent.RetryFailed, verified = false).checkStatusLabel())
        assertEquals(R.string.smart_recovering,
            switched.copy(event = SmartEvent.Reserve, reason = SmartProbe.Request).checkStatusLabel())
        assertNull(switched.copy(actual = "wifi").checkStatusLabel())
        assertNull(switched.copy(event = SmartEvent.Exhausted, failure = SmartJournalFailure.NoEligibleServer).checkStatusLabel())
    }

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
