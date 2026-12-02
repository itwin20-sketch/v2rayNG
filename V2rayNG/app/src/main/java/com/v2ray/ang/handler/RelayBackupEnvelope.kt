package com.v2ray.ang.handler

import java.nio.ByteBuffer
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal class RelayBackupReadException(val reason: Reason) : IllegalArgumentException() {
    enum class Reason { Damaged, Unsupported, Authentication, Read, Content }
}

internal object RelayBackupEnvelope {
    const val VERSION = 1
    const val MAX_PAYLOAD_BYTES = 32 * 1024 * 1024

    private const val MAGIC = 0x52454C59
    private const val PLAIN = 0
    private const val ENCRYPTED = 1
    private const val ITERATIONS = 600_000
    private const val MIN_ITERATIONS = 600_000
    private const val MAX_ITERATIONS = 1_200_000
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val TAG_BYTES = 16
    private const val CHECKSUM_BYTES = 32
    private const val HEADER_BYTES = 4 + 1 + 1 + 4 + 4 + SALT_BYTES + NONCE_BYTES
    private val random = SecureRandom()

    fun encode(payload: ByteArray, password: CharArray?): ByteArray {
        require(payload.isNotEmpty() && payload.size <= MAX_PAYLOAD_BYTES)
        require(password == null || password.isNotEmpty())
        val encrypted = password != null
        val salt = ByteArray(SALT_BYTES)
        val nonce = ByteArray(NONCE_BYTES)
        if (encrypted) {
            random.nextBytes(salt)
            random.nextBytes(nonce)
        }
        val header = ByteBuffer.allocate(HEADER_BYTES)
            .putInt(MAGIC)
            .put(VERSION.toByte())
            .put((if (encrypted) ENCRYPTED else PLAIN).toByte())
            .putInt(if (encrypted) ITERATIONS else 0)
            .putInt(payload.size)
            .put(salt)
            .put(nonce)
            .array()
        return if (password == null) {
            header + payload + checksum(header, payload)
        } else {
            header + cipher(Cipher.ENCRYPT_MODE, password, salt, nonce, ITERATIONS, header).doFinal(payload)
        }
    }

    fun decode(file: ByteArray, password: CharArray?): ByteArray {
        require(file.size in (HEADER_BYTES + 1 + TAG_BYTES)..(HEADER_BYTES + MAX_PAYLOAD_BYTES + CHECKSUM_BYTES))
        val header = file.copyOfRange(0, HEADER_BYTES)
        val fields = ByteBuffer.wrap(header)
        if (fields.int != MAGIC) throw RelayBackupReadException(RelayBackupReadException.Reason.Unsupported)
        if (fields.get().toInt() != VERSION) throw RelayBackupReadException(RelayBackupReadException.Reason.Unsupported)
        val mode = fields.get().toInt()
        if (mode != PLAIN && mode != ENCRYPTED) throw RelayBackupReadException(RelayBackupReadException.Reason.Unsupported)
        val iterations = fields.int
        val payloadBytes = fields.int
        require(payloadBytes in 1..MAX_PAYLOAD_BYTES)
        val salt = ByteArray(SALT_BYTES).also { fields.get(it) }
        val nonce = ByteArray(NONCE_BYTES).also { fields.get(it) }
        if (mode == ENCRYPTED) {
            require(iterations in MIN_ITERATIONS..MAX_ITERATIONS)
            require(file.size == HEADER_BYTES + payloadBytes + TAG_BYTES)
            if (password == null || password.isEmpty()) throw RelayBackupReadException(RelayBackupReadException.Reason.Authentication)
            return cipher(Cipher.DECRYPT_MODE, password, salt, nonce, iterations, header)
                .doFinal(file, HEADER_BYTES, payloadBytes + TAG_BYTES)
        }
        require(iterations == 0 && salt.all { it == 0.toByte() } && nonce.all { it == 0.toByte() })
        require(file.size == HEADER_BYTES + payloadBytes + CHECKSUM_BYTES)
        val payload = file.copyOfRange(HEADER_BYTES, HEADER_BYTES + payloadBytes)
        val expected = file.copyOfRange(HEADER_BYTES + payloadBytes, file.size)
        require(MessageDigest.isEqual(expected, checksum(header, payload))) { "Damaged backup" }
        return payload
    }

    private fun checksum(header: ByteArray, payload: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").apply { update(header) }.digest(payload)

    // Android 7.0–7.1 lack this platform factory. Select BC locally without
    // registering it globally or changing the providers used by VPN networking.
    private fun keyFactory(): SecretKeyFactory = try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
    } catch (_: NoSuchAlgorithmException) {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256", BouncyCastleProvider())
    }

    private fun cipher(
        mode: Int,
        password: CharArray,
        salt: ByteArray,
        nonce: ByteArray,
        iterations: Int,
        header: ByteArray,
    ): Cipher {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        val key = try {
            keyFactory().generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
                updateAAD(header)
            }
        } finally {
            key.fill(0)
        }
    }
}
