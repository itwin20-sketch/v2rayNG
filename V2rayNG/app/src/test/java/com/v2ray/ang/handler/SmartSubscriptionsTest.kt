package com.v2ray.ang.handler

import com.google.gson.Gson
import com.v2ray.ang.dto.entities.SubscriptionItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SmartSubscriptionsTest {
    @Test
    fun `automatic refresh requires internet and wifi only requires a physical wifi network`() {
        assertFalse(SubscriptionUpdater.usableForAutoUpdate(wifiOnly = true, validated = true, physicalWifi = false))
        assertFalse(SubscriptionUpdater.usableForAutoUpdate(wifiOnly = true, validated = false, physicalWifi = true))
        assertTrue(SubscriptionUpdater.usableForAutoUpdate(wifiOnly = true, validated = true, physicalWifi = true))
        assertFalse(SubscriptionUpdater.usableForAutoUpdate(wifiOnly = false, validated = false, physicalWifi = false))
        assertTrue(SubscriptionUpdater.usableForAutoUpdate(wifiOnly = false, validated = true, physicalWifi = false))
    }

    @TempDir
    lateinit var locks: File

    @Test
    fun `refresh lock skips the same subscription and permits a different one`() {
        val completed = SubscriptionRefreshLock.tryRun(locks, "a") {
            assertNull(SubscriptionRefreshLock.tryRun(locks, "a") { "duplicate" })
            assertEquals("other", SubscriptionRefreshLock.tryRun(locks, "b") { "other" })
            "finished"
        }
        assertEquals("finished", completed)
        assertEquals("retry", SubscriptionRefreshLock.tryRun(locks, "a") { "retry" })
    }

    @Test
    fun `expiry reminders honor known dates and deduplicate delayed work`() {
        val end = 2_000_000_000L
        val day = 86_400L
        assertNull(SubscriptionUpdater.expiryThreshold(0, end - day))
        assertNull(SubscriptionUpdater.expiryThreshold(end, end))
        assertNull(SubscriptionUpdater.expiryThreshold(end, end - 7 * day - 1))
        assertEquals(7, SubscriptionUpdater.expiryThreshold(end, end - 7 * day))
        assertEquals(3, SubscriptionUpdater.expiryThreshold(end, end - 2 * day))
        assertEquals(1, SubscriptionUpdater.expiryThreshold(end, end - day))
        assertFalse(SubscriptionUpdater.shouldNotifyExpiry("$end:7", end, 7))
        assertTrue(SubscriptionUpdater.shouldNotifyExpiry("$end:7", end, 3))
        assertFalse(SubscriptionUpdater.shouldNotifyExpiry("$end:1", end, 3))
        assertTrue(SubscriptionUpdater.shouldNotifyExpiry("$end:1", end + day, 7))
    }

    @Test
    fun `stored catalog position follows a stable GUID across subscription reordering`() {
        val state = SubscriptionCatalogState("last", "Mobile", "europe", true, "anchor", 8, 12)
        val persisted = Gson().fromJson(Gson().toJson(state), SubscriptionCatalogState::class.java)
        assertEquals(state, persisted)
        assertEquals(1, persisted.position(listOf("new", "anchor", "last")))
        assertEquals(1, persisted.position(listOf("new", "last")))
        assertEquals(0, persisted.position(emptyList()))
    }

    @Test
    fun `legacy subscription settings survive and JSON formatting never replaces a server`() {
        val legacy = Gson().fromJson("""{"autoUpdate":true,"updateInterval":480}""", SubscriptionItem::class.java)
        assertTrue(legacy.autoUpdate)
        assertEquals(480L, legacy.updateInterval)
        assertFalse(legacy.autoUpdateWifiOnly)
        assertNull(legacy.expiryReminders)
        assertEquals(listOf(0L, 360L, 720L, 1440L, 2880L, 10080L), SubscriptionUpdater.intervalChoices)
        assertTrue(ProfileReplacement.sameRawPayload("""{"x":1,"y":2}""", """{ "y": 2, "x": 1 }"""))
        assertFalse(ProfileReplacement.sameRawPayload("""{"port":443}""", """{"port":444}"""))
    }
}
