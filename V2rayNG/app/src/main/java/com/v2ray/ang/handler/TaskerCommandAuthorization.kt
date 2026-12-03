package com.v2ray.ang.handler

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

internal object TaskerCommandAuthorization {
    const val TASKER_PACKAGE = "net.dinglisch.android.taskerm"
    const val EDIT_ACTION = "com.twofortyfouram.locale.intent.action.EDIT_SETTING"
    const val FIRE_ACTION = "com.twofortyfouram.locale.intent.action.FIRE_SETTING"
    const val PROOF = "relay_tasker_command_proof"
    private const val KEY_ALIAS = "relay_tasker_authorization_v1"

    @Synchronized
    fun issue(start: Boolean, guid: String): ByteArray? = runCatching {
        val key = existingKey() ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore")
            .apply {
                init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN).build())
            }.generateKey()
        sign(key, start, guid)
    }.getOrNull()

    fun verify(start: Boolean, guid: String, proof: ByteArray?): Boolean {
        if (proof?.size != 32 || guid.isEmpty() || guid.length > 255) return false
        return runCatching {
            val key = existingKey() ?: return false
            MessageDigest.isEqual(sign(key, start, guid), proof)
        }.getOrDefault(false)
    }

    private fun existingKey(): SecretKey? = KeyStore.getInstance("AndroidKeyStore").run {
        load(null)
        getKey(KEY_ALIAS, null) as? SecretKey
    }

    internal fun sign(key: SecretKey, start: Boolean, guid: String): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(key)
            doFinal("RELAY Tasker v1:${if (start) 1 else 0}:$guid".encodeToByteArray())
        }
}
