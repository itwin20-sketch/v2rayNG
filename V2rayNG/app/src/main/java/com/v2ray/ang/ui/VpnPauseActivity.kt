package com.v2ray.ang.ui

import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.helper.MessageHelper

/** Confirmation surface opened directly by the notification's PendingIntent. */
class VpnPauseActivity : AppCompatActivity() {
    private var selected = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val durations = listOf(1, 5, 15, 0)
        val options = arrayOf(
            getString(R.string.relay_vpn_pause_one),
            getString(R.string.relay_vpn_pause_five),
            getString(R.string.relay_vpn_pause_fifteen),
            getString(R.string.relay_vpn_pause_manual),
        )
        selected = savedInstanceState?.getInt("choice")?.coerceIn(options.indices) ?: 0
        AlertDialog.Builder(this)
            .setTitle(R.string.relay_vpn_pause_warning)
            .setSingleChoiceItems(options, selected) { _, index -> selected = index }
            .setPositiveButton(R.string.relay_vpn_pause) { _, _ ->
                MessageHelper.sendMsg2Service(this, AppConfig.MSG_VPN_PAUSE, durations[selected])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { finish() }
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("choice", selected)
    }
}
