package com.v2ray.ang.handler

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.v2ray.ang.AppConfig
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal enum class BatteryReadiness {
    Configured, Attention, Unknown;

    companion object {
        fun from(value: Boolean?, favorable: Boolean): BatteryReadiness = when (value) {
            null -> Unknown
            favorable -> Configured
            else -> Attention
        }
    }
}

/** Acknowledgement read from the running VPN daemon. An absent reply is distinct from both flags off. */
internal data class BatteryVpnStatus(val alwaysOn: Boolean, val lockdown: Boolean) {
    companion object {
        private const val FIRST_RESULT = 101

        fun encode(alwaysOn: Boolean, lockdown: Boolean): Int =
            FIRST_RESULT + (if (alwaysOn) 1 else 0) + (if (lockdown) 2 else 0)

        fun decode(code: Int): BatteryVpnStatus? {
            if (code !in FIRST_RESULT..FIRST_RESULT + 3) return null
            val flags = code - FIRST_RESULT
            return BatteryVpnStatus(flags and 1 != 0, flags and 2 != 0)
        }
    }
}

internal data class BatteryStatus(
    val optimization: Boolean? = null,
    val backgroundRestricted: Boolean? = null,
    val saver: Boolean? = null,
    val notifications: Boolean? = null,
    val vpn: BatteryVpnStatus? = null,
) {
    companion object {
        suspend fun readDevice(context: Context): BatteryStatus = withContext(Dispatchers.IO) {
            val power = context.getSystemService(PowerManager::class.java)
            val activity = context.getSystemService(ActivityManager::class.java)
            val notification = context.getSystemService(NotificationManager::class.java)
            BatteryStatus(
                optimization = platformCheck("optimization") { power?.isIgnoringBatteryOptimizations(context.packageName)?.not() },
                backgroundRestricted = platformCheck("background") {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) activity?.isBackgroundRestricted else null
                },
                saver = platformCheck("saver") { power?.isPowerSaveMode },
                notifications = platformCheck("notifications") {
                    when {
                        notification == null -> null
                        !notification.areNotificationsEnabled() -> false
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ->
                            (notification.getNotificationChannel(AppConfig.RAY_NG_CHANNEL_ID)
                                ?: notification.getNotificationChannel(AppConfig.LEGACY_RAY_NG_CHANNEL_ID))
                                ?.importance != NotificationManager.IMPORTANCE_NONE
                        else -> true
                    }
                },
            )
        }

        suspend fun readVpn(context: Context): BatteryVpnStatus? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
            return withTimeoutOrNull(1_500) {
                suspendCancellableCoroutine { continuation ->
                    MessageHelper.readBatteryVpnStatus(context) { response ->
                        if (continuation.isActive) continuation.resume(BatteryVpnStatus.decode(response))
                    }
                }
            }
        }

        private fun platformCheck(name: String, read: () -> Boolean?): Boolean? = try {
            read()
        } catch (error: RuntimeException) {
            LogUtil.w(AppConfig.TAG, "Battery status unavailable for $name", error)
            null
        }
    }
}
