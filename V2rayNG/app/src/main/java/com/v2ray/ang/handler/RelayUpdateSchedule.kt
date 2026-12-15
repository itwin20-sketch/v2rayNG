package com.v2ray.ang.handler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.multiprocess.RemoteWorkManager
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.dto.offerKey
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import androidx.work.BackoffPolicy
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

internal data class RelayUpdateSnapshot(
    val checkedAt: Long,
    val result: CheckUpdateResult,
    val installedCode: Int = BuildConfig.VERSION_CODE,
)

internal object RelayUpdateSchedule {
    private const val WORK = "relay_release_check"
    private const val AUTOMATIC = "relay_ota_automatic"
    private const val SNAPSHOT = "relay_ota_check_v1"
    private const val SKIPPED = "relay_ota_skip"
    private const val LATER = "relay_ota_later"
    private const val BANNER_DISMISSED = "relay_ota_banner_dismissed"
    internal const val INTERVAL = 86_400_000L
    private const val RECOVERY_WORK = "relay_release_check_recovery"
    private const val INTERVAL_HOURS = 6L
    private const val RETRY_MINUTES = 5L
    private const val FOREGROUND_CACHE_INTERVAL = 30 * 60_000L
    private const val UPDATE_CACHE_INTERVAL = INTERVAL_HOURS * 3_600_000L
    private const val FAILED_CACHE_INTERVAL = RETRY_MINUTES * 60_000L

    private fun changesAction(context: Context) = "${context.packageName}.OTA_RESULT_CHANGED"

    fun changes(context: Context) = callbackFlow {
        val action = changesAction(context)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == action) trySend(Unit)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(Unit)
        awaitClose { context.unregisterReceiver(receiver) }
    }.conflate()

    private fun connected() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()


    fun automatic(): Boolean = MmkvManager.decodeSettingsBool(AUTOMATIC, true)

    fun preview(): Boolean = MmkvManager.decodeSettingsBool("relay_ota_preview", false)

    fun setPreview(enabled: Boolean) { MmkvManager.encodeSettings("relay_ota_preview", enabled) }

    private fun channelKey(key: String, preview: Boolean = preview()): String =
        if (preview) "${key}_preview" else key

    fun snapshot(preview: Boolean = preview()): RelayUpdateSnapshot? = MmkvManager.decodeSettingsString(channelKey(SNAPSHOT, preview))
        ?.let { JsonUtil.fromJsonSafe(it, RelayUpdateSnapshot::class.java) }

    fun canCheck(last: Long, now: Long): Boolean = last <= 0 || now < last || now - last >= INTERVAL

    internal fun shouldRefresh(
        previous: RelayUpdateSnapshot?, now: Long, manual: Boolean, foreground: Boolean = false,
    ): Boolean {
        if (manual || previous == null || previous.installedCode != BuildConfig.VERSION_CODE) return true
        val interval = when {
            previous.result.error == "failed" -> FAILED_CACHE_INTERVAL
            foreground -> FOREGROUND_CACHE_INTERVAL
            else -> UPDATE_CACHE_INTERVAL
        }
        val age = now - previous.checkedAt
        return previous.checkedAt <= 0 || age < 0 || age >= interval
    }

    fun skipped(preview: Boolean = preview()): String? = MmkvManager.decodeSettingsString(channelKey(SKIPPED, preview))

    fun skip(version: String) { MmkvManager.encodeSettings(channelKey(SKIPPED), version) }

    fun later(version: String) {
        MmkvManager.encodeSettings(channelKey(LATER), "$version:${System.currentTimeMillis()}")
    }

    fun dismissBanner(version: String) {
        MmkvManager.encodeSettings(channelKey(BANNER_DISMISSED), version)
    }

    fun banner(snapshot: RelayUpdateSnapshot?, installed: String): CheckUpdateResult? =
        visibleBanner(offer(snapshot, installed), MmkvManager.decodeSettingsString(channelKey(BANNER_DISMISSED)))

    internal fun visibleBanner(update: CheckUpdateResult?, dismissed: String?): CheckUpdateResult? =
        update?.takeIf { it.hasUpdate && it.offerKey != null && it.offerKey != dismissed }

    fun offer(snapshot: RelayUpdateSnapshot?, installed: String): CheckUpdateResult? {
        if (!automatic()) return null
        val result = snapshot?.result?.takeIf { it.hasUpdate } ?: return null
        val version = result.latestVersion ?: return null
        val key = result.offerKey ?: return null
        if (key == skipped() || !UpdateCheckerManager.eligibleUpgrade(version, result.versionCode, installed, BuildConfig.VERSION_CODE.toLong())) return null
        val later = MmkvManager.decodeSettingsString(channelKey(LATER)).orEmpty()
        val last = later.substringAfter(':', "").toLongOrNull() ?: 0
        return result.takeIf { !later.startsWith("$key:") || canCheck(last, System.currentTimeMillis()) }
    }

    suspend fun sync(context: Context, enabled: Boolean? = null) = withContext(Dispatchers.IO) {
        if (enabled != null) MmkvManager.encodeSettings(AUTOMATIC, enabled)
        val manager = RemoteWorkManager.getInstance(context)
        if (automatic()) {
            val request = PeriodicWorkRequestBuilder<CheckTask>(INTERVAL_HOURS, TimeUnit.HOURS)
                .setInitialDelay(INTERVAL_HOURS, TimeUnit.HOURS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_MINUTES, TimeUnit.MINUTES)
                .setConstraints(connected()).build()
            manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
        } else {
            manager.cancelUniqueWork(WORK)
            manager.cancelUniqueWork(RECOVERY_WORK)
        }
        Unit
    }

    suspend fun checkOnForeground(context: Context) {
        val result = check(context, manual = false, foreground = true)
        if (result?.result?.error != "failed") return
        withContext(Dispatchers.IO) {
            if (!automatic()) return@withContext
            val recovery = OneTimeWorkRequestBuilder<CheckTask>()
                .setInitialDelay(RETRY_MINUTES, TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_MINUTES, TimeUnit.MINUTES)
                .setConstraints(connected()).build()
            RemoteWorkManager.getInstance(context).enqueueUniqueWork(RECOVERY_WORK, ExistingWorkPolicy.KEEP, recovery)
        }
    }

    suspend fun check(
        context: Context, manual: Boolean, foreground: Boolean = false,
    ): RelayUpdateSnapshot? = withContext(Dispatchers.IO) {
        val directory = File(context.filesDir, "relay-update-check")
        val checked = runCheckWhenAvailable(manual) {
            SubscriptionRefreshLock.tryRun(directory, WORK) {
                val preview = preview()
                val previous = snapshot(preview)
                val now = System.currentTimeMillis()
                if (!manual && (!automatic() || !shouldRefresh(previous, now, manual, foreground))) {
                    return@tryRun previous ?: RelayUpdateSnapshot(0, CheckUpdateResult(false))
                }
                val result = try {
                    UpdateCheckerManager.findUpdate(context, skipped(preview), manual, preview)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    LogUtil.w(AppConfig.TAG, "RELAY release check failed (${error.javaClass.simpleName})")
                    CheckUpdateResult(false, error = "failed")
                }
                RelayUpdateSnapshot(now, result).also {
                    MmkvManager.encodeSettings(channelKey(SNAPSHOT, preview), JsonUtil.toJson(it))
                    context.sendBroadcast(Intent(changesAction(context)).setPackage(context.packageName))
                }.takeIf { preview == preview() } ?: RelayUpdateSnapshot(0, CheckUpdateResult(false))
            }
        }
        val cached = checked?.takeIf { it.checkedAt > 0 } ?: snapshot()
        if (checked == null && manual) {
            cached?.takeIf { it.result.hasUpdate }
                ?: RelayUpdateSnapshot(cached?.checkedAt ?: 0, CheckUpdateResult(false, error = "busy"))
        } else cached
    }

    internal suspend fun <T : Any> runCheckWhenAvailable(
        manual: Boolean,
        wait: suspend () -> Unit = { delay(250) },
        check: () -> T?,
    ): T? {
        check()?.let { return it }
        if (!manual) return null
        repeat(40) {
            wait()
            check()?.let { return it }
        }
        return null
    }

    class CheckTask(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
        override suspend fun doWork(): Result {
            val checked = check(applicationContext, manual = false)
            return if (automatic() && checked?.result?.error == "failed" && runAttemptCount < 2) {
                Result.retry()
            } else Result.success()
        }
    }
}
