package com.v2ray.ang.handler

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object RelayBackupPassword {
    private const val ALIAS = "relay-auto-backup-password-v1"

    fun seal(password: CharArray): String {
        require(password.isNotEmpty() && password.size <= 256)
        val buffer = Charsets.UTF_8.newEncoder().encode(CharBuffer.wrap(password))
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
            check(cipher.iv.size == 12)
            cipher.updateAAD(ALIAS.encodeToByteArray())
            val ciphertext = ByteArray(buffer.remaining()).also(buffer::get)
            try {
                Base64.encodeToString(cipher.iv + cipher.doFinal(ciphertext), Base64.NO_WRAP)
            } finally {
                ciphertext.fill(0)
            }
        } finally {
            if (buffer.hasArray()) buffer.array().fill(0)
        }
    }

    fun open(value: String): CharArray {
        require(value.length <= 2048)
        val encoded = Base64.decode(value, Base64.NO_WRAP)
        require(encoded.size > 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, encoded, 0, 12))
        cipher.updateAAD(ALIAS.encodeToByteArray())
        val plain = cipher.doFinal(encoded, 12, encoded.size - 12)
        try {
            val buffer = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(plain))
            try {
                return CharArray(buffer.remaining()).also(buffer::get)
            } finally {
                if (buffer.hasArray()) buffer.array().fill('\u0000')
            }
        } finally {
            plain.fill(0)
        }
    }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }.generateKey()
    }
}
