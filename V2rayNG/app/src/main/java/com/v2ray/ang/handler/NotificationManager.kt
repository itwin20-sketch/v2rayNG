package com.v2ray.ang.handler

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import android.os.SystemClock
import android.text.format.Formatter
import java.util.Locale
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.ProxyTrafficSample
import com.v2ray.ang.dto.ProxyTrafficMeter
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.extension.delay
import com.v2ray.ang.extension.toSpeedString
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.helper.NotificationHelper
import com.v2ray.ang.ui.VpnPauseActivity
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.ui.mobile.main.countryFromProfileFlag
import com.v2ray.ang.ui.mobile.main.serverCountryFlag
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.min

object NotificationManager {
    private const val NOTIFICATION_ID = 1
    private const val NOTIFICATION_PENDING_INTENT_CONTENT = 0
    private const val NOTIFICATION_PENDING_INTENT_STOP_V2RAY = 1
    private const val NOTIFICATION_PENDING_INTENT_OPEN = 2
    private const val NOTIFICATION_PENDING_INTENT_PAUSE = 3
    private const val NOTIFICATION_PENDING_INTENT_PING = 4
    private const val QUERY_INTERVAL_MS = 3000L

    private var lastQueryTime = 0L
    private var mBuilder: NotificationCompat.Builder? = null
    private var speedNotificationJob: Job? = null
    @Volatile
    private var trafficMeter = ProxyTrafficMeter(SystemClock.elapsedRealtimeNanos())
    private var mNotificationManager: NotificationManager? = null
    private var serverName = ""
    private var serverCountry: String? = null
    private var lastLatency: Long? = null
    private var lastSample: ProxyTrafficSample? = null
    private var showRate = true
    private var connected = false
    private var pingStatus: Int? = null

    /**
     * Starts the speed notification.
     * @param currentConfig The current profile configuration.
     */
    @Synchronized
    fun startSpeedNotification() {
        if (MmkvManager.decodeSettingsBool(AppConfig.PREF_SPEED_ENABLED) != true) return
        if (speedNotificationJob != null || CoreServiceManager.isRunning() == false) return

        var lastZeroSpeed = false
        val meter = trafficMeter

        speedNotificationJob = CoroutineScope(Dispatchers.IO).launch {
            while (isActive) {
                lastZeroSpeed = updateSpeedNotificationOnce(lastZeroSpeed, meter)
                delay(QUERY_INTERVAL_MS)
            }
        }
    }

    /**
     * Shows the notification.
     * @param currentConfig The current profile configuration.
     */
    @Synchronized
    fun showNotification(currentConfig: ProfileItem?) {
        val service = getService() ?: return

        // Reset last query time to avoid querying stats too soon after showing the notification
        lastQueryTime = SystemClock.elapsedRealtime()
        serverName = currentConfig?.remarks.orEmpty()
        serverCountry = countryFromProfileFlag(serverName)
        lastLatency = null
        lastSample = null
        showRate = true
        connected = false
        pingStatus = null
        trafficMeter = ProxyTrafficMeter(SystemClock.elapsedRealtimeNanos())
        speedNotificationJob?.cancel()
        speedNotificationJob = null

        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        val startMainIntent = Intent(service, MainActivity::class.java)
        val contentPendingIntent = PendingIntent.getActivity(service, NOTIFICATION_PENDING_INTENT_CONTENT, startMainIntent, flags)

        val stopV2RayIntent = MessageHelper.serviceCommand(AppConfig.MSG_STATE_STOP)
        val stopV2RayPendingIntent = PendingIntent.getBroadcast(service, NOTIFICATION_PENDING_INTENT_STOP_V2RAY, stopV2RayIntent, flags)

        val channelId =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                createNotificationChannel()
            } else {
                // If earlier version channel ID is not used
                // https://developer.android.com/reference/android/support/v4/app/NotificationCompat.Builder.html#NotificationCompat.Builder(android.content.Context)
                ""
            }

        mBuilder = NotificationCompat.Builder(service, channelId)
            .setSmallIcon(R.drawable.ic_relay_status)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent)
            .addAction(
                R.drawable.ic_stop_24dp,
                service.getString(R.string.notification_action_stop_v2ray),
                stopV2RayPendingIntent
            )
            .apply {
                if (service is VpnService) {
                    val pause = PendingIntent.getActivity(service, NOTIFICATION_PENDING_INTENT_PAUSE,
                        Intent(service, VpnPauseActivity::class.java), flags)
                    val ping = PendingIntent.getBroadcast(service, NOTIFICATION_PENDING_INTENT_PING,
                        MessageHelper.serviceCommand(AppConfig.MSG_VPN_NOTIFICATION_PING), flags)
                    addAction(R.drawable.ic_relay_pause, service.getString(R.string.relay_vpn_pause), pause)
                    addAction(R.drawable.ic_relay_ping, service.getString(R.string.relay_notification_ping), ping)
                } else {
                    val open = PendingIntent.getActivity(service, NOTIFICATION_PENDING_INTENT_OPEN, startMainIntent, flags)
                    addAction(R.drawable.ic_nav_servers_24dp, service.getString(R.string.relay_notification_open), open)
                }
            }

        service.startForeground(NOTIFICATION_ID, buildNotification(service))
    }

    /**
     * Fulfills or refreshes the foreground-service contract before a start command can
     * return early. A duplicate startForegroundService call still requires the service
     * to enter foreground state promptly, even when the core is already running.
     */
    @Synchronized
    fun ensureForeground() {
        val service = getService() ?: return
        val notification = buildNotification(service)
        if (notification == null) showNotification(null) else service.startForeground(NOTIFICATION_ID, notification)
    }

    /**
     * Cancels the notification.
     */
    @Synchronized
    fun cancelNotification() {
        getService()?.stopForeground(Service.STOP_FOREGROUND_REMOVE)

        mBuilder = null
        speedNotificationJob?.cancel()
        speedNotificationJob = null
        trafficMeter = ProxyTrafficMeter(SystemClock.elapsedRealtimeNanos())
        mNotificationManager = null
        lastSample = null
    }

    /**
     * Stops the speed notification.
     */
    @Synchronized
    fun stopSpeedNotification() {
        speedNotificationJob?.let {
            it.cancel()
            speedNotificationJob = null
            hideRate()
        }
    }

    /**
     * Creates a notification channel for Android O and above.
     * @return The channel ID.
     */
    @RequiresApi(Build.VERSION_CODES.O)
    private fun createNotificationChannel(): String {
        val channelId = AppConfig.RAY_NG_CHANNEL_ID
        val service = getService() ?: return channelId
        NotificationHelper.ensureNotificationChannel(
            context = service,
            channelId = channelId,
            channelNameRes = R.string.notification_channel_service,
            // Foreground-service notifications must remain visible; LOW is silent but valid.
            importance = NotificationManager.IMPORTANCE_LOW,
            previousChannelId = AppConfig.LEGACY_RAY_NG_CHANNEL_ID,
        ) {
            setShowBadge(false)
            lightColor = Color.DKGRAY
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        return channelId
    }

    @Synchronized
    fun onConnected() {
        connected = true
        render()
    }

    @Synchronized
    fun recordConnectionTest(result: ConnectionTestResult) {
        if (result.delayMillis < 0 || !connected) return
        lastLatency = result.delayMillis
        result.country?.takeIf { it.matches(Regex("[A-Za-z]{2}")) }?.let { serverCountry = it.uppercase(Locale.ROOT) }
        render()
    }

    @Synchronized
    fun onPingStarted() {
        pingStatus = R.string.relay_notification_ping_running
        render()
    }

    @Synchronized
    fun onPingFinished(delay: Long) {
        if (!connected || pingStatus != R.string.relay_notification_ping_running) return
        if (delay >= 0) lastLatency = delay
        pingStatus = if (delay < 0) R.string.relay_notification_ping_failed else null
        render()
    }

    @Synchronized
    private fun hideRate() {
        showRate = false
        render()
    }

    private fun buildNotification(service: Service): Notification? {
        val status = service.getString(if (connected) R.string.connection_connected_tv else R.string.dock_connecting)
        val flag = serverCountry?.takeIf { countryFromProfileFlag(serverName) == null }?.let(::serverCountryFlag)
        val server = listOfNotNull(flag, serverName.takeIf(String::isNotBlank)).joinToString(" ").ifBlank { null }
        val sample = lastSample
        val rate = if (sample != null && showRate) {
            "↓ ${sample.downloadBytesPerSecond.toSpeedString()}   ↑ ${sample.uploadBytesPerSecond.toSpeedString()}"
        } else null
        val totals = sample?.let {
            service.getString(R.string.relay_notification_traffic,
                Formatter.formatShortFileSize(service, it.downloadedBytes),
                Formatter.formatShortFileSize(service, it.uploadedBytes))
        }
        val latency = lastLatency?.let {
            service.getString(R.string.server_test_delay_value, it)
        }
        val probeStatus = pingStatus?.let(service::getString)
        val compact = listOfNotNull(server, probeStatus ?: latency, rate).joinToString(" · ")
        val expanded = listOfNotNull(server, rate, totals, listOfNotNull(probeStatus, latency).joinToString(" · ")
            .takeIf(String::isNotBlank)).joinToString("\n")
        return mBuilder?.setContentTitle(status)?.setContentText(compact)
            ?.setStyle(NotificationCompat.BigTextStyle().bigText(expanded))?.build()
    }

    private fun render() {
        val service = getService() ?: return
        val notification = buildNotification(service) ?: return
        getNotificationManager()?.notify(NOTIFICATION_ID, notification)
    }

    /**
     * Gets the notification manager.
     * @return The notification manager.
     */
    private fun getNotificationManager(): NotificationManager? {
        if (mNotificationManager == null) {
            val service = getService() ?: return null
            mNotificationManager = service.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        }
        return mNotificationManager
    }

    /**
     * Updates the speed notification once.
     * Queries traffic stats, separates proxy and direct, and updates the notification.
     * @param lastZeroSpeed The previous zero speed state.
     * @return The current zero speed state.
     */
    private fun updateSpeedNotificationOnce(lastZeroSpeed: Boolean, meter: ProxyTrafficMeter): Boolean {
        val queryTime = SystemClock.elapsedRealtime()
        val sinceLastQueryIn = (queryTime - lastQueryTime)

        // If the query interval is too short, skip this round to avoid excessive CPU usage
        if (sinceLastQueryIn < QUERY_INTERVAL_MS) {
            LogUtil.w(AppConfig.TAG, "Query interval too short: ${sinceLastQueryIn}ms, skipping")
            return lastZeroSpeed
        }
        var proxyUplink = 0L
        var proxyDownlink = 0L
        var directUplink = 0L
        var directDownlink = 0L

        CoreServiceManager.queryAllOutboundTrafficStats().forEach { stat ->
            when {
                stat.tag == AppConfig.TAG_DIRECT -> {
                    when (stat.direction) {
                        AppConfig.UPLINK -> directUplink += stat.value
                        AppConfig.DOWNLINK -> directDownlink += stat.value
                    }
                }

                // Accumulate stats for all proxy outbounds (including custom subscription tags)
                stat.tag != AppConfig.TAG_BLOCKED -> {
                    when (stat.direction) {
                        AppConfig.UPLINK -> proxyUplink += stat.value
                        AppConfig.DOWNLINK -> proxyDownlink += stat.value
                    }
                }
            }
        }

        val zeroSpeed = proxyUplink + proxyDownlink + directUplink + directDownlink == 0L
        synchronized(this) {
            if (meter !== trafficMeter || !connected) return@synchronized
            getService()?.let { service ->
                val sample = meter.record(proxyDownlink, proxyUplink, sinceLastQueryIn)
                if (sample != lastSample) {
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_PROXY_TRAFFIC_SAMPLE, sample)
                    lastSample = sample
                }
                showRate = true
                if (!zeroSpeed || !lastZeroSpeed) render()
            }
            lastQueryTime = queryTime
        }
        return zeroSpeed
    }

    /**
     * Gets the service instance.
     * @return The service instance.
     */
    private fun getService(): Service? {
        return CoreServiceManager.serviceControl?.get()?.getService()
    }
}
