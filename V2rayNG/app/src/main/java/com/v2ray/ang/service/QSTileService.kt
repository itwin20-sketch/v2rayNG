package com.v2ray.ang.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import java.lang.ref.SoftReference

class QSTileService : TileService() {

    override fun attachBaseContext(newBase: Context?) {
        super.attachBaseContext(newBase?.let(AppLocaleManager::localizedContext))
    }

    /**
     * Sets the state of the tile.
     */
    private fun updateState() {
        val tile = qsTile ?: return
        val state = VpnSurfaceState.current()
        tile.icon = Icon.createWithResource(applicationContext, R.drawable.ic_relay_status)
        tile.state = if (state == VpnSurfaceState.Connected) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        val label = getString(R.string.app_name)
        val status = getString(state.label)
        tile.label = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) label else "$label · $status"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val server = CoreServiceManager.getRunningServerName().takeIf {
                state == VpnSurfaceState.Connected && it.isNotBlank()
            }
            tile.subtitle = if (server == null) status else getString(R.string.relay_tile_server, status, server)
        }
        tile.updateTile()
    }

    /**
     * Refer to the official documentation for [registerReceiver](https://developer.android.com/reference/androidx/core/content/ContextCompat#registerReceiver(android.content.Context,android.content.BroadcastReceiver,android.content.IntentFilter,int):
     * `registerReceiver(Context, BroadcastReceiver, IntentFilter, int)`.
     */
    override fun onStartListening() {
        super.onStartListening()

        updateState()
        mMsgReceive = ReceiveMessageHandler(this)
        val mFilter = IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY)
        ContextCompat.registerReceiver(applicationContext, mMsgReceive, mFilter, Utils.receiverFlags())
        MessageHelper.sendMsg2Service(this, AppConfig.MSG_REGISTER_CLIENT, "")
    }

    /**
     * Called when the tile stops listening.
     */
    override fun onStopListening() {
        super.onStopListening()

        try {
            applicationContext.unregisterReceiver(mMsgReceive)
            mMsgReceive = null
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to unregister receiver", e)
        }

    }

    /**
     * Called when the tile is clicked.
     */
    override fun onClick() {
        super.onClick()
        when (VpnSurfaceState.current()) {
            VpnSurfaceState.Connected -> LauncherManager.stopService(this)
            VpnSurfaceState.Paused -> LauncherManager.resumeVpn(this)
            VpnSurfaceState.Disconnected -> LauncherManager.startServiceFromToggle(this)
            VpnSurfaceState.Connecting -> Unit
        }
    }

    private var mMsgReceive: BroadcastReceiver? = null

    private class ReceiveMessageHandler(context: QSTileService) : BroadcastReceiver() {
        var mReference: SoftReference<QSTileService> = SoftReference(context)
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val context = mReference.get()
            when (intent?.getIntExtra("key", 0)) {
                AppConfig.MSG_STATE_RUNNING, AppConfig.MSG_STATE_NOT_RUNNING,
                AppConfig.MSG_STATE_START_SUCCESS, AppConfig.MSG_STATE_START_FAILURE,
                AppConfig.MSG_STATE_STOP_SUCCESS, AppConfig.MSG_VPN_CONNECTING,
                AppConfig.MSG_VPN_PAUSE_CHANGED -> context?.updateState()
            }
        }
    }
}
