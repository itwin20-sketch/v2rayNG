package com.v2ray.ang.handler

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkQuery
import androidx.work.WorkerParameters
import androidx.work.multiprocess.RemoteWorkManager
import androidx.work.workDataOf
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.SubscriptionUpdateMessage
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.helper.MessageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

object SubscriptionUpdater {
    internal val intervalChoices = listOf(0L, 360L, 720L, 1440L, 4320L, 10080L)
    internal const val INHERIT_INTERVAL = -1L
    private const val SUB_ID = "subId"
    private const val EXPIRY_CHANNEL = "relay_subscription_expiry"

    internal suspend fun runningUpdates(context: Context): Set<String> {
        val query = WorkQuery.Builder.fromStates(listOf(WorkInfo.State.RUNNING))
            .addTags(listOf(AppConfig.SUBSCRIPTION_UPDATE_TASK_NAME))
            .build()
        return runInterruptible(Dispatchers.IO) {
            RemoteWorkManager.getInstance(context).getWorkInfos(query).get(4, TimeUnit.SECONDS)
                .mapNotNull { it.progress.getString(SUB_ID) }.toSet()
        }
    }

    fun sync(context: Context = AngApplication.application, forceReschedule: Boolean = false) {
        val policy = if (forceReschedule) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP
        MmkvManager.decodeSubscriptions().forEach { sub ->
            scheduleUpdate(context, sub.guid, sub.subscription, policy)
            syncExpiry(sub.guid, sub.subscription, context)
        }
    }

    internal fun syncInherited(context: Context) {
        MmkvManager.decodeSubscriptions().filter { it.subscription.inheritUpdateInterval }.forEach {
            scheduleUpdate(context, it.guid, it.subscription, ExistingPeriodicWorkPolicy.UPDATE)
        }
    }

    fun syncOne(context: Context = AngApplication.application, subId: String) {
        val item = MmkvManager.decodeSubscription(subId) ?: return
        scheduleUpdate(context, subId, item, ExistingPeriodicWorkPolicy.UPDATE)
        syncExpiry(subId, item, context)
    }

    fun cancelOne(context: Context = AngApplication.application, subId: String) {
        val work = RemoteWorkManager.getInstance(context)
        work.cancelUniqueWork(updateName(subId))
        work.cancelUniqueWork(expiryName(subId))
        MmkvManager.encodeSettings(expiryName(subId), null as String?)
        MmkvManager.encodeSettings(trafficKey(subId), null as String?)
        context.getSystemService(NotificationManager::class.java)?.cancel(expiryName(subId), 2)
        context.getSystemService(NotificationManager::class.java)?.cancel(expiryName(subId), 1)
    }

    private fun updateName(id: String) = "${AppConfig.SUBSCRIPTION_UPDATE_TASK_NAME}_$id"

    private fun expiryName(id: String) = "$EXPIRY_CHANNEL:$id"

    private fun trafficKey(id: String) = "${expiryName(id)}:traffic"

    internal fun globalInterval(): Long =
        MmkvManager.decodeSettingsString(AppConfig.PREF_RELAY_SUB_INTERVAL)?.toLongOrNull() ?: 0L

    internal fun effectiveInterval(item: SubscriptionItem, common: Long = if (item.inheritUpdateInterval) globalInterval() else 0L): Long =
        when {
            item.inheritUpdateInterval -> common.takeIf(intervalChoices::contains) ?: 0L
            item.autoUpdate -> item.updateInterval.coerceAtLeast(AppConfig.SUBSCRIPTION_MIN_INTERVAL_MINUTES)
            else -> 0L
        }

    private fun scheduleUpdate(context: Context, id: String, item: SubscriptionItem, policy: ExistingPeriodicWorkPolicy) {
        val manager = RemoteWorkManager.getInstance(context)
        val interval = effectiveInterval(item)
        if (!item.enabled || interval == 0L || item.url.isBlank()) {
            manager.cancelUniqueWork(updateName(id))
            return
        }
        val delay = if (item.lastUpdated <= 0L) 0 else
            (item.lastUpdated + TimeUnit.MINUTES.toMillis(interval) - System.currentTimeMillis()).coerceAtLeast(0)
        val constraints = Constraints.Builder()
        val exactWifi = item.autoUpdateWifiOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        if (item.autoUpdateWifiOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            constraints.setRequiredNetworkRequest(wifiRequest(), NetworkType.CONNECTED)
        } else {
            constraints.setRequiredNetworkType(NetworkType.CONNECTED)
        }
        val request = PeriodicWorkRequestBuilder<UpdateTask>(interval, TimeUnit.MINUTES)
            .setInputData(workDataOf(SUB_ID to id))
            .setConstraints(constraints.build())
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .addTag(AppConfig.SUBSCRIPTION_UPDATE_TASK_NAME)
            .build()
        // UPDATE migrates existing Wi-Fi-only jobs without resetting their cadence.
        manager.enqueueUniquePeriodicWork(updateName(id), if (exactWifi) ExistingPeriodicWorkPolicy.UPDATE else policy, request)
    }

    internal fun syncExpiry(id: String, item: SubscriptionItem, context: Context = AngApplication.application) {
        val manager = RemoteWorkManager.getInstance(context)
        val expires = item.usageInfo?.expire ?: 0L
        val monitorExpiry = item.expiryReminders != false && expires in 1..253402300799L &&
            expires > System.currentTimeMillis() / 1000
        val monitorTraffic = item.lowTrafficReminder && item.usageInfo?.remainingBytes != null
        val notifications = context.getSystemService(NotificationManager::class.java)
        if (!item.enabled || !monitorExpiry) notifications?.cancel(expiryName(id), 1)
        if (!item.enabled || !monitorTraffic) notifications?.cancel(expiryName(id), 2)
        if (!item.enabled || (!monitorExpiry && !monitorTraffic)) {
            manager.cancelUniqueWork(expiryName(id))
            context.getSystemService(NotificationManager::class.java)?.cancel(expiryName(id), 1)
            return
        }
        val request = PeriodicWorkRequestBuilder<ExpiryTask>(6, TimeUnit.HOURS)
            .setInputData(workDataOf(SUB_ID to id))
            .build()
        manager.enqueueUniquePeriodicWork(expiryName(id), ExistingPeriodicWorkPolicy.KEEP, request)
    }

    internal fun expiryThreshold(expires: Long, now: Long): Int? {
        if (expires !in 1..253402300799L || expires <= now) return null
        return listOf(1, 3, 7).firstOrNull { expires - now <= it * 86_400L }
    }

    internal fun shouldNotifyExpiry(previous: String?, expires: Long, days: Int): Boolean {
        val saved = previous?.split(':').orEmpty()
        return saved.firstOrNull()?.toLongOrNull() != expires ||
            (saved.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE) > days
    }

    internal fun scheduleTests(context: Context, ids: List<String>) {
        if (ids.isEmpty() || !MmkvManager.decodeSettingsBool(AppConfig.PREF_AUTO_TEST_AFTER_UPDATE_SUBSCRIPTION)) return
        MessageHelper.sendMsg2SubscriptionService(
            context, SubscriptionUpdateMessage(AppConfig.MSG_SUB_UPDATE_START, false, ids, testOnly = true),
        )
    }

    private fun wifiRequest(): NetworkRequest = NetworkRequest.Builder()
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        .build()

    internal fun usableForAutoUpdate(wifiOnly: Boolean, validated: Boolean, physicalWifi: Boolean): Boolean =
        validated && (!wifiOnly || physicalWifi)

    private fun NetworkCapabilities?.usableForAutoUpdate(wifiOnly: Boolean): Boolean =
        this != null && usableForAutoUpdate(
            wifiOnly,
            hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN),
        )

    private suspend fun connectedWifi(manager: ConnectivityManager): Network? {
        return withTimeoutOrNull(3000) {
            callbackFlow {
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                        if (capabilities.usableForAutoUpdate(wifiOnly = true)) trySend(network)
                    }
                }
                manager.registerNetworkCallback(wifiRequest(), callback)
                awaitClose { manager.unregisterNetworkCallback(callback) }
            }.first()
        }
    }

    class UpdateTask(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            val lease = RelayBackupRestore.enterBackground(applicationContext) ?: return@withContext Result.retry()
            lease.use {
                val id = inputData.getString(SUB_ID) ?: return@withContext Result.failure()
                val item = MmkvManager.decodeSubscription(id) ?: return@withContext Result.success()
                if (!item.enabled || effectiveInterval(item) == 0L || item.url.isBlank()) return@withContext Result.success()
                val connectivity = applicationContext.getSystemService(ConnectivityManager::class.java)
                    ?: return@withContext Result.success()
                val updateNetwork = if (item.autoUpdateWifiOnly) {
                    val assigned = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) network else null
                    assigned?.takeIf { connectivity.getNetworkCapabilities(it).usableForAutoUpdate(wifiOnly = true) }
                        ?: connectedWifi(connectivity)
                        ?: return@withContext Result.success()
                } else {
                    val active = connectivity.activeNetwork ?: return@withContext Result.success()
                    if (!connectivity.getNetworkCapabilities(active).usableForAutoUpdate(wifiOnly = false)) {
                        return@withContext Result.success()
                    }
                    null
                }
                setProgress(workDataOf(SUB_ID to id))
                val result = AngConfigManager.updateConfigViaSub(SubscriptionCache(id, item), updateNetwork)
                if (result.successCount > 0) scheduleTests(applicationContext, listOf(id))
                // Periodic work retries failures at its next interval, without advancing lastUpdated.
                Result.success()
            }
        }
    }

    class ExpiryTask(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            val lease = RelayBackupRestore.enterBackground(applicationContext) ?: return@withContext Result.retry()
            lease.use {
                val id = inputData.getString(SUB_ID) ?: return@withContext Result.failure()
                val item = MmkvManager.decodeSubscription(id)
                val expires = item?.usageInfo?.expire ?: 0L
                val now = System.currentTimeMillis() / 1000
                val key = expiryName(id)
                if (item?.enabled != true) return@withContext Result.success()
                val usage = item.usageInfo
                val remaining = usage?.remainingBytes
                val monitorTraffic = item.lowTrafficReminder && remaining != null
                if (item.expiryReminders == false || expires !in (now + 1)..253402300799L) {
                    applicationContext.getSystemService(NotificationManager::class.java)?.cancel(key, 1)
                    if (!monitorTraffic) {
                        RemoteWorkManager.getInstance(applicationContext).cancelUniqueWork(key)
                        return@withContext Result.success()
                    }
                }
                val days = expiryThreshold(expires, now).takeIf { item.expiryReminders != false }
                val notifyExpiry = days != null && shouldNotifyExpiry(MmkvManager.decodeSettingsString(key), expires, days)
                val trafficKey = trafficKey(id)
                val quotaCycle = usage?.let { "${it.expire}:${it.total}" }
                val lowTraffic = monitorTraffic && remaining != null && usage != null && remaining <= usage.total / 10
                val notifyTraffic = lowTraffic && quotaCycle != MmkvManager.decodeSettingsString(trafficKey)
                if (!notifyExpiry && !notifyTraffic) return@withContext Result.success()
                val context = AppLocaleManager.localizedContext(applicationContext)
                val manager = context.getSystemService(NotificationManager::class.java) ?: return@withContext Result.success()
                if (!manager.areNotificationsEnabled()) return@withContext Result.success()
                val title = context.getString(R.string.relay_sub_expiry_title)
                if (Build.VERSION.SDK_INT >= 26) {
                    manager.createNotificationChannel(NotificationChannel(EXPIRY_CHANNEL, title, NotificationManager.IMPORTANCE_DEFAULT))
                    if (manager.getNotificationChannel(EXPIRY_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
                        return@withContext Result.success()
                    }
                }
                fun notify(number: Int, heading: String, message: String) {
                    manager.notify(key, number, NotificationCompat.Builder(context, EXPIRY_CHANNEL)
                        .setSmallIcon(R.drawable.ic_relay_status)
                        .setContentTitle(heading)
                        .setContentText(message)
                        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                        .setAutoCancel(true)
                        .build())
                }
                if (notifyExpiry && days != null) {
                    notify(1, title, context.resources.getQuantityString(R.plurals.relay_sub_expiry_days, days, days))
                    MmkvManager.encodeSettings(key, "$expires:$days")
                }
                if (notifyTraffic) {
                    notify(2, context.getString(R.string.relay_sub_traffic_alert), context.getString(R.string.relay_sub_low_traffic_message))
                    MmkvManager.encodeSettings(trafficKey, quotaCycle)
                }
                Result.success()
            }
        }
    }
}
