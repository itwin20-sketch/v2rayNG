package com.v2ray.ang.ui.mobile

import android.content.Context
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import com.v2ray.ang.R
import com.v2ray.ang.handler.AppNotificationManager
import com.v2ray.ang.handler.AppNotificationType

internal fun Context.openRelayBrowserTool(url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        selector = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
    }
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        AppNotificationManager.show(getString(R.string.relay_tool_no_browser), AppNotificationType.ERROR)
    }
}
