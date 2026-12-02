package com.v2ray.ang.receiver

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.Icon
import androidx.compose.ui.graphics.toArgb
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.compose.ThemeManager
import com.v2ray.ang.ui.mobile.compose.baseGlassPalette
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
    protected open val small = false

    companion object {
        private const val REFRESH = "relay.widget.refresh"

        internal fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            listOf(WidgetProvider::class.java, WideWidgetProvider::class.java, MiniWidgetProvider::class.java).forEach { provider ->
                val ids = manager.getAppWidgetIds(ComponentName(context, provider))
                if (ids.isNotEmpty()) {
                    context.sendBroadcast(Intent(context, provider).setPackage(AppConfig.ANG_PACKAGE).setAction(REFRESH)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids))
                }
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, options: android.os.Bundle,
    ) {
        onUpdate(context, manager, intArrayOf(id))
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val localized = AppLocaleManager.localizedContext(context)
        val state = VpnSurfaceState.current()
        val views = RemoteViews(context.packageName, if (small) R.layout.widget_mini else R.layout.widget_switch)
        val label = if (!small) state.label else when (state) {
            VpnSurfaceState.Connected -> R.string.relay_widget_on
            VpnSurfaceState.Disconnected -> R.string.relay_widget_off
            VpnSurfaceState.Paused -> R.string.relay_widget_paused_short
            VpnSurfaceState.Connecting -> R.string.relay_widget_starting_short
        }
        views.setTextViewText(R.id.widget_status, localized.getString(label))
        val scale = ThemeManager.readFontSize().multiplier
        val unit = android.util.TypedValue.COMPLEX_UNIT_SP
        views.setTextViewTextSize(R.id.widget_status, unit, (if (small) 10f else 11f) * scale)
        if (!small) views.setTextViewTextSize(R.id.widget_server, unit, 11f * scale)
        val dark = when (MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT)) {
            "1" -> false
            "2" -> true
            else -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        val palette = baseGlassPalette(dark)
        val power = ThemeManager.readAccent().color(dark)
        views.setImageViewIcon(R.id.image_switch, Icon.createWithResource(context, R.drawable.ic_relay_power).setTint(power.toArgb()))
        views.setInt(R.id.widget_root, "setBackgroundResource",
            if (dark) R.drawable.relay_widget_background_dark else R.drawable.relay_widget_background_light)
        if (!small) views.setTextColor(R.id.widget_server, palette.secondary.toArgb())
        views.setContentDescription(R.id.widget_status, localized.getString(state.label))
        views.setContentDescription(R.id.image_switch, localized.getString(state.action))
        val name = if (wide && state == VpnSurfaceState.Connected) CoreServiceManager.getRunningServerName() else ""
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        if (!small) {
            views.setTextViewText(R.id.widget_server, name)
            views.setViewVisibility(R.id.widget_server, if (name.isBlank()) View.GONE else View.VISIBLE)
            val open = PendingIntent.getActivity(context, 0,
                Intent(context, MainActivity::class.java).setPackage(AppConfig.ANG_PACKAGE), flags)
            views.setOnClickPendingIntent(R.id.widget_logo, open)
        }
        val stateText = if (state == VpnSurfaceState.Connected) palette.connected else palette.foreground
        views.setTextColor(R.id.widget_status, stateText.toArgb())
        val toggle = PendingIntent.getBroadcast(context, 0,
            Intent(context, javaClass).setPackage(AppConfig.ANG_PACKAGE).setAction(AppConfig.BROADCAST_ACTION_WIDGET_CLICK), flags)
        views.setOnClickPendingIntent(R.id.image_switch, toggle)
        appWidgetManager.updateAppWidget(appWidgetIds, views)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            REFRESH -> {
                val manager = AppWidgetManager.getInstance(context)
                onUpdate(context, manager, intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS) ?:
                    manager.getAppWidgetIds(ComponentName(context, javaClass)))
            }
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
                    onUpdate(context, manager, intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS) ?:
                    manager.getAppWidgetIds(ComponentName(context, javaClass)))
                }
            }
        }
    }
}

class WideWidgetProvider : WidgetProvider() {
    override val wide = true
}


class MiniWidgetProvider : WidgetProvider() {
    override val small = true
}
