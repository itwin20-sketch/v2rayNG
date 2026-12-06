package com.v2ray.ang.ui.main

import com.v2ray.ang.dto.PingMethod
import com.v2ray.ang.dto.CatalogPingStatus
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
    fun `Samsung profiles remain visible across every ping status with the legacy flag set`() {
        val v4 = "4|reality,hy2,xhttp|reality||US||europe|1|1|0|xhttp:both|0|0"
        val policy = ServerBrowserPolicy.decode(v4)
        assertEquals("0", policy.encode().split('|')[8])
        assertEquals(listOf("reality", "hy2", "xhttp"), policy.favorites)
        assertEquals(CatalogNetwork.Both, policy.networks["xhttp"])
        assertEquals(false, policy.compact)

        val profiles = listOf(
            ServerCandidate("reality", "Stockholm", "VLESS / Reality", 0, "SE"),
            ServerCandidate("hy2", "Berlin", "Hysteria2 / TLS", 0, "DE"),
            ServerCandidate("xhttp", "Paris", "VLESS / XHTTP / Reality", 0, "FR"),
        )
        for (first in CatalogPingStatus.entries) {
            for (second in CatalogPingStatus.entries) {
                for (third in CatalogPingStatus.entries) {
                    val measured = profiles.zip(listOf(first, second, third)) { profile, status ->
                        profile.copy(pingStatus = status, delay = when (status) {
                            CatalogPingStatus.Success -> 42
                            CatalogPingStatus.Unavailable -> -1
                            else -> 0
                        })
                    }
                    val result = policy.filtered(measured, false, null, "")
                    assertEquals(profiles.map { it.guid }.toSet(), result.map { it.guid }.toSet())
                    assertEquals(listOf("xhttp"), policy.filtered(measured, false, null, "XHTTP").map { it.guid })
                }
            }
        }
        assertEquals(policy, ServerBrowserPolicy.decode(policy.encode()))
    }

    @Test
    fun `automatic sort orders statuses and compares latency only within each method`() {
        fun row(id: String, status: CatalogPingStatus, delay: Long = 0, method: PingMethod = PingMethod.Real) =
            ServerCandidate(id, id, "VLESS", delay, null, pingStatus = status, pingMethod = method)
        val rows = listOf(
            row("failed", CatalogPingStatus.Unavailable, -1),
            row("unverified", CatalogPingStatus.Unverified),
            row("proxy-55", CatalogPingStatus.Success, 55),
            row("new", CatalogPingStatus.Unmeasured),
            row("stale", CatalogPingStatus.Stale, 20),
            row("tcp-10", CatalogPingStatus.Success, 10, PingMethod.Tcp),
            row("proxy-25", CatalogPingStatus.Success, 25),
            row("tcp-7", CatalogPingStatus.Success, 7, PingMethod.Tcp),
        )
        val policy = ServerBrowserPolicy(sortByDelay = true, favorites = rows.map { it.guid }, pinned = setOf("failed"))
        val order = listOf("proxy-25", "proxy-55", "tcp-7", "tcp-10", "stale", "new", "unverified", "failed")
        assertEquals(order, policy.filtered(rows, false, null, "").map { it.guid })
        assertEquals(order, policy.filtered(rows, true, null, "").map { it.guid })
        assertEquals(rows.map { it.guid }, policy.copy(manualFavorites = true).filtered(rows, true, null, "").map { it.guid })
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
    fun `recent connections are unique and limited to ten`() {
        val previous = (1..11).map(Int::toString)
        org.junit.jupiter.api.Assertions.assertEquals(listOf("4") + previous.filterNot { it == "4" }.take(9),
            com.v2ray.ang.handler.recentServerOrder(listOf("4") + previous))
    }

    @ParameterizedTest
    @ValueSource(strings = ["lTe", "3G", "4g", "5G", "MOBILE", "cellular", "БЕЛЫЕ списки",
        "белый список", "белых СПИСКОВ", "Whitelist", "white list", "WHITE-LIST"])
    fun catalogRecognizesMobileMarkersAndCombinedLabels(marker: String) {
        assertEquals(CatalogNetwork.Mobile, relayCatalogNetwork("🇸🇪 Stockholm · ${marker}🚀 reserve"))
        assertEquals(CatalogNetwork.Both, relayCatalogNetwork("Wi‑Fi · ${marker}"))
        assertEquals(CatalogNetwork.Wifi, relayCatalogNetwork("Wi-Fi / ${marker}", CatalogNetwork.Wifi))
    }

    @Test
    fun catalogRequiresWholeMarkersAndPreservesProfileClassification() {
        assertEquals(CatalogNetwork.Wifi, relayCatalogNetwork("Alternative mobile01 15G whitelisted"))
        assertEquals(CatalogNetwork.Both, relayCatalogNetwork("WiFi / White list"))
        assertEquals(CatalogNetwork.Mobile, relayCatalogNetwork("Wi-Fi", CatalogNetwork.Mobile))
        assertEquals(CatalogNetwork.Wifi, com.v2ray.ang.ui.mobile.main.connectionProfileNetwork("5G / whitelist", null))
        assertEquals(CatalogNetwork.Mobile, com.v2ray.ang.ui.mobile.main.connectionProfileNetwork("Wi-Fi / LTE", null))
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
        val policy = ServerBrowserPolicy(sortByDelay = true)
        val result = policy.filtered(candidates, false, ServerRegion.Europe, "швеция ReALity")
        assertEquals(size / 2, result.size)
        assertEquals("guid-$size", result.first().guid)
        assertEquals(listOf("guid-4", "guid-2"), result.takeLast(2).map { it.guid })
        assertTrue(result.dropLast(2).zipWithNext().all { (first, second) -> first.delay <= second.delay })
    }
}
