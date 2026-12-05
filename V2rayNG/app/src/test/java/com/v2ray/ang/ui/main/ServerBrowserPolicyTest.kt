package com.v2ray.ang.ui.main

import com.v2ray.ang.handler.CatalogRefreshEvent
import com.v2ray.ang.handler.CatalogRefreshPhase
import com.v2ray.ang.ui.mobile.main.CatalogDiagnosticStorage
import com.v2ray.ang.dto.PingVerificationIssue
import com.v2ray.ang.dto.RealPingResult
import com.v2ray.ang.ui.mobile.main.CatalogDiagnosticCounts
import com.v2ray.ang.ui.mobile.main.CatalogDiagnosticProtocol
import com.v2ray.ang.ui.mobile.main.CatalogDiagnosticRow
import com.v2ray.ang.ui.mobile.main.CatalogDiagnosticScope
import com.v2ray.ang.ui.mobile.main.CatalogDiagnostics
import com.v2ray.ang.ui.mobile.main.CatalogExclusion
import org.junit.jupiter.api.Assertions.assertFalse
import com.v2ray.ang.dto.PingFailure
import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.PingMethod
import com.v2ray.ang.ui.mobile.main.CatalogPingStatus
import com.v2ray.ang.ui.mobile.main.canHideServer
import com.v2ray.ang.ui.mobile.main.catalogPingStatus
import com.v2ray.ang.ui.mobile.main.CatalogNetwork
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.ProfileRules
import com.v2ray.ang.ui.mobile.main.catalogMode
import com.v2ray.ang.ui.mobile.main.catalogNetworkLabel
import com.v2ray.ang.ui.mobile.main.filterCatalogNetwork
import com.v2ray.ang.ui.mobile.main.relayCatalogNetwork
import com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy
import com.v2ray.ang.ui.mobile.main.ServerCandidate
import com.v2ray.ang.ui.mobile.main.ServerRegion
import com.v2ray.ang.ui.mobile.main.countryFromProfileFlag
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class ServerBrowserPolicyTest {
    @Test
    fun `report separates profile index changes from new TCP and Proxy samples`() {
        val trace = CatalogDiagnostics()
        val key = "private-guid"
        val summary = CatalogDiagnosticCounts(CatalogDiagnosticScope.Subscription, 1, 1, 1, 1, 1, 1,
            vpn = true, testing = false, hideUnavailable = false, favorites = false,
            search = false, region = false, network = ProfileMode.Auto, grouped = false,
            sortDelay = false, sortReliability = false, unavailableLast = true)
        val rows = mapOf(key to CatalogDiagnosticRow(CatalogExclusion.Visible, CatalogDiagnosticProtocol.XhttpReality))
        trace.capture(summary, rows, emptyMap(), mapOf(key to CatalogDiagnosticStorage(1, 123456789, emptyMap())))
        trace.capture(summary, rows, emptyMap(), mapOf(key to CatalogDiagnosticStorage(null, 123456789,
            mapOf("Wifi:Tcp" to PingMeasurement(90, 2), "Mobile:Real" to PingMeasurement(-1, 3)))),
            listOf(CatalogRefreshEvent(CatalogRefreshPhase.Applied, 1, 1)))
        assertTrue(trace.report.contains("delta(index=true, config=false, ping=true)"))
        assertTrue(trace.report.contains("MMKV TCP WiFi 90ms"))
        assertTrue(trace.report.contains("MMKV Proxy LTE ConfirmedFailure"))
        assertTrue(trace.report.contains("Subscription Applied indexed=1 parsed=1"))
        assertFalse(trace.report.contains("123456789"))
    }

    @Test
    fun `catalog report links anonymized rows across snapshots and only exports known route categories`() {
        val privateId = "secret-server-guid"
        val diagnostic = CatalogDiagnostics()
        val counts = CatalogDiagnosticCounts(CatalogDiagnosticScope.Subscription, 1, 1, 1, 1, 1, 1,
            vpn = true, testing = false, hideUnavailable = true, favorites = false,
            search = false, region = false, network = ProfileMode.Auto, grouped = false,
            sortDelay = false, sortReliability = false, unavailableLast = true)
        val visible = CatalogDiagnosticRow(CatalogExclusion.Visible, CatalogDiagnosticProtocol.XhttpReality)
        diagnostic.capture(counts, mapOf(privateId to visible), emptyMap())
        diagnostic.capture(counts.copy(shown = 0, lazyRows = 0),
            mapOf(privateId to visible.copy(exclusion = CatalogExclusion.ProxyFailure)),
            mapOf(privateId to RealPingResult(privateId, 0, "private-host:Real", unverified = true,
                verificationIssue = PingVerificationIssue.ProxyRouteNotConfirmed)))
        assertEquals(setOf(privateId), diagnostic.trackedProfiles())
        assertTrue(diagnostic.report.contains("Row 1 | XhttpReality | Visible"))
        assertTrue(diagnostic.report.contains("Row 1 | XhttpReality | ProxyFailure | Proxy Unknown Unverified ProxyRouteNotConfirmed"))
        assertFalse(diagnostic.report.contains(privateId))
        assertFalse(diagnostic.report.contains("private-host"))
    }

    @Test
    fun `a failed TCP check cannot hide the XHTTP profile`() {
        val now = 100_000L
        val firstFailure = PingMeasurement.record(null, -1, now - 1, PingFailure.Timeout)
        val repeatFailure = PingMeasurement.record(firstFailure, -1, now, PingFailure.Timeout)
        assertEquals(CatalogPingStatus.Unverified, catalogPingStatus(firstFailure, now))
        val status = catalogPingStatus(repeatFailure, now)
        assertEquals(CatalogPingStatus.Unavailable, status)
        assertEquals(CatalogPingStatus.Unverified, catalogPingStatus(repeatFailure, now, unverified = true))
        assertEquals(CatalogPingStatus.Stale, catalogPingStatus(repeatFailure, now + 86_400_000))
        assertEquals(CatalogPingStatus.Unmeasured, catalogPingStatus(null, now, legacyDelay = -1))

        val candidates = listOf(ServerCandidate("reality", "Reality", "VLESS", 12, null),
            ServerCandidate("hy2", "Hysteria", "Hysteria2", 0, null),
            ServerCandidate("xhttp", "XHTTP", "VLESS", -1, null,
                confirmedUnavailable = status.canHideServer(PingMethod.Tcp)))
        val hide = ServerBrowserPolicy.decode(ServerBrowserPolicy(hideUnavailable = true).encode())
        assertEquals(3, hide.filtered(candidates, false, null, "").size)
        val proxyFailed = candidates.dropLast(1) + candidates.last().copy(
            confirmedUnavailable = status.canHideServer(PingMethod.Real))
        assertEquals(2, hide.filtered(proxyFailed, false, null, "").size)
        assertEquals(3, hide.copy(hideUnavailable = false).filtered(proxyFailed, false, null, "").size)
    }

    @Test
    fun `manual favorite order survives storage and can return to automatic order`() {
        val rows = listOf(ServerCandidate("fast", "Fast", "TCP", 10, null),
            ServerCandidate("slow", "Slow", "TCP", 500, null))
        val manual = ServerBrowserPolicy(favorites = listOf("fast", "slow"), sortByDelay = true, manualFavorites = true)
            .moveFavorite("slow", "fast")
        val restored = ServerBrowserPolicy.decode(manual.encode())
        assertEquals(listOf("slow", "fast"), restored.filtered(rows, true, null, "").map { it.guid })
        assertEquals(listOf("fast", "slow"), restored.copy(manualFavorites = false).filtered(rows, true, null, "").map { it.guid })
    }

    @Test
    fun `hide unavailable keeps active stale and unchecked servers`() {
        val candidates = listOf(
            ServerCandidate("active", "active", "TCP", -1, null),
            ServerCandidate("offline", "offline", "TCP", -1, null),
            ServerCandidate("stale", "stale", "TCP", -1, null, stalePing = true),
            ServerCandidate("unchecked", "unchecked", "TCP", 0, null),
        )
        val policy = ServerBrowserPolicy(hideUnavailable = true)
        org.junit.jupiter.api.Assertions.assertEquals(setOf("active", "stale", "unchecked"),
            policy.filtered(candidates, false, null, "", activeGuid = "active").map { it.guid }.toSet())
    }

    @Test
    fun `recent connections are unique and limited to ten`() {
        val previous = (1..11).map(Int::toString)
        org.junit.jupiter.api.Assertions.assertEquals(listOf("4") + previous.filterNot { it == "4" }.take(9),
            com.v2ray.ang.handler.recentServerOrder(listOf("4") + previous))
    }

    @Test
    fun relayCatalogUsesLteMarkerAndManualOverrides() {
        assertEquals(CatalogNetwork.Mobile, relayCatalogNetwork("Germany · (lTe)"))
        assertEquals(CatalogNetwork.Mobile, relayCatalogNetwork("Россия_LTE-2"))
        assertEquals(CatalogNetwork.Wifi, relayCatalogNetwork("France Alternative"))
        assertEquals(CatalogNetwork.Wifi, relayCatalogNetwork("Sweden"))
        assertEquals(CatalogNetwork.Wifi, relayCatalogNetwork("LTE", CatalogNetwork.Wifi))
        assertEquals(CatalogNetwork.Mobile, relayCatalogNetwork("Sweden", CatalogNetwork.Mobile))
    }

    @Test
    fun catalogUsesLabelsAndManualCategoriesWithoutChangingPing() {
        assertEquals(CatalogNetwork.Wifi, catalogNetworkLabel("🇸🇪 Wi‑Fi Stockholm"))
        assertEquals(CatalogNetwork.Mobile, catalogNetworkLabel("Стокгольм [LTE/5G]"))
        assertEquals(CatalogNetwork.Both, catalogNetworkLabel("WiFi / mobile"))
        assertEquals(null, catalogNetworkLabel("FILTER mobile01"))
        val entries = listOf(
            ServerCandidate("wifi", "Wi-Fi", "VLESS", 0, "SE", network = CatalogNetwork.Wifi),
            ServerCandidate("mobile", "Mobile", "VLESS", -1, "SE", network = CatalogNetwork.Mobile),
            ServerCandidate("unknown", "Unknown", "VLESS", 0, "DE"),
        )
        val selected = filterCatalogNetwork(entries, ProfileMode.Mobile, null)
        assertEquals(listOf("mobile"), selected.map(ServerCandidate::guid))
        assertEquals(-1L, selected.single().delay)
        assertEquals(ProfileMode.Wifi, catalogMode(ProfileMode.Auto, ProfileNetwork.Wifi))
        assertEquals(ProfileMode.Mobile, catalogMode(ProfileMode.Auto, ProfileNetwork.Mobile))
        assertEquals(listOf("wifi", "unknown"),
            filterCatalogNetwork(entries, ProfileMode.Wifi, null, includeUnclassified = true).map(ServerCandidate::guid))
        assertEquals(emptyList<ServerCandidate>(),
            filterCatalogNetwork(entries, ProfileMode.Mobile, ProfileRules(excludedCountries = setOf("SE"))))
    }

    @Test
    fun catalogCategoryStorageReadsExistingUserPreferences() {
        val original = ServerBrowserPolicy(favorites = listOf("wifi"), pinned = setOf("wifi"))
        assertEquals(original, ServerBrowserPolicy.decode("1|wifi|wifi|||||0|0|1"))
        assertEquals(original, ServerBrowserPolicy.decode("2|wifi|wifi|||||0|0|1|"))
        val changed = original.copy(networks = mapOf("wifi" to CatalogNetwork.Both))
        assertEquals(changed, ServerBrowserPolicy.decode(changed.encode()))
    }

    @Test
    fun automaticSelectionHonorsPriorityAndExclusions() {
        val germany = ServerCandidate("de", "Berlin", "VLESS", 38, "DE")
        val france = ServerCandidate("fr", "Paris", "VLESS", 51, "FR")
        val japan = ServerCandidate("jp", "Tokyo", "VLESS", 18, "JP")
        val unknown = ServerCandidate("unknown", "Private", "VLESS", 1, null)
        val unavailable = france.copy(guid = "offline", delay = -1)
        val untested = france.copy(guid = "untested", delay = 0)
        val candidates = listOf(germany, france, japan, unknown, unavailable, untested)
        val policy = ServerBrowserPolicy(excludedCountries = setOf("DE"), excludedRegions = setOf(ServerRegion.Asia))

        assertEquals(france, policy.best(candidates, null))
        assertNull(policy.best(candidates, ServerRegion.Asia))
        assertNull(policy.best(listOf(germany, unknown, unavailable, untested), null))
        val asiaFirst = policy.copy(
            excludedRegions = emptySet(),
            priorities = listOf(ServerRegion.Asia, ServerRegion.Europe),
        )
        assertEquals(japan, asiaFirst.best(candidates, null))
        assertEquals(france, asiaFirst.best(candidates, ServerRegion.Europe))
    }

    @Test
    fun importedFlagsUseOnlyValidCountryCodes() {
        assertEquals("JP", countryFromProfileFlag("VPN 🇯🇵 Tokyo"))
        assertEquals("SE", countryFromProfileFlag("🇸🇪 Stockholm"))
        assertNull(countryFromProfileFlag("Stockholm"))
        assertNull(countryFromProfileFlag("🏳️‍🌈 Regional"))
        assertNull(countryFromProfileFlag("🇿🇿 Example"))
    }

    @Test
    fun favoritesMigrateAndKeepManualOrderWithinPinBuckets() {
        val old = ServerBrowserPolicy.decode(null, setOf("c", "b", "a"))
        assertEquals(listOf("a", "b", "c"), old.favorites)
        val pinned = old.togglePin("b").togglePin("c")
        assertEquals(pinned, pinned.moveFavorite("c", "a"))
        val ordered = pinned.moveFavorite("c", "b").copy(
            countries = mapOf("c" to "SE"),
            excludedCountries = setOf("US"),
            excludedRegions = setOf(ServerRegion.Europe),
            hideUnavailable = true,
        )
        assertEquals(ordered, ServerBrowserPolicy.decode(ordered.encode(), setOf("legacy")))
        val rows = listOf("a", "b", "c", "d").map { ServerCandidate(it, it, "VLESS", 10, "SE") }
        assertEquals(listOf("c", "b", "a"), ordered.filtered(rows, true, null, "").map { it.guid })
    }

    @ParameterizedTest
    @ValueSource(ints = [100, 500, 1000])
    fun searchesAndSortsLargeListsWithoutLosingUnmeasuredServers(size: Int) {
        val candidates = (1..size).map { number ->
            val sweden = number % 2 == 0
            val country = if (sweden) "SE" else "JP"
            ServerCandidate(
                "guid-$number", "Profile $number", if (sweden) "VLESS Reality" else "VMESS",
                when (number) { 2 -> -1L; 4 -> 0L; else -> (size - number + 1).toLong() },
                country, if (sweden) "Швеция" else "Япония",
            )
        }
        val policy = ServerBrowserPolicy(sortByDelay = true, hideUnavailable = true)
        val result = policy.filtered(candidates, false, ServerRegion.Europe, "швеция ReALity")
        assertEquals(size / 2 - 1, result.size)
        assertEquals("guid-$size", result.first().guid)
        assertEquals("guid-4", result.last().guid)
        assertTrue(result.dropLast(1).zipWithNext().all { (first, second) -> first.delay <= second.delay })
    }
}
