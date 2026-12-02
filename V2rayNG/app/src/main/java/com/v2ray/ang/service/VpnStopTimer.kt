package com.v2ray.ang.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.LogUtil
import java.util.UUID

internal data class VpnStopDeadline(val id: String, val elapsed: Long, val stopToken: String) {
    fun isDue(id: String?, now: Long, stopToken: String): Boolean =
        id == this.id && now >= elapsed && stopToken == this.stopToken

    companion object {
        const val MAX_MINUTES = 1_440
        fun elapsedDeadline(minutes: Int, now: Long): Long? =
            minutes.takeIf { it in 1..MAX_MINUTES }?.let { now + it * 60_000L }
    }
}

/** Main-thread timer owned by the daemon VPN session. Never restored after a daemon restart. */
internal object VpnStopTimer {
    const val ACTION = "relay.vpn.stop-timer"
    private const val REQUEST = 24
    private var deadline: VpnStopDeadline? = null

    fun schedule(context: Context, minutes: Int): Boolean {
        val elapsed = VpnStopDeadline.elapsedDeadline(minutes, SystemClock.elapsedRealtime()) ?: return false
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return false
        val next = VpnStopDeadline(UUID.randomUUID().toString(), elapsed, LauncherManager.manualStopToken())
        try {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, elapsed, pending(context, next))
        } catch (error: RuntimeException) {
            LogUtil.w(AppConfig.TAG, "VPN stop timer scheduling failed (${error.javaClass.simpleName})")
            return false
        }
        deadline?.let { alarms.cancel(pending(context, it)) }
        deadline = next
        publish(context)
        return true
    }

    fun cancel(context: Context) {
        val previous = deadline ?: return
        deadline = null
        context.getSystemService(AlarmManager::class.java)?.cancel(pending(context, previous))
        publish(context)
    }

    fun publish(context: Context) {
        MessageHelper.sendMsg2UI(context, AppConfig.MSG_VPN_STOP_TIMER_STATE, deadline?.elapsed ?: 0L)
    }

    fun expire(context: Context, id: String?) {
        val current = deadline ?: return
        if (!current.isDue(id, SystemClock.elapsedRealtime(), LauncherManager.manualStopToken())) return
        cancel(context)
        LauncherManager.stopService(context)
    }

    private fun pending(context: Context, state: VpnStopDeadline): PendingIntent {
        val intent = Intent(context, VpnPauseReceiver::class.java).setPackage(AppConfig.ANG_PACKAGE)
            .setAction(ACTION)
            .setData(android.net.Uri.Builder().scheme("relay").authority("vpn-stop-timer").appendPath(state.id).build())
        return PendingIntent.getBroadcast(context, REQUEST, intent, PendingIntent.FLAG_IMMUTABLE)
    }
}
