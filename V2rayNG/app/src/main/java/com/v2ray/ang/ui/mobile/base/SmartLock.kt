package com.v2ray.ang.ui.mobile.base

import android.os.SystemClock
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal fun shouldLockOnEntry(minutes: Int, leftAt: Long?, now: Long): Boolean =
    minutes >= 0 && (leftAt == null || now - leftAt >= minutes * 60_000L)

/** UI process state. The device-local preference is intentionally outside Smart Backup's allowlist. */
internal object SmartLock {
    private const val KEY = "relay_device_smart_lock_minutes"
    val intervals = listOf(0, 1, 5, 15)
    private val setting = MutableStateFlow(read())
    val timeout = setting.asStateFlow()
    private val blocked = MutableStateFlow(setting.value in intervals)
    val locked = blocked.asStateFlow()

    private val visible = mutableSetOf<AppCompatActivity>()
    private var leftAt: Long? = null

    fun enabled() = read() in intervals

    fun started(activity: AppCompatActivity) {
        if (visible.isEmpty()) {
            setting.value = read()
            if (!enabled()) blocked.value = false
            else if (shouldLockOnEntry(setting.value, leftAt, SystemClock.elapsedRealtime())) blocked.value = true
        }
        visible.add(activity)
    }

    fun stopped(activity: AppCompatActivity) {
        if (visible.remove(activity) && visible.isEmpty()) {
            leftAt = SystemClock.elapsedRealtime()
            if (setting.value == 0) blocked.value = true
        }
    }

    fun save(minutes: Int) {
        if ((minutes == -1 || minutes in intervals) && MmkvManager.encodeSettings(KEY, minutes.toString())) {
            setting.value = minutes
            if (minutes == -1) blocked.value = false
        }
    }

    fun lock() {
        if (enabled()) blocked.value = true
    }

    fun unlock() {
        blocked.value = false
        leftAt = null
    }

    private fun read() = MmkvManager.decodeSettingsString(KEY)?.toIntOrNull() ?: -1
}

internal class SmartLockPrompt(private val activity: AppCompatActivity) {
    private var afterAuthentication: (() -> Unit)? = null
    private val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL
    private val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val callback = afterAuthentication
                afterAuthentication = null
                callback?.invoke()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                afterAuthentication = null
            }
        })

    fun authenticate(success: () -> Unit): Boolean {
        if (afterAuthentication != null) return true
        if (BiometricManager.from(activity).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) return false
        afterAuthentication = success
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getString(R.string.relay_lock_authenticate))
            .setAllowedAuthenticators(authenticators)
            .build())
        return true
    }
}

@Composable
internal fun SmartLockScreen(unlock: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            Text(stringResource(R.string.relay_lock_locked), style = MaterialTheme.typography.titleLarge)
            Button(onClick = unlock) { Text(stringResource(R.string.relay_lock_unlock)) }
        }
    }
}
