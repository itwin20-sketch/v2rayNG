package com.v2ray.ang.handler

import android.util.Log
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.CatalogPingBatch
import com.v2ray.ang.dto.PingFailure
import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.PingMethod
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.util.JsonUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.MockMakers
import org.mockito.Mockito
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.withSettings
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.reset
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class SubscriptionIndexTest {
    private val mainValues = mutableMapOf<String, String>()
    private val subValues = mutableMapOf<String, String>()
    private val profileValues = mutableMapOf<String, String>()
    private val rawValues = mutableMapOf<String, String>()
    private val affiliationValues = mutableMapOf<String, String>()
    private val settingsValues = mutableMapOf<String, String>()

    @BeforeEach
    fun prepareStorage() {
        for ((storage, values) in listOf(main to mainValues, subs to subValues, profiles to profileValues,
            raw to rawValues, affiliation to affiliationValues, settings to settingsValues)) {
            reset(storage)
            whenever(storage.decodeString(any())).thenAnswer { values[it.getArgument<String>(0)] }
            whenever(storage.encode(any<String>(), any<String>())).thenAnswer {
                values[it.getArgument(0)] = it.getArgument(1)
                true
            }
            whenever(storage.allKeys()).thenAnswer { values.keys.toTypedArray() }
            if (storage == profiles || storage == raw || storage == affiliation) {
                doAnswer {
                    it.getArgument<Array<String>>(0).forEach(values::remove)
                    null
                }.whenever(storage).removeValuesForKeys(any())
            }
        }
    }

    @Test
    fun duplicateIdsKeepTheirFirstPositionWithoutWritingStorage() {
        val stored = """["second","first","second","third","first"]"""
        mainValues["SUB_IDS"] = stored

        assertEquals(listOf("second", "first", "third"), MmkvManager.decodeSubsList())
        assertEquals(stored, mainValues["SUB_IDS"])
        verify(main, never()).encode(any<String>(), any<String>())
    }

    @Test
    fun duplicateIndexEntriesProduceOnlyOneSubscriptionRow() {
        mainValues["SUB_IDS"] = """["b","a","b","a"]"""
        subValues["a"] = JsonUtil.toJson(SubscriptionItem(remarks = "Alpha"))
        subValues["b"] = JsonUtil.toJson(SubscriptionItem(remarks = "Beta"))

        val rows = MmkvManager.decodeSubscriptions()

        assertEquals(listOf("b", "a"), rows.map { it.guid })
        assertEquals(listOf("Beta", "Alpha"), rows.map { it.subscription.remarks })
    }

    @Test
    fun repeatedAndBlankNamesDoNotMergeDifferentSubscriptions() {
        mainValues["SUB_IDS"] = """["a","b","c","d"]"""
        listOf("a" to "Same", "b" to "Same", "c" to "", "d" to " ").forEach { (id, name) ->
            subValues[id] = JsonUtil.toJson(SubscriptionItem(remarks = name))
        }

        assertEquals(listOf("a", "b", "c", "d"), MmkvManager.decodeSubscriptions().map { it.guid })
    }

    @Test
    fun decodedIndexRemainsMutableAndCanBeSavedInANewOrder() {
        mainValues["SUB_IDS"] = """["a","b","a"]"""
        val ids = MmkvManager.decodeSubsList()
        ids.remove("a")
        ids.add(0, "c")
        MmkvManager.encodeSubsList(ids)

        assertEquals("""["c","b"]""", mainValues["SUB_IDS"])
        assertEquals(listOf("c", "b"), MmkvManager.decodeSubsList())
    }

    @Test
    fun missingBlankAndEmptyIndexesRemainEmpty() {
        assertEquals(emptyList<String>(), MmkvManager.decodeSubsList())
        listOf("", " ", "[]", "null").forEach { stored ->
            mainValues["SUB_IDS"] = stored
            assertEquals(emptyList<String>(), MmkvManager.decodeSubsList())
        }
    }

    @Test
    fun malformedIndexKeepsTheExistingEmptyFallback() {
        mockStatic(Log::class.java).use {
            mainValues["SUB_IDS"] = "{"
            assertEquals(emptyList<String>(), MmkvManager.decodeSubsList())
        }
    }

    @Test
    fun incompleteRefreshAndFailedPingsKeepPublishedProfilesAndReferences() {
        mockStatic(Log::class.java).use {
            val sub = "test-sub"
            subValues[sub] = JsonUtil.toJson(SubscriptionItem(url = "https://sub.example"))
            val links = listOf("First", "Second", "Third").mapIndexed { index, name ->
                "vless://11111111-1111-4111-8111-11111111111$index@$name.example:443?type=tcp#$name"
            }
            fun refresh(lines: List<String>) = AngConfigManager.parseConfigViaSub(lines.joinToString("\n"), sub, false)

            assertEquals(3, refresh(links))
            val original = MmkvManager.decodeServerList(sub)
            val third = original.single { MmkvManager.decodeServerConfig(it)?.remarks == "Third" }
            val second = original.single { MmkvManager.decodeServerConfig(it)?.remarks == "Second" }
            val favorites = "favorite:$third"
            val smartConnect = "wifi:$third"
            settingsValues[AppConfig.PREF_SERVER_BROWSER] = favorites
            settingsValues[AppConfig.PREF_CONNECTION_PROFILES] = smartConnect

            val errors = listOf(PingFailure.Dns, PingFailure.Timeout, PingFailure.Tcp)
            errors.forEachIndexed { index, error ->
                MmkvManager.recordServerPing(third, "Wifi", PingMethod.Real, -1L, index + 1L, error, confirmed = true)
                assertNotNull(MmkvManager.decodeServerConfig(third))
                assertEquals(original, MmkvManager.decodeServerList(sub))
            }
            val measurementKey = PingMeasurement.key("Wifi", PingMethod.Real)
            val pingBeforeRefresh = MmkvManager.decodeServerAffiliationInfo(third)?.pingMeasurements?.get(measurementKey)
            assertEquals(3, pingBeforeRefresh?.history?.size)

            assertEquals(0, refresh(links.take(2) + "vless://truncated"))
            assertEquals(original, MmkvManager.decodeServerList(sub))
            assertEquals(3, profileValues.size)
            assertEquals(3, refresh(links.reversed()))
            assertEquals(original.toSet(), MmkvManager.decodeServerList(sub).toSet())
            assertEquals(pingBeforeRefresh, MmkvManager.decodeServerAffiliationInfo(third)?.pingMeasurements?.get(measurementKey))
            assertEquals(favorites, settingsValues[AppConfig.PREF_SERVER_BROWSER])
            assertEquals(smartConnect, settingsValues[AppConfig.PREF_CONNECTION_PROFILES])

            assertEquals(2, refresh(listOf(links.first(), links.last())))
            assertEquals(original.toSet() - second, MmkvManager.decodeServerList(sub).toSet())
            assertNull(MmkvManager.decodeServerConfig(second))
            assertNotNull(MmkvManager.decodeServerConfig(third))
        }
    }

    @Test
    fun catalogUsesOneProfileIndexSnapshotAndKeepsDistinctTransportsAtTheSameEndpoint() {
        val group = "same-endpoint"
        val endpoint = "192.0.2.10:443"
        val id = "11111111-1111-4111-8111-111111111111"
        val payload = listOf(
            "vless://$id@$endpoint?type=tcp&security=reality#Reality",
            "hysteria2://example@$endpoint#Hysteria",
            "vless://$id@$endpoint?type=xhttp&security=reality#XHTTP",
        ).joinToString("\n")
        subValues[group] = JsonUtil.toJson(SubscriptionItem(url = "https://sub.example"))
        assertEquals(3, AngConfigManager.parseConfigViaSub(payload, group, false))
        val initial = MmkvManager.readCatalogProfiles(group)
        val xhttp = initial.single { it.second.network == "xhttp" }.first
        repeat(2) { attempt ->
            MmkvManager.recordServerPing(xhttp, "Wifi", PingMethod.Tcp, -1, 100L + attempt, PingFailure.Timeout)
            MmkvManager.sortServersByTestDelay(group)
        }
        assertEquals(3, AngConfigManager.parseConfigViaSub(payload, group, false))
        org.mockito.Mockito.clearInvocations(main, profiles)
        val reads = inOrder(main, profiles)
        val updated = MmkvManager.readCatalogProfiles(group)
        assertEquals(3, updated.size)
        assertEquals(initial.toMap(), updated.toMap())
        assertEquals(MmkvManager.decodeServerList(group), updated.map { it.first })
        reads.verify(main).lock()
        reads.verify(main).decodeString("SUB_SERVERS_$group")
        reads.verify(profiles).decodeString(xhttp)
        reads.verify(main).unlock()
    }

    @Test
    fun autoSortReadsAndReordersTheCurrentIndexUnderTheProfileWriteLock() {
        val indexKey = "SUB_SERVERS_sub"
        mainValues[indexKey] = """["failed","unverified","new","stale","tcp","fast"]"""
        val now = System.currentTimeMillis() - 3_000
        affiliationValues["stale"] = """{"testDelayMillis":72}"""
        affiliationValues["fast"] = """{"pingMeasurements":{"Wifi:Real":{"delayMillis":72,"measuredAt":$now}}}"""
        affiliationValues["unverified"] = """{"pingMeasurements":{"Wifi:Tcp":{"delayMillis":1,"measuredAt":$now}}}"""
        affiliationValues["tcp"] = """{"pingMeasurements":{"Wifi:Tcp":{"delayMillis":10,"measuredAt":$now}}}"""
        affiliationValues["failed"] = """{"pingMeasurements":{"Wifi:Real":{"delayMillis":-1,"measuredAt":$now},
            "Mobile:Real":{"delayMillis":1,"measuredAt":$now}}}"""

        MmkvManager.sortServersByTestDelay("sub", CatalogPingBatch("Wifi", PingMethod.Real,
            mapOf("unverified" to PingMethod.Real)))

        val order = inOrder(main)
        order.verify(main).lock()
        order.verify(main).decodeString(indexKey)
        order.verify(main).encode(indexKey, """["fast","tcp","stale","new","unverified","failed"]""")
        order.verify(main).unlock()
    }

    companion object {
        // The JVM test must override MMKV's native instance methods without loading Android JNI.
        private fun storage(): MMKV = Mockito.mock(MMKV::class.java, withSettings().mockMaker(MockMakers.SUBCLASS))

        private val main = storage()
        private val subs = storage()
        private val settings: MMKV = mock()
        private val profiles = storage()
        private val raw = storage()
        private val affiliation = storage()

        @BeforeAll
        @JvmStatic
        fun initializeHandles() {
            mockStatic(MMKV::class.java).use {
                it.`when`<MMKV> { MMKV.mmkvWithID("MAIN", MMKV.MULTI_PROCESS_MODE) }.thenReturn(main)
                it.`when`<MMKV> { MMKV.mmkvWithID("SUB", MMKV.MULTI_PROCESS_MODE) }.thenReturn(subs)
                it.`when`<MMKV> { MMKV.mmkvWithID("SETTING", MMKV.MULTI_PROCESS_MODE) }.thenReturn(settings)
                it.`when`<MMKV> { MMKV.mmkvWithID("PROFILE_FULL_CONFIG", MMKV.MULTI_PROCESS_MODE) }.thenReturn(profiles)
                it.`when`<MMKV> { MMKV.mmkvWithID("SERVER_RAW", MMKV.MULTI_PROCESS_MODE) }.thenReturn(raw)
                it.`when`<MMKV> { MMKV.mmkvWithID("SERVER_AFF", MMKV.MULTI_PROCESS_MODE) }.thenReturn(affiliation)
                MmkvManager.decodeSubscriptions()
                MmkvManager.decodeSettingsString("test-initialize")
                MmkvManager.decodeServerConfig("test-initialize")
                MmkvManager.decodeServerRaw("test-initialize")
                MmkvManager.decodeServerAffiliationInfo("test-initialize")
            }
        }
    }
}
