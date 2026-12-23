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
        assertEquals(SmartSwitchAudit(false, true, false, true, false), mobile.audit)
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
        assertEquals(SmartSwitchAudit(true, true, false, false, true), blocked.audit)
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

    @Test
    fun `saving normal mode while VPN is active acknowledges and re-evaluates the same network`() = runBlocking {
        val rig = Rig(lockdown = false, protected = true)
        rig.connect(ProfileNetwork.Wifi)
        rig.connect(ProfileNetwork.Mobile)
        assertEquals(SmartJournalFailure.Protection, rig.log.last().failure)

        assertTrue(rig.saveProtection(false))
        val received = rig.log.last()
        assertEquals(SmartEvent.SettingsReceived, received.event)
        assertEquals(SmartSwitchAudit(true, true, false, null, false), received.audit)
        rig.reevaluate()
        assertEquals(listOf("mobile"), rig.started)
        assertEquals(SmartSwitchAudit(false, true, false, true, false), rig.log.last().audit)

        rig.connect(ProfileNetwork.Wifi)
        assertEquals(listOf("mobile", "wifi"), rig.started)
        assertFalse(ConnectionProfilesStorage.decode(rig.savedProfiles).requireLockdown)
    }

    @Test
    fun `an older editor cannot overwrite the mode and OTA keeps the stored preferences`() = runBlocking {
        val rig = Rig(lockdown = false, protected = true)
        rig.connect(ProfileNetwork.Wifi)
        val olderDraft = ConnectionProfilesStorage.decode(rig.savedProfiles)
        assertTrue(rig.saveProtection(false))
        val newValue = olderDraft.applyEditor(olderDraft,
            ConnectionProfilesStorage.decode(rig.savedProfiles), protectionChoice = null)
        assertFalse(newValue.requireLockdown)
        assertEquals("wifi", newValue.wifi.primary)
        assertEquals("mobile", newValue.mobile.primary)
        assertEquals(listOf("reserve"), newValue.mobile.reserves)
        val reopened = Rig(lockdown = false, protected = true, persisted = rig.savedProfiles)
        reopened.connect(ProfileNetwork.Wifi)
        reopened.connect(ProfileNetwork.Mobile)
        assertEquals(listOf("mobile"), reopened.started)
        assertFalse(ConnectionProfilesStorage.decode("""{"version":1}""").requireLockdown)
    }

    @Test
    fun `saving protected mode before broadcast blocks a queued normal command`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false)
        rig.connect(ProfileNetwork.Wifi)
        rig.protectDuringShutdown = true
        rig.connect(ProfileNetwork.Mobile)
        assertTrue(rig.started.isEmpty())
        assertEquals(SmartJournalFailure.SettingsChanged, rig.log.last().failure)
        assertEquals(SmartSwitchAudit(false, true, false, false, true), rig.log.last().audit)
    }

    @Test
    fun `manual disconnect still prevents automatic switching in ordinary mode`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false)
        rig.connect(ProfileNetwork.Wifi)
        rig.held = true
        rig.connect(ProfileNetwork.Mobile)
        assertTrue(rig.started.isEmpty())
        assertEquals(SmartJournalFailure.ManualStop, rig.log.last().failure)
    }

    @Test
    fun `degrading wifi uses two checks and the assigned LTE profile then returns to stable wifi`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false)
        rig.connect(ProfileNetwork.Wifi)
        rig.observeWeakWifi(SmartProbe.Dns, SmartProbe.Healthy)
        assertTrue(rig.started.isEmpty())
        assertEquals(ProfileNetwork.Wifi, rig.network)
        rig.observeWeakWifi(SmartProbe.Dns, SmartProbe.Request)
        assertTrue(rig.started.isEmpty())
        rig.observeWeakWifi(SmartProbe.Request, SmartProbe.Request)
        rig.reevaluate()
        assertEquals(listOf("mobile"), rig.started)
        assertEquals("mobile", rig.active)
        rig.restoreWifi()
        rig.reevaluate()
        assertEquals(listOf("mobile", "wifi"), rig.started)
    }

    @Test
    fun `unvalidated LTE can use a healthy reserve after a confirmed primary outage`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false, rejectMobilePrimary = true, persisted = auditProfiles)
        rig.connect(ProfileNetwork.Wifi)
        rig.connect(ProfileNetwork.Mobile)
        assertEquals(listOf("mobile", "reserve"), rig.started)
        assertEquals(true, rig.log.last { it.event == SmartEvent.ReserveConnected }.verified)
        assertFalse(requireNotNull(rig.log.last { it.event == SmartEvent.ReserveConnected }.validated))
    }

    @Test
    fun `unverified primary stops the same handover before all known healthy reserves`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false, unknownMobilePrimary = true, persisted = auditProfiles)
        rig.connect(ProfileNetwork.Wifi)
        rig.connect(ProfileNetwork.Mobile)
        assertEquals(listOf("mobile"), rig.started)
        val result = rig.log.last { it.event == SmartEvent.StartedUnverified }
        org.junit.jupiter.api.Assertions.assertNull(result.verified)
        assertEquals(SmartJournalFailure.ProbeInconclusive, result.failure)
    }

    @Test
    fun `explicit nine attempts include eight reserves while the default is three`() {
        val candidates = (0..8).map(Int::toString)
        val options = com.v2ray.ang.ui.mobile.main.SmartOptions()
        val plan = SmartSwitchPlan(candidates, options.copy(maxAttempts = 9).normalized().maxAttempts)
        assertEquals(candidates, generateSequence { plan.next() }.toList())
        assertEquals(3, options.normalized().maxAttempts)
    }

    private val auditProfiles = """{"version":1,"wifi":{"primary":"wifi"},"mobile":{"primary":"mobile","reserves":["reserve","reserve2","reserve3","reserve4"]}}"""

    @Test
    fun `restored draft cannot write LTE without an explicit mode choice`() {
        val mobile = ConnectionProfilesStorage.decode("""{"version":1,"mode":"Mobile"}""")
        val auto = ConnectionProfilesStorage.decode("""{"version":1,"mode":"Auto"}""")
        assertEquals(ProfileMode.Auto, mobile.applyEditor(auto, auto, null).mode)
        assertEquals(ProfileMode.Mobile, mobile.applyEditor(auto, auto, null, ProfileMode.Mobile).mode)
    }

    @Test
    fun `Wi-Fi callback revision alone does not reconnect the active Wi-Fi server`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false)
        rig.connect(ProfileNetwork.Wifi)
        rig.repeatValidatedWifiWithNewRevision()
        assertTrue(rig.started.isEmpty())
        assertEquals("wifi", rig.active)
        assertFalse(rig.log.any { it.event == SmartEvent.Handover && it.previousNetwork == ProfileNetwork.Wifi })
    }

    @Test
    fun `missing assigned LTE primary is skipped in favor of a live reserve`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false,
            persisted = """{"version":1,"wifi":{"primary":"wifi"},"mobile":{"primary":"deleted","reserves":["reserve"]}}""")
        rig.connect(ProfileNetwork.Wifi)
        rig.connect(ProfileNetwork.Mobile)
        assertEquals(listOf("reserve"), rig.started)
        assertEquals("reserve", rig.active)
    }

    @Test
    fun `Auto returns to the same or another stable Wifi through the native transaction`() = runBlocking {
        for (different in listOf(false, true)) {
            val rig = Rig(lockdown = false, protected = false, persisted = returnSettings("Auto"))
            rig.startWithValidatedWifi()
            rig.loseWifi()
            assertEquals(ProfileNetwork.Mobile, rig.network)
            assertEquals("mobile", rig.active)
            rig.announceReturningWifi(different)
            assertEquals(PhysicalChoice.StabilizingWifi, rig.choice)
            rig.advanceReturn(11_999L)
            assertEquals("mobile", rig.active)
            rig.advanceReturn(1L)
            assertEquals(ProfileNetwork.Wifi, rig.network)
            assertEquals(listOf("mobile", "wifi"), rig.started)
            assertEquals("wifi", rig.active)
            val event = rig.log.last { it.event == SmartEvent.SwitchedWifi }
            assertEquals(ProfileMode.Auto, event.mode)
            assertEquals(ProfileMode.Wifi, event.profile)
            assertEquals("wifi", event.actual)
        }
    }

    @Test
    fun `persistent LTE mode retains LTE server on restored physical Wifi`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false, persisted = returnSettings("Mobile"))
        rig.startWithValidatedWifi()
        rig.loseWifi()
        rig.announceReturningWifi(different = true)
        rig.advanceReturn(12_000L)
        assertEquals(ProfileNetwork.Wifi, rig.network)
        assertEquals("mobile", rig.active)
        assertEquals(listOf("mobile"), rig.started)
        val event = rig.log.last { it.event == SmartEvent.Handover }
        assertEquals(ProfileMode.Mobile, event.mode)
        assertEquals(ProfileMode.Mobile, event.profile)
        assertEquals(ProfileNetwork.Wifi, event.network)
    }

    @Test
    fun `rejected and losing Wi-Fi recovers with either Android callback order`() = runBlocking {
        for (hintFirst in listOf(false, true)) {
            val rig = Rig(lockdown = false, protected = false, persisted = returnSettings("Auto"))
            rig.startWithValidatedWifi()
            rig.reportLosingWifiWithoutNetworkLoss()
            assertEquals(ProfileNetwork.Mobile, rig.network)
            assertEquals("mobile", rig.active)
            rig.announceReturningWifi(different = false, suspended = true)
            assertEquals(PhysicalChoice.WifiSuspended, rig.choice)
            org.junit.jupiter.api.Assertions.assertNull(rig.returnDeadline)
            if (hintFirst) rig.reportPhysicalDefaultWifi()
            rig.announceReturningWifi(different = false)
            if (!hintFirst) {
                assertEquals(PhysicalChoice.WifiRejected, rig.choice)
                org.junit.jupiter.api.Assertions.assertNull(rig.returnDeadline)
                rig.reportPhysicalDefaultWifi()
            }
            assertEquals(PhysicalChoice.StabilizingWifi, rig.choice)
            val deadline = rig.returnDeadline
            rig.advanceReturn(11_999L)
            rig.reportPhysicalDefaultWifi()
            assertEquals(deadline, rig.returnDeadline)
            assertEquals("mobile", rig.active)
            rig.advanceReturn(1L)
            assertEquals(ProfileNetwork.Wifi, rig.network)
            assertEquals(listOf("mobile", "wifi"), rig.started)
            assertEquals("wifi", rig.active)
            assertEquals(ProfileMode.Auto, ConnectionProfilesStorage.decode(rig.savedProfiles).mode)
        }
    }

    private fun returnSettings(mode: String) =
        """{"version":1,"mode":"$mode","wifi":{"primary":"wifi","autoConnect":true,"smart":{"enabled":true}},"mobile":{"primary":"mobile","autoConnect":true,"smart":{"enabled":true}}}"""

    @Test
    fun `an older mode acknowledgement is refused and reads the saved profile`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false, persisted = returnSettings("Auto"))
        rig.startWithValidatedWifi()
        assertFalse(rig.acknowledgeMode(ProfileMode.Mobile))
        assertEquals(SmartJournalFailure.SettingsChanged, rig.log.last().failure)
        assertEquals(ProfileMode.Auto, rig.log.last().mode)
    }

    @Test
    fun `queued LTE launch is cancelled when the saved mode changes before startup`() = runBlocking {
        val rig = Rig(lockdown = false, protected = false)
        rig.connect(ProfileNetwork.Wifi)
        rig.modeDuringShutdown = ProfileMode.Wifi
        rig.connect(ProfileNetwork.Mobile)
        assertTrue(rig.started.isEmpty())
        assertEquals(SmartJournalFailure.SettingsChanged, rig.log.last().failure)
    }

    @Test
    fun `automatic failover refreshes once before limiting attempts on either network`() = runBlocking {
        for (network in listOf(ProfileNetwork.Mobile, ProfileNetwork.Wifi)) {
            val primary = network.name.lowercase()
            val rig = Rig(false, false, persisted = """{"version":1,"$primary":{"primary":"$primary","autoSelect":true,
                "reserves":["reserve","reserve2","reserve3"],"smart":{"attempts":2}}}""")
            rig.active = "other"
            rig.failures(primary)
            rig.connect(network)
            assertEquals(listOf(primary, "reserve3"), rig.started)
            assertEquals(listOf(network), rig.refreshes)
        }
    }

    @Test
    fun `second rejection advances once and new revision cancels pending probes`() = runBlocking {
        val settings = """{"version":1,"mobile":{"primary":"mobile","autoSelect":true,
            "reserves":["reserve","reserve2","reserve3"],"smart":{"attempts":3}}}"""
        val rig = Rig(false, false, persisted = settings)
        rig.failures("mobile", "reserve3")
        rig.connect(ProfileNetwork.Mobile)
        assertEquals(listOf("mobile", "reserve3", "reserve2"), rig.started)
        assertEquals(1, rig.refreshes.size)
        val changed = Rig(false, false, persisted = settings)
        changed.failures("mobile")
        changed.changeDuringRefresh = true
        changed.connect(ProfileNetwork.Mobile)
        assertEquals(listOf("mobile"), changed.started)
        val exhausted = Rig(false, false, persisted = settings)
        exhausted.failures("mobile", "reserve3", "reserve2")
        exhausted.connect(ProfileNetwork.Mobile)
        exhausted.reevaluate()
        assertEquals(3, exhausted.started.size)
    }

    @Test
    fun `exhaustion recovers on the same upstream or cancels before another attempt`() = runBlocking {
        val settings = """{"version":1,"mobile":{"primary":"mobile","reserves":["reserve"],
            "smart":{"enabled":true,"attempts":2}}}"""
        for (cancel in listOf(false, true)) {
            val rig = Rig(false, false, persisted = settings)
            rig.failures("mobile", "reserve")
            rig.onBackoff = {
                if (cancel) rig.held = true
                else rig.restoreServer("mobile")
            }
            rig.connect(ProfileNetwork.Mobile)
            assertEquals(if (cancel) listOf("mobile", "reserve") else listOf("mobile", "reserve", "mobile"), rig.started)
        }
    }

    @Test
    fun `exhausted recovery waits increase to a fifteen minute cap`() {
        assertEquals(listOf(120_000L, 240_000L, 480_000L, 900_000L, 900_000L),
            (0..4).map(::exhaustedRecoveryDelay))
    }

    @Test
    fun `running tunnel with repeated HTTPS failure restores using current profile`() = runBlocking {
        val rig = Rig(false, false, persisted = """{"version":1,"wifi":{"primary":"wifi","autoSelect":true,
            "reserves":["reserve","reserve2","reserve3"],"smart":{"enabled":true,"attempts":2}}}""")
        rig.failures("wifi")
        rig.connect(ProfileNetwork.Wifi)
        rig.runRecovery()
        assertEquals(listOf("wifi", "reserve3"), rig.started)
    }

    private class Rig(
        lockdown: Boolean, protected: Boolean, rejectMobilePrimary: Boolean = false, persisted: String? = null, unknownMobilePrimary: Boolean = false,
    ) {
        private val monitor = PhysicalUpstreams<Network, Unit> { clock }
        private val wifi = mock(Network::class.java)
        private val mobile = mock(Network::class.java)
        private val secondWifi = mock(Network::class.java)
        val choice get() = monitor.choice
        val returnDeadline get() = monitor.reconsiderAt
        private var boundAuditWait = false
        private val transition = CoreTransition()
        var savedProfiles = persisted
            ?: """{"version":1,"requireLockdown":$protected,"wifi":{"primary":"wifi"},"mobile":{"primary":"mobile","reserves":["reserve"]}}"""
            private set
        private var settingsRevision = 0
        private val profiles = mapOf(
            "wifi" to ProfileServer("wifi", "Wi-Fi", "SE", subscriptionId = "first"),
            "mobile" to ProfileServer("mobile", "Mobile", "SE", subscriptionId = "second"),
            "reserve" to ProfileServer("reserve", "Reserve", "DE", subscriptionId = "third"),
            "reserve2" to ProfileServer("reserve2", "Reserve 2", "DE"),
            "reserve3" to ProfileServer("reserve3", "Reserve 3", "DE"),
            "reserve4" to ProfileServer("reserve4", "Reserve 4", "DE"),
        )
        // Android/native doubles. The actual service transaction receives the existing tunnel.
        val excludedApplications = setOf("example.excluded")
        private val tunnel = Any()
        private var revision = 0L
        private lateinit var link: ProfileLink
        val network get() = link.network
        val refreshes = mutableListOf<ProfileNetwork>()
        private val failed = mutableSetOf<String>()
        fun failures(vararg ids: String) { failed.addAll(ids) }
        fun restoreServer(id: String) { failed.remove(id) }
        var onBackoff: () -> Unit = {}
        var changeDuringRefresh = false
        private var recovery = false
        suspend fun runRecovery() {
            recovery = true
            // Keep this upstream unvalidated, as Android can with a VPN running.
            reevaluate()
        }
        private val scripted = ArrayDeque<SmartProbe>()
        private var boundedWifiProbe = false
        private var waits = 0
        private var totalWaits = 0
        var restarting = false
        var protectDuringShutdown = false
        var modeDuringShutdown: ProfileMode? = null
        var held = false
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
            override fun settings() = ConnectionProfilesStorage.decode(savedProfiles)
            override suspend fun servers(rules: ProfileRules) = profiles
            override fun stopToken() = "stop-token"
            override fun held() = held
            override fun paused() = paused
            override fun powerSave() = false
            override fun elapsed() = clock
            override suspend fun wait(millis: Long) { if (millis >= 120_000L) onBackoff(); totalWaits++; if (!boundAuditWait) clock += millis; if (boundedWifiProbe || boundAuditWait || recovery) waits++ }
            override fun pinCountry(profile: ProfileMode, rules: ProfileRules, country: String) = false
            override suspend fun record(entry: SmartJournalEntry) { log += entry }
            override fun publish(phase: SmartPhase?, verified: Boolean?) = Unit
            override fun notify(event: SmartEvent) = Unit
            override fun trace(message: String) = Unit
        }
        private val engine = SmartConnectEngine(platform, false, { active }, { running }, { protection },
            plainHandover = { _, _ -> if (!boundAuditWait) error("Unexpected plain handover") else true },
            switch = { target, observed, protectedMode, expectedMode, current ->
                transition.handover(
                    blocked = {
                        smartSwitchBlock(held, paused, protectedMode, protection,
                            current() && isCurrentHandover(observed.upstreamRevision, revision, monitor.selected == observed.physicalNetwork),
                            restarting = restarting, savedProtectionMode = platform.settings().requireLockdown,
                            expectedMode = expectedMode, savedMode = platform.settings().mode)
                    },
                    tunnel = { tunnel },
                    stopOldCore = {
                        running = false
                        if (pauseDuringShutdown) paused = true
                        if (protectDuringShutdown) persistProtection(true)
                        modeDuringShutdown?.let {
                            savedProfiles = ConnectionProfilesStorage.encode(platform.settings().copy(mode = it))
                        }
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
            probeReserves = { ids, observed, _ ->
                assertEquals(listOf("reserve", "reserve2", "reserve3"), ids)
                refreshes += observed.network
                if (changeDuringRefresh) revision++
                mapOf("reserve" to 180L, "reserve2" to 65L, "reserve3" to 20L)
            },
            health = { if (active in failed) SmartProbe.Request else scripted.removeFirstOrNull()
                ?: if (unknownMobilePrimary && active == "mobile") null
                else if (rejectMobilePrimary && active == "mobile") SmartProbe.Server else SmartProbe.Healthy },
            confirmWifiFailure = { observed ->
                val wifiNetwork = requireNotNull(observed.physicalNetwork)
                monitor.confirmWifiFailure(wifiNetwork).also { switched ->
                    if (switched) publishLink()
                }
            },
            confirmWifiHealth = { observed -> observed.physicalNetwork?.let(monitor::confirmWifiHealth) },
        )

        suspend fun connect(network: ProfileNetwork) {
            val current = if (network == ProfileNetwork.Wifi) wifi else mobile
            monitor.remove(if (network == ProfileNetwork.Mobile) wifi else mobile)
            monitor.update(current, PhysicalCandidate(network, false, Unit))
            publishLink()
            reevaluate()
        }

        suspend fun repeatValidatedWifiWithNewRevision() {
            revision++
            link = link.copy(validated = true, upstreamRevision = revision)
            reevaluate()
        }

        suspend fun startWithValidatedWifi() {
            monitor.update(wifi, PhysicalCandidate(ProfileNetwork.Wifi, true, Unit, -62))
            monitor.update(mobile, PhysicalCandidate(ProfileNetwork.Mobile, true, Unit))
            publishLink()
            auditEvaluate()
        }

        suspend fun loseWifi() {
            monitor.remove(wifi)
            publishLink()
            auditEvaluate()
        }

        suspend fun announceReturningWifi(different: Boolean, suspended: Boolean = false) {
            monitor.update(if (different) secondWifi else wifi, PhysicalCandidate(ProfileNetwork.Wifi, true, Unit, -62, suspended = suspended))
            publishLink()
            auditEvaluate()
        }

        suspend fun reportLosingWifiWithoutNetworkLoss() {
            monitor.losing(wifi)
            publishLink(wifiSuspect = monitor.wifiSuspect)
            scripted.addAll(listOf(SmartProbe.Request, SmartProbe.Request))
            boundedWifiProbe = true
            waits = 0
            reevaluate()
            boundedWifiProbe = false
            auditEvaluate()
        }

        fun reportPhysicalDefaultWifi() {
            monitor.defaultWifiRecovered(wifi)
            publishLink()
        }

        suspend fun advanceReturn(ms: Long) {
            clock += ms
            monitor.reconsider()
            publishLink()
            auditEvaluate()
        }

        private suspend fun auditEvaluate() {
            boundAuditWait = true
            waits = 0
            try {
                reevaluate()
            } finally {
                boundAuditWait = false
            }
        }

        private fun publishLink(wifiSuspect: Boolean = false) {
            val candidate = requireNotNull(monitor.current)
            val selected = requireNotNull(monitor.selected)
            if (!::link.isInitialized || link.physicalNetwork != selected) revision++
            link = ProfileLink(candidate.network, selected.hashCode().toLong(), validated = candidate.validated,
                physicalNetwork = selected, upstreamRevision = revision, wifiSuspect = wifiSuspect)
        }

        suspend fun observeWeakWifi(vararg results: SmartProbe) {
            monitor.update(mobile, PhysicalCandidate(ProfileNetwork.Mobile, true, Unit))
            monitor.update(wifi, PhysicalCandidate(ProfileNetwork.Wifi, true, Unit, -84))
            publishLink(wifiSuspect = monitor.wifiSuspect)
            scripted.addAll(results)
            boundedWifiProbe = true
            waits = 0
            reevaluate()
            boundedWifiProbe = false
        }

        fun restoreWifi() {
            monitor.update(wifi, PhysicalCandidate(ProfileNetwork.Wifi, true, Unit, -60))
            clock += 12_000L
            monitor.reconsider()
            publishLink()
        }

        private fun persistProtection(choice: Boolean) {
            val current = platform.settings()
            savedProfiles = ConnectionProfilesStorage.encode(current.applyEditor(current, current, choice))
        }

        suspend fun acknowledgeMode(mode: ProfileMode): Boolean =
            engine.settingsSaved(platform.settings().requireLockdown, link, mode) { true }

        suspend fun saveProtection(choice: Boolean): Boolean {
            persistProtection(choice)
            return engine.settingsSaved(choice, link) {
                settingsRevision++
                true
            }
        }

        suspend fun reevaluate() {
            totalWaits = 0
            val savedRevision = settingsRevision
            val observed = link
            engine.evaluate(observed) { totalWaits < 12 && (!recovery || waits < 6) && observed.upstreamRevision == revision && savedRevision == settingsRevision && (!boundedWifiProbe || waits < 2) && (!boundAuditWait || waits < 1) }
        }
    }
}
