package com.v2ray.ang.service

import android.net.Network
import com.v2ray.ang.core.CoreTransition
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.ProfileRules
import com.v2ray.ang.ui.mobile.main.ProfileServer
import com.v2ray.ang.ui.mobile.main.SmartEvent
import com.v2ray.ang.ui.mobile.main.SmartPhase
import com.v2ray.ang.ui.mobile.main.SmartProbe
import com.v2ray.ang.vm.ProfileLink
import com.v2ray.ang.vm.SmartJournal
import com.v2ray.ang.vm.SmartJournalEntry
import com.v2ray.ang.vm.SmartJournalFailure
import com.v2ray.ang.vm.SmartSwitchAudit
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock

class SmartHandoverIntegrationTest {
    @Test
    fun `Always-on without lockdown switches both ways through assigned servers with split routes`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false, rejectMobilePrimary = true)
        rig.connect(ProfileNetwork.Wifi)
        rig.connect(ProfileNetwork.Mobile)
        rig.connect(ProfileNetwork.Wifi)
        assertEquals(listOf("mobile", "reserve", "wifi"), rig.started)
        assertEquals("wifi", rig.active)
        assertEquals(setOf("example.excluded"), rig.excludedApplications)
        assertEquals(2, rig.log.count { it.verified == true })
        val mobile = rig.log.first { it.event == SmartEvent.ReserveConnected }
        assertEquals("reserve", mobile.to)
        assertEquals("reserve", mobile.actual)
        assertEquals(SmartSwitchAudit(false, true, false, true), mobile.audit)
        assertEquals(mobile, SmartJournal.decodeEntry(SmartJournal.encodeEntry(mobile)))
    }

    @Test
    fun `protected mode waits for confirmed lockdown and then hands over both ways`() = runBlocking {
        val rig = Rig(lockdown = false, protected = true)
        rig.connect(ProfileNetwork.Wifi)
        rig.connect(ProfileNetwork.Mobile)
        val blocked = rig.log.last()
        assertTrue(rig.started.isEmpty())
        assertEquals("mobile", blocked.to)
        assertEquals("wifi", blocked.actual)
        assertEquals(SmartJournalFailure.Protection, blocked.failure)
        assertEquals(SmartSwitchAudit(true, true, false, false), blocked.audit)
        rig.protection = VpnProtection(true, true)
        rig.reevaluate()
        rig.connect(ProfileNetwork.Wifi)
        assertEquals(listOf("mobile", "wifi"), rig.started)
    }

    @Test
    fun `daemon refusal does not exhaust the candidate list on the same network revision`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false)
        rig.connect(ProfileNetwork.Wifi)
        rig.restarting = true
        rig.connect(ProfileNetwork.Mobile)
        assertTrue(rig.started.isEmpty())
        assertEquals(SmartJournalFailure.ManualRestart, rig.log.last().failure)
        assertFalse(requireNotNull(rig.log.last().audit?.allowed))
        rig.restarting = false
        rig.reevaluate()
        assertEquals(listOf("mobile"), rig.started)
    }

    @Test
    fun `pause during native shutdown prevents the queued server from starting`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false)
        rig.connect(ProfileNetwork.Wifi)
        rig.pauseDuringShutdown = true
        rig.connect(ProfileNetwork.Mobile)
        assertTrue(rig.started.isEmpty())
        assertEquals(SmartJournalFailure.Paused, rig.log.last().failure)
    }

    private class Rig(lockdown: Boolean, protected: Boolean, rejectMobilePrimary: Boolean = false) {
        private val monitor = PhysicalUpstreams<Network, Unit>()
        private val wifi = mock(Network::class.java)
        private val mobile = mock(Network::class.java)
        private val transition = CoreTransition()
        private val settings = ConnectionProfilesStorage.decode(
            """{"version":1,"requireLockdown":$protected,"wifi":{"primary":"wifi"},"mobile":{"primary":"mobile","reserves":["reserve"]}}"""
        )
        private val profiles = mapOf(
            "wifi" to ProfileServer("wifi", "Wi-Fi", "SE", subscriptionId = "first"),
            "mobile" to ProfileServer("mobile", "Mobile", "SE", subscriptionId = "second"),
            "reserve" to ProfileServer("reserve", "Reserve", "DE", subscriptionId = "third"),
        )
        // Android/native doubles. The actual service transaction receives the existing tunnel.
        val excludedApplications = setOf("example.excluded")
        private val tunnel = Any()
        private var revision = 0L
        private lateinit var link: ProfileLink
        var restarting = false
        var pauseDuringShutdown = false
        private var paused = false
        private var running = true
        private var nativeProfile = "wifi"
        var protection = VpnProtection(true, lockdown)
        var active = "wifi"
        val started = mutableListOf<String>()
        val log = mutableListOf<SmartJournalEntry>()
        private var clock = 0L
        private val platform = object : SmartConnectPlatform {
            override fun settings() = settings
            override suspend fun servers(rules: ProfileRules) = profiles
            override fun stopToken() = "stop-token"
            override fun held() = false
            override fun paused() = paused
            override fun powerSave() = false
            override fun elapsed() = clock
            override suspend fun wait(millis: Long) { clock += millis }
            override fun pinCountry(profile: ProfileMode, rules: ProfileRules, country: String) = false
            override suspend fun record(entry: SmartJournalEntry) { log += entry }
            override fun publish(phase: SmartPhase?) = Unit
            override fun notify(event: SmartEvent) = Unit
            override fun trace(message: String) = Unit
        }
        private val engine = SmartConnectEngine(platform, false, { active }, { running }, { protection },
            plainHandover = { _, _ -> error("Different assigned servers must use the in-place switch") },
            switch = { target, observed, protectedMode, current ->
                transition.handover(
                    blocked = {
                        smartSwitchBlock(false, paused, protectedMode, protection,
                            current() && isCurrentHandover(observed.upstreamRevision, revision, monitor.selected == observed.physicalNetwork),
                            restarting = restarting)
                    },
                    tunnel = { tunnel },
                    stopOldCore = {
                        running = false
                        if (pauseDuringShutdown) paused = true
                    },
                    launch = { originalTunnel, canStart ->
                        assertTrue(originalTunnel === tunnel)
                        assertEquals(setOf("example.excluded"), excludedApplications)
                        canStart().also { permitted ->
                            if (permitted) {
                                started += target
                                nativeProfile = target
                                running = true
                            }
                        }
                    },
                    commit = { active = nativeProfile },
                    finish = {},
                )
            },
            health = { if (rejectMobilePrimary && active == "mobile") SmartProbe.Server else SmartProbe.Healthy },
        )

        suspend fun connect(network: ProfileNetwork) {
            val current = if (network == ProfileNetwork.Wifi) wifi else mobile
            if (network == ProfileNetwork.Mobile) monitor.remove(wifi)
            monitor.update(current, PhysicalCandidate(network, false, Unit))
            link = ProfileLink(network, ++revision, physicalNetwork = monitor.selected, upstreamRevision = revision)
            reevaluate()
        }

        suspend fun reevaluate() = engine.evaluate(link) { link.upstreamRevision == revision }
    }
}
