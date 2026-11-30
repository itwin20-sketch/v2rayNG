package com.v2ray.ang.core

import com.google.gson.JsonParser
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.SettingsManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LocalProxyPortMigrationTest {
    @Test
    fun `upgrade replaces the legacy setting and keeps manual ports`() {
        assertEquals("20808", AppConfig.PORT_SOCKS)
        assertEquals("20808", SettingsManager.localProxyPortUpgrade("10808"))
        assertNull(SettingsManager.localProxyPortUpgrade("20808"))
        assertNull(SettingsManager.localProxyPortUpgrade("10809"))
        assertNull(SettingsManager.localProxyPortUpgrade(null))
    }

    @Test
    fun `CUSTOM maps legacy local listeners without altering remote ports or other settings`() {
        val config = JsonParser.parseString(
            """
            {
              "inbounds":[
                {"tag":"socks","listen":"127.0.0.1","protocol":"socks","port":10808},
                {"tag":"combined","protocol":"mixed","port":"10808"},
                {"tag":"custom","listen":"::1","protocol":"http","port":10809},
                {"tag":"lan","listen":"192.168.0.2","protocol":"socks","port":10808},
                {"tag":"other","protocol":"dokodemo-door","port":10808}
              ],
              "outbounds":[{"protocol":"socks","settings":{"servers":[{"address":"example.test","port":10808}]}}],
              "routing":{"rules":[{"inboundTag":["socks"],"port":"10808","outboundTag":"proxy"}]}
            }
            """.trimIndent(),
        ).asJsonObject
        val original = config.deepCopy()

        CoreConfigManager.migrateCustomLocalProxyInbounds(config, 30808)

        val expected = original.deepCopy()
        expected.getAsJsonArray("inbounds")[0].asJsonObject.addProperty("port", 30808)
        expected.getAsJsonArray("inbounds")[1].asJsonObject.addProperty("port", "30808")
        assertEquals(expected, config)
    }
}
