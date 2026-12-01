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
             "servers":{"kept-guid":{"raw":"private"}},"subscriptions":[{}],
             "settings":{"pref_connection_profiles":"private"}}
        """.trimIndent()
        val file = RelayBackupEnvelope.encode(payload.encodeToByteArray(), null)
        assertEquals(
            RelayBackupPreview(1000, "1.8.9", 1, 1, 1, true, true, 1),
            RelayPortableBackup.preview(file.inputStream(), null),
        )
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
