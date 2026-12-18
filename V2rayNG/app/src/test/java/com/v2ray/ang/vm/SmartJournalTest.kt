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
    fun `journal distinguishes fast local proxy outcomes from complete switch duration`() {
        val local = com.v2ray.ang.handler.smartProxyProbeStage(null)
        assertEquals(SmartProbeStage.LocalProxy, local)
        assertEquals(SmartProbeStage.ProxyAuthentication, com.v2ray.ang.handler.smartProxyProbeStage(407))
        assertEquals(SmartProbeStage.ProxyRejected, com.v2ray.ang.handler.smartProxyProbeStage(502))
        val row = SmartJournalEntry(100L, SmartEvent.RetryFailed, mode = ProfileMode.Mobile,
            durationMs = 2201L, previousMode = ProfileMode.Auto,
            firstDiagnostic = SmartProbeDiagnostic(local, 43L),
            secondDiagnostic = SmartProbeDiagnostic(SmartProbeStage.Tls, 201L))
        assertEquals(row, SmartJournal.decodeEntry(SmartJournal.encodeEntry(row)))
        assertNull(SmartJournal.decodeEntry("123|Attempt")?.firstDiagnostic)
    }

    @Test
    fun `periods follow the device local date at midnight and the week boundary`() {
        val zone = java.time.ZoneId.of("Europe/Paris")
        val today = java.time.LocalDate.of(2026, 12, 11)
        val midnight = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val newest = SmartJournalEntry(midnight, SmartEvent.SettingsApplied)
        val yesterday = SmartJournalEntry(midnight - 1, SmartEvent.SwitchedWifi)
        val weekStart = SmartJournalEntry(today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli(), SmartEvent.Reserve)
        val older = SmartJournalEntry(weekStart.time - 1, SmartEvent.RetryFailed)
        val entries = listOf(newest, yesterday, weekStart, older)
        fun select(period: JournalPeriod, day: java.time.LocalDate? = null) =
            selectJournalPeriod(entries, period, today, day, zone)
        assertEquals(listOf(newest), select(JournalPeriod.Today))
        assertEquals(listOf(yesterday), select(JournalPeriod.Yesterday))
        assertEquals(listOf(weekStart), select(JournalPeriod.Date, today.minusDays(6)))
        assertEquals(entries.take(3), select(JournalPeriod.Week))
        assertEquals(entries, select(JournalPeriod.All))
        assertEquals(listOf(newest), entries.filter(JournalFilter.Settings::accepts))
        assertEquals(listOf(older), entries.filter(JournalFilter.Errors::accepts))
        assertEquals(listOf(weekStart), entries.filter(JournalFilter.Reserves::accepts))
        assertEquals(listOf(yesterday), entries.filter(JournalFilter.Networks::accepts))
        assertEquals(listOf(newest), selectJournalPeriod(
            entries, JournalPeriod.Yesterday, today.plusDays(1), null, zone,
        ))
        assertEquals(emptyList<SmartJournalEntry>(), selectJournalPeriod(
            entries, JournalPeriod.Today, today, null, java.time.ZoneOffset.UTC,
        ))
    }

    @Test
    fun `serialized legacy rows survive reopening and full period export ignores viewport and filter`() {
        val now = 1_800_000_000_000
        val rawLegacy = "${now - 1000}|SwitchedWifi||legacy-private-guid"
        val expired = "${now - 15L * 24 * 60 * 60 * 1000}|Attempt"
        val entries = List(SmartJournal.MAX_ENTRIES - 1) { index ->
            SmartJournalEntry(now - index, SmartEvent.NetworkChoice, actual = "private-guid",
                networkChoice = com.v2ray.ang.service.PhysicalChoice.WifiRejected)
        }
        val raw = entries.joinToString("\n", transform = SmartJournal::encodeEntry) + "\n$expired\n$rawLegacy"
        val decoded = SmartJournal.decodeStored(raw, now)
        assertEquals(SmartJournal.MAX_ENTRIES, decoded.size)
        assertEquals("legacy-private-guid", decoded.last().from)
        assertEquals(decoded, SmartJournal.decodeStored(raw, now + 1000))
        assertEquals(1, SmartJournal.decodeStored(raw, now, limit = 1).size)
        val zone = java.time.ZoneOffset.UTC
        val chosen = selectJournalPeriod(decoded, JournalPeriod.All,
            java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), null, zone)
        val text = journalText("RELAY 2.0.4", chosen, zone, java.time.LocalDate::toString) { "row ${it.time}" }
        assertEquals(SmartJournal.MAX_ENTRIES, text.lineSequence().count { it.startsWith("row ") })
        assertFalse(text.contains("private-guid"))
        assertEquals(SmartJournal.MAX_ENTRIES, SmartJournal.decodeStored(raw + "\n$rawLegacy", now).size)
    }

    @Test
    fun `indicator uses confirmed checks only for the matching VPN session`() {
        val session = com.v2ray.ang.dto.VpnSession("lte", 100L)
        val state = com.v2ray.ang.ui.mobile.main.MainUiState(
            isRunning = true, runningServerGuid = "lte", connectedAtElapsedMillis = 100L,
        )
        val update = SmartStatusUpdate(null, session, true)
        val verified = update.verificationFor(state.runningServerGuid, state.connectedAtElapsedMillis)
        val label = ::vpnStatusLabel
        assertEquals(R.string.relay_vpn_confirmed_connected, label(state, null, verified))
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
