package com.v2ray.ang.ui.main

import com.v2ray.ang.dto.CatalogPingStatus
import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.PingMethod
import com.v2ray.ang.dto.RealPingResult
import com.v2ray.ang.ui.mobile.main.ServerCandidate
import com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy
import com.v2ray.ang.ui.mobile.main.withLivePing
import com.v2ray.ang.vm.measuredCatalogRefreshGroups
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CatalogLivePingTest {
    private val item = ServerCandidate("id", "Server", "VLESS", 90, null)
    private val tcp = "Wifi:Tcp"

    @Test
    fun liveResultsPreserveMethodAndRejectWrongNetworkOrOlderMeasurement() {
        val result = RealPingResult(item.guid, 20, tcp, 100)
        assertEquals(item, item.withLivePing(result.copy(measurementKey = "Mobile:Tcp"), tcp, null, tcp))
        assertEquals(item, item.withLivePing(result, tcp, PingMeasurement(90, 101), tcp))
        val current = item.withLivePing(result, tcp, null, tcp)
        assertEquals(PingMethod.Tcp, current.pingMethod)
        assertEquals(CatalogPingStatus.Success, current.pingStatus)
        assertEquals(20L, current.delay)
        assertEquals(CatalogPingStatus.Unverified, item.withLivePing(result.copy(unverified = true), tcp, null, tcp).pingStatus)
    }

    @Test
    fun serverOrderUsesLiveValuesOnlyWithTheChosenSort() {
        val other = item.copy(guid = "other", name = "Other", delay = 40, pingMethod = PingMethod.Tcp)
        val updated = item.withLivePing(RealPingResult(item.guid, 20, tcp, 100), tcp, null, tcp)
        val rows = listOf(other, updated)
        assertEquals(listOf("id", "other"), ServerBrowserPolicy(sortByDelay = true)
            .filtered(rows, false, null, "", false).map { it.guid })
        assertEquals(listOf("other", "id"), ServerBrowserPolicy()
            .filtered(rows, false, null, "", false).map { it.guid })
    }

    @Test
    fun refreshingOneSubscriptionSkipsUnrelatedCachedCatalogs() {
        val loaded = setOf("", "a", "b", "c")
        assertEquals(listOf("b", ""), measuredCatalogRefreshGroups("b", loaded))
        assertEquals(loaded, measuredCatalogRefreshGroups("", loaded).toSet())
    }
}
