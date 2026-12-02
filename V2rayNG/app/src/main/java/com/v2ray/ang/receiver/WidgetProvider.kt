package com.v2ray.ang.receiver

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.service.VpnSurfaceState
import com.v2ray.ang.ui.mobile.main.MainActivity

open class WidgetProvider : AppWidgetProvider() {
    protected open val wide = false

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val localized = AppLocaleManager.localizedContext(context)
        val state = VpnSurfaceState.current()
        val views = RemoteViews(context.packageName, R.layout.widget_switch)
        views.setTextViewText(R.id.widget_status, localized.getString(state.label))
        views.setImageViewResource(R.id.image_switch, state.icon)
        views.setContentDescription(R.id.image_switch, localized.getString(state.action))
        val name = if (wide && state == VpnSurfaceState.Connected) CoreServiceManager.getRunningServerName() else ""
        views.setTextViewText(R.id.widget_server, name)
        views.setViewVisibility(R.id.widget_server, if (name.isBlank()) View.GONE else View.VISIBLE)

        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).setPackage(AppConfig.ANG_PACKAGE), flags)
        views.setOnClickPendingIntent(R.id.widget_logo, open)
        val toggle = PendingIntent.getBroadcast(context, 0,
            Intent(context, javaClass).setPackage(AppConfig.ANG_PACKAGE).setAction(AppConfig.BROADCAST_ACTION_WIDGET_CLICK), flags)
        views.setOnClickPendingIntent(R.id.image_switch, toggle)
        appWidgetManager.updateAppWidget(appWidgetIds, views)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            AppConfig.BROADCAST_ACTION_WIDGET_CLICK -> when (VpnSurfaceState.current()) {
                VpnSurfaceState.Connected -> LauncherManager.stopService(context)
                VpnSurfaceState.Paused -> LauncherManager.resumeVpn(context)
                VpnSurfaceState.Disconnected -> LauncherManager.startServiceFromToggle(context)
                VpnSurfaceState.Connecting -> Unit
            }
            AppConfig.BROADCAST_ACTION_ACTIVITY -> when (intent.getIntExtra("key", 0)) {
                AppConfig.MSG_STATE_START_SUCCESS, AppConfig.MSG_STATE_START_FAILURE,
                AppConfig.MSG_STATE_STOP_SUCCESS, AppConfig.MSG_VPN_CONNECTING, AppConfig.MSG_VPN_PAUSE_CHANGED -> {
                    val manager = AppWidgetManager.getInstance(context)
                    onUpdate(context, manager, manager.getAppWidgetIds(ComponentName(context, javaClass)))
                }
            }
        }
    }
}

class WideWidgetProvider : WidgetProvider() {
    override val wide = true
}
