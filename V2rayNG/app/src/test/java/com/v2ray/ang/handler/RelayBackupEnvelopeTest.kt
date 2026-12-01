package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.security.GeneralSecurityException

class RelayBackupEnvelopeTest {
    private val payload = """{"servers":["example"]}""".encodeToByteArray()
    private val password = "test password".toCharArray()

    @Test
    fun encryptedRoundTripUsesFreshRandomParameters() {
        val first = RelayBackupEnvelope.encode(payload, password)
        val second = RelayBackupEnvelope.encode(payload, password)
        assertFalse(first.contentEquals(second))
        assertArrayEquals(payload, RelayBackupEnvelope.decode(first, password))
    }

    @Test
    fun encryptedFileRejectsWrongPasswordAndChangesToHeaderOrCiphertext() {
        val file = RelayBackupEnvelope.encode(payload, password)
        assertThrows(GeneralSecurityException::class.java) {
            RelayBackupEnvelope.decode(file, "wrong".toCharArray())
        }
        for (index in listOf(14, file.lastIndex)) {
            val changed = file.copyOf()
            changed[index] = (changed[index].toInt() xor 1).toByte()
            assertThrows(GeneralSecurityException::class.java) {
                RelayBackupEnvelope.decode(changed, password)
            }
        }
    }

    @Test
    fun rejectsUnsupportedVersionAndExcessiveKdfCost() {
        val file = RelayBackupEnvelope.encode(payload, password)
        assertThrows(IllegalArgumentException::class.java) {
            RelayBackupEnvelope.decode(file.copyOf().apply { this[4] = 2 }, password)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RelayBackupEnvelope.decode(file.copyOf().apply { this[6] = 127 }, password)
        }
    }

    @Test
    fun plainFileChecksIntegrityAndRejectsTruncation() {
        val plain = RelayBackupEnvelope.encode(payload, null)
        assertArrayEquals(payload, RelayBackupEnvelope.decode(plain, null))
        assertThrows(IllegalArgumentException::class.java) {
            RelayBackupEnvelope.decode(plain.copyOf(plain.size - 1), null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RelayBackupEnvelope.decode(plain.copyOf().apply { this[lastIndex] = 0x7f; this[lastIndex - 1] = 0 }, null)
        }
    }
}
