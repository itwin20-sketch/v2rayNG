package com.v2ray.ang.service

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import androidx.core.app.NotificationCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.helper.NotificationHelper
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.google.gson.annotations.SerializedName
import java.util.UUID

internal data class VpnPauseState(
    @SerializedName("token") val token: String,
    @SerializedName("server") val server: String,
    @SerializedName("deadline") val deadline: Long?,
) {
    fun acceptsResume(token: String?, automatic: Boolean, now: Long, startingToken: String? = null): Boolean =
        token == this.token && startingToken != this.token && (!automatic || deadline?.let { now >= it } == true)

    companion object {
        fun permitsStart(pause: VpnPauseState?, token: String?): Boolean = pause?.token == token

        fun supports(minutes: Int) = minutes in setOf(0, 1, 5, 15, 30, 60)

        fun deadline(minutes: Int, now: Long): Long? = minutes.takeIf { it > 0 && supports(it) }
            ?.let { now + it * 60_000L }
    }
}

/** Persisted user intent. All pause/resume commands are handled in the VPN daemon process. */
internal object VpnPause {
    private const val STORAGE_KEY = "relay_vpn_pause"
    internal const val EXTRA_TOKEN = "relay_pause_token"
    internal const val EXTRA_MINUTES = "relay_pause_minutes"
    private const val NOTIFICATION_ID = 7061
    private const val RESUME = "relay.vpn.resume"
    private const val ALARM = "relay.vpn.pause.alarm"
    private const val STOP = "relay.vpn.pause.stop"
    private const val RESTORE = "relay.vpn.pause.restore"

    private var starting: String? = null

    fun current(): VpnPauseState? = MmkvManager.decodeSettingsString(STORAGE_KEY)
        ?.let { JsonUtil.fromJsonSafe(it, VpnPauseState::class.java) }

    fun begin(service: VpnService, server: String, minutes: Int): Boolean {
        if (!VpnPauseState.supports(minutes) || current() != null) return false
        val state = VpnPauseState(UUID.randomUUID().toString(), server,
            VpnPauseState.deadline(minutes, System.currentTimeMillis()))
        if (!MmkvManager.encodeSettings(STORAGE_KEY, JsonUtil.toJson(state))) return false
        show(service, state)
        schedule(service, state)
        MessageHelper.sendMsg2UI(service, AppConfig.MSG_VPN_PAUSE_CHANGED, "")
        return true
    }

    fun requestResume(context: Context, token: String) {
        context.sendBroadcast(command(context, RESUME, token))
    }

    fun requestRestore(context: Context, token: String) {
        context.sendBroadcast(command(context, RESTORE, token))
    }

    fun cancel(context: Context, resumed: Boolean = false) {
        val state = current() ?: return
        MmkvManager.encodeSettings(STORAGE_KEY, null as String?)
        starting = null
        context.getSystemService(AlarmManager::class.java)?.cancel(pending(context, ALARM, state.token, 21))
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        MessageHelper.sendMsg2UI(context, AppConfig.MSG_VPN_PAUSE_CHANGED, resumed)
    }

    fun startFailed(context: Context, token: String) {
        if (starting == token) starting = null
        current()?.takeIf { it.token == token }?.let { show(context, it) }
        MessageHelper.sendMsg2UI(context, AppConfig.MSG_VPN_PAUSE_CHANGED, "")
    }

    private fun schedule(context: Context, state: VpnPauseState) {
        val deadline = state.deadline ?: return
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = pending(context, ALARM, state.token, 21)
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, intent)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, intent)
            }
        } catch (error: SecurityException) {
            LogUtil.w(AppConfig.TAG, "VPN pause alarm unavailable (${error.javaClass.simpleName})")
        }
    }

    private fun show(context: Context, state: VpnPauseState) {
        val notifications = context.getSystemService(NotificationManager::class.java) ?: return
        if (!notifications.areNotificationsEnabled()) return
        val localized = AppLocaleManager.localizedContext(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationHelper.ensureNotificationChannel(localized, AppConfig.RAY_NG_CHANNEL_ID,
                R.string.notification_channel_service, NotificationManager.IMPORTANCE_LOW,
                previousChannelId = AppConfig.LEGACY_RAY_NG_CHANNEL_ID) { setShowBadge(false) }
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(context, NOTIFICATION_ID, Intent(context, MainActivity::class.java), flags)
        val builder = NotificationCompat.Builder(localized, AppConfig.RAY_NG_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_relay_status)
            .setContentTitle(localized.getString(R.string.relay_vpn_paused))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(R.drawable.ic_stop_24dp, localized.getString(R.string.notification_action_stop_v2ray),
                pending(context, STOP, state.token, 22))
            .addAction(R.drawable.ic_relay_status, localized.getString(R.string.relay_vpn_resume),
                pending(context, RESUME, state.token, 23))
        val deadline = state.deadline
        if (deadline != null && deadline > System.currentTimeMillis()) {
            builder.setWhen(deadline).setShowWhen(true).setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setContentText(localized.getString(R.string.relay_vpn_resume_timer))
        } else {
            builder.setShowWhen(false).setContentText(localized.getString(if (deadline == null)
                R.string.relay_vpn_pause_manual else R.string.relay_vpn_resume_ready))
        }
        notifications.notify(NOTIFICATION_ID, builder.build())
    }

    private fun pending(context: Context, action: String, token: String, request: Int): PendingIntent =
        PendingIntent.getBroadcast(context, request, command(context, action, token),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun command(context: Context, action: String, token: String): Intent =
        Intent(context, VpnPauseReceiver::class.java).setPackage(AppConfig.ANG_PACKAGE)
            .setAction(action).setData(Uri.Builder().scheme("relay").authority("vpn-pause").appendPath(token).build())
            .putExtra(EXTRA_TOKEN, token)

    fun process(context: Context, intent: Intent) {
        val state = current() ?: return
        val token = intent.getStringExtra(EXTRA_TOKEN)
        if (token != state.token) return
        when (intent.action) {
            STOP -> LauncherManager.stopService(context)
            RESTORE -> {
                show(context, state)
                schedule(context, state)
            }
            RESUME, ALARM -> {
                val automatic = intent.action == ALARM
                if (!state.acceptsResume(token, automatic, System.currentTimeMillis(), starting)) return
                if (CoreServiceManager.isRunning() && CoreServiceManager.pendingCoreStop() == null) return
                show(context, state)
                starting = state.token
                if (!LauncherManager.startPausedVpn(context, state)) startFailed(context, state.token)
            }
        }
    }
}

class VpnPauseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == VpnStopTimer.ACTION) VpnStopTimer.expire(context, intent.data?.lastPathSegment)
        else VpnPause.process(context, intent)
    }
}
