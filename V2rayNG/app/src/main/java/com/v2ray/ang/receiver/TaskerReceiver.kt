package com.v2ray.ang.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.TaskerCommandAuthorization
import com.v2ray.ang.util.LogUtil

class TaskerReceiver : BroadcastReceiver() {

    /**
     * This method is called when the BroadcastReceiver is receiving an Intent broadcast.
     * It retrieves the bundle from the intent and checks the switch and guid values.
     * Depending on the switch value, it starts or stops the V2Ray service.
     *
     * @param context The Context in which the receiver is running.
     * @param intent The Intent being received.
     */
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TaskerCommandAuthorization.FIRE_ACTION) return
        try {
            val bundle = intent.getBundleExtra(AppConfig.TASKER_EXTRA_BUNDLE) ?: return
            if (!bundle.containsKey(AppConfig.TASKER_EXTRA_BUNDLE_SWITCH)) return
            val start = bundle.getBoolean(AppConfig.TASKER_EXTRA_BUNDLE_SWITCH)
            val guid = bundle.getString(AppConfig.TASKER_EXTRA_BUNDLE_GUID) ?: return
            if (!TaskerCommandAuthorization.verify(start, guid, bundle.getByteArray(TaskerCommandAuthorization.PROOF))) return

            if (start) {
                if (guid == AppConfig.TASKER_DEFAULT_GUID) {
                    LauncherManager.startServiceFromToggle(context)
                } else if (MmkvManager.decodeServerConfig(guid) != null) {
                    LauncherManager.startService(context, guid)
                }
            } else {
                LauncherManager.stopService(context)
            }
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "Tasker command rejected (${e.javaClass.simpleName})")
        }
    }
}
