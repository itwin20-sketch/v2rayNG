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
    internal val intervalChoices = listOf(0L, 360L, 720L, 1440L, 2880L, 10080L)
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
        context.getSystemService(NotificationManager::class.java)?.cancel(expiryName(subId), 1)
    }

    private fun updateName(id: String) = "${AppConfig.SUBSCRIPTION_UPDATE_TASK_NAME}_$id"

    private fun expiryName(id: String) = "$EXPIRY_CHANNEL:$id"

    private fun scheduleUpdate(context: Context, id: String, item: SubscriptionItem, policy: ExistingPeriodicWorkPolicy) {
        val manager = RemoteWorkManager.getInstance(context)
        if (!item.enabled || !item.autoUpdate || item.url.isBlank()) {
            manager.cancelUniqueWork(updateName(id))
            return
        }
        val interval = item.updateInterval.coerceAtLeast(AppConfig.SUBSCRIPTION_MIN_INTERVAL_MINUTES)
        val delay = if (item.lastUpdated <= 0L) 0 else
            (item.lastUpdated + TimeUnit.MINUTES.toMillis(interval) - System.currentTimeMillis()).coerceAtLeast(0)
        val request = PeriodicWorkRequestBuilder<UpdateTask>(interval, TimeUnit.MINUTES)
            .setInputData(workDataOf(SUB_ID to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .addTag(AppConfig.SUBSCRIPTION_UPDATE_TASK_NAME)
            .build()
        manager.enqueueUniquePeriodicWork(updateName(id), policy, request)
    }

    internal fun syncExpiry(id: String, item: SubscriptionItem, context: Context = AngApplication.application) {
        val manager = RemoteWorkManager.getInstance(context)
        val expires = item.usageInfo?.expire ?: 0L
        if (!item.enabled || item.expiryReminders == false || expires !in 1..253402300799L ||
            expires <= System.currentTimeMillis() / 1000
        ) {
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

    private suspend fun connectedWifi(context: Context): Network? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        return withTimeoutOrNull(3000) {
            callbackFlow {
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) { trySend(network) }
                }
                manager.registerNetworkCallback(request, callback)
                awaitClose { manager.unregisterNetworkCallback(callback) }
            }.first()
        }
    }

    class UpdateTask(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            val id = inputData.getString(SUB_ID) ?: return@withContext Result.failure()
            val item = MmkvManager.decodeSubscription(id) ?: return@withContext Result.success()
            if (!item.enabled || !item.autoUpdate || item.url.isBlank()) return@withContext Result.success()
            val network = if (item.autoUpdateWifiOnly) connectedWifi(applicationContext)
                ?: return@withContext Result.retry() else null
            setProgress(workDataOf(SUB_ID to id))
            val result = AngConfigManager.updateConfigViaSub(SubscriptionCache(id, item), network)
            if (result.successCount > 0) scheduleTests(applicationContext, listOf(id))
            // Periodic work retries failures at its next interval, without advancing lastUpdated.
            Result.success()
        }
    }

    class ExpiryTask(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            val id = inputData.getString(SUB_ID) ?: return@withContext Result.failure()
            val item = MmkvManager.decodeSubscription(id) ?: return@withContext Result.success()
            if (!item.enabled || item.expiryReminders == false) return@withContext Result.success()
            val expires = item.usageInfo?.expire ?: 0L
            val days = expiryThreshold(expires, System.currentTimeMillis() / 1000)
                ?: return@withContext Result.success()
            val key = expiryName(id)
            if (!shouldNotifyExpiry(MmkvManager.decodeSettingsString(key), expires, days)) return@withContext Result.success()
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
            manager.notify(key, 1, NotificationCompat.Builder(context, EXPIRY_CHANNEL)
                .setSmallIcon(R.drawable.ic_relay_status)
                .setContentTitle(title)
                .setContentText(context.resources.getQuantityString(R.plurals.relay_sub_expiry_days, days, days))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .build())
            MmkvManager.encodeSettings(key, "$expires:$days")
            Result.success()
        }
    }
}
