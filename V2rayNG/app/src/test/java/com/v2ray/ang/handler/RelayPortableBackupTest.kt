package com.v2ray.ang.handler

import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class RelayPortableBackupTest {
    @Test
    fun previewsCountsWithoutExposingProfileContents() {
        val payload = """
            {"createdAt":1000,"appVersion":"1.8.9","favorites":1,"resourceWarning":true,"missingResources":1,
             "servers":{"kept-guid":{"profile":{"subscriptionId":"subscription-id","configType":"CUSTOM"},
                "raw":"{\"routing\":{\"domain\":[\"ext:site.dat:example\"]}}"}},
             "subscriptions":[{"guid":"subscription-id","subscription":{"enabled":true}}],
             "serverOrder":{"__default_subscription__":[],"subscription-id":["kept-guid"]},
             "assetSources":[],
             "settings":{"pref_home_layout":"1|1|chart,services|services","pref_favorite_servers":["kept-guid"],"pref_per_app_proxy_set":["org.example.app"],
               "pref_connection_profiles":"{\"version\":1,\"wifi\":{\"primary\":\"kept-guid\"}}"}}
        """.trimIndent()
        val file = RelayBackupEnvelope.encode(payload.encodeToByteArray(), null)
        assertEquals(
            RelayBackupPreview(1000, "1.8.9", 1, 1, 1, true, true, 1, missingApps = 1),
            RelayPortableBackup.preview(file.inputStream(), null, emptySet()),
        )
        for (invalid in listOf(
            payload.replace("subscription-id\",\"configType", "other-group\",\"configType"),
            payload.replace("pref_per_app_proxy_set", "pref_vpn_stop_token"),
            payload.replace("\"assetSources\":[]", "\"assetSources\":[{}]"),
        )) {
            val invalidFile = RelayBackupEnvelope.encode(invalid.encodeToByteArray(), null)
            assertThrows(RuntimeException::class.java) {
                RelayPortableBackup.preview(invalidFile.inputStream(), null)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            RelayPortableBackup.preview(file.copyOf(file.size - 1).inputStream(), null)
        }
    }

    @Test
    fun fallbackProviderDerivesTheSameKeyWithUnicodePassword() {
        val spec = PBEKeySpec("Пароль 🔐".toCharArray(), ByteArray(16) { it.toByte() }, 600_000, 256)
        try {
            val platform = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec)
            val fallback = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256", BouncyCastleProvider()).generateSecret(spec)
            assertArrayEquals(platform.encoded, fallback.encoded)
        } finally {
            spec.clearPassword()
        }
    }
}
