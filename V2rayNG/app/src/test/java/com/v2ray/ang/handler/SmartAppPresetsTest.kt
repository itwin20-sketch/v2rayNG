package com.v2ray.ang.handler

import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.RealPingEvent
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import com.v2ray.ang.vm.PingRows
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SmartAppPresetsTest {
    @Test
    fun `built in categories match exact package IDs only`() {
        val installed = setOf("org.telegram.messenger", "org.telegram.messenger.fake", "com.whatsapp.w4b",
            "com.google.android.apps.bard", "com.instagram.android", "com.google.android.youtube")
        val defaults = SmartAppPresets.defaults
        assertEquals(setOf("org.telegram.messenger", "com.whatsapp.w4b"),
            SmartAppPresets.installed(defaults, setOf("messengers"), installed))
        assertEquals(setOf("com.google.android.apps.bard"), SmartAppPresets.installed(defaults, setOf("ai"), installed))
        assertEquals(setOf("com.instagram.android"), SmartAppPresets.installed(defaults, setOf("social"), installed))
        assertEquals(setOf("com.google.android.youtube"), SmartAppPresets.installed(defaults, setOf("media"), installed))
    }

    @Test
    fun `combines installed packages once and preserves manual selections`() {
        val presets = listOf(SmartAppPreset("one", packages = setOf("a", "shared", "absent")),
            SmartAppPreset("two", packages = setOf("b", "shared")))
        val found = SmartAppPresets.installed(presets, setOf("one", "two"), setOf("a", "b", "shared", "manual"))
        assertEquals(setOf("a", "b", "shared"), found)
        assertEquals(setOf("a", "b", "shared", "manual"), SmartAppPresets.mergeSelection(setOf("manual"), found))
    }

    @Test
    fun `row events leave waiting and completed servers independent`() {
        val started = PingRows(waiting = setOf("a", "b")).move("a", true)
        assertEquals(setOf("b"), started.waiting)
        assertEquals(setOf("a"), started.active)
        assertEquals(emptySet<String>(), started.move("a", false).active)
    }

    @Test
    fun `ping row survives task process serialization`() {
        val event = RealPingEvent.Row("server", active = true)
        val bytes = ByteArrayOutputStream().also { buffer ->
            ObjectOutputStream(buffer).use { it.writeObject(event) }
        }.toByteArray()
        val restored = ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() }
        assertEquals(event, restored)
    }

    @Test
    fun `expired measurement survives an initial failure for display only`() {
        val original = PingMeasurement(64, 1000)
        val next = PingMeasurement.record(original, -1, 90_000_000)
        assertEquals(0L, next.delayMillis)
        assertEquals(64L, next.lastValidDelay)
        assertEquals(1000L, next.lastValidAt)
    }
}
