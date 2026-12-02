package com.v2ray.ang.handler

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.multiprocess.RemoteWorkManager
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

internal data class RelayUpdateSnapshot(val checkedAt: Long, val result: CheckUpdateResult)

internal object RelayUpdateSchedule {
    private const val WORK = "relay_release_check"
    private const val AUTOMATIC = "relay_ota_automatic"
    private const val SNAPSHOT = "relay_ota_check_v1"
    private const val SKIPPED = "relay_ota_skip"
    private const val LATER = "relay_ota_later"
    private const val BANNER_DISMISSED = "relay_ota_banner_dismissed"
    internal const val INTERVAL = 86_400_000L
    private const val NO_UPDATE_INTERVAL = 21_600_000L

    fun automatic(): Boolean = MmkvManager.decodeSettingsBool(AUTOMATIC, true)

    fun snapshot(): RelayUpdateSnapshot? = MmkvManager.decodeSettingsString(SNAPSHOT)
        ?.let { JsonUtil.fromJsonSafe(it, RelayUpdateSnapshot::class.java) }

    fun canCheck(last: Long, now: Long): Boolean = last <= 0 || now < last || now - last >= INTERVAL

    internal fun shouldRefresh(previous: RelayUpdateSnapshot?, now: Long, manual: Boolean): Boolean {
        if (manual || previous == null) return true
        val interval = if (previous.result.hasUpdate) INTERVAL else NO_UPDATE_INTERVAL
        val age = now - previous.checkedAt
        return previous.checkedAt <= 0 || age < 0 || age >= interval
    }

    fun skipped(): String? = MmkvManager.decodeSettingsString(SKIPPED)

    fun skip(version: String) { MmkvManager.encodeSettings(SKIPPED, version) }

    fun later(version: String) {
        MmkvManager.encodeSettings(LATER, "$version:${System.currentTimeMillis()}")
    }

    fun dismissBanner(version: String) {
        MmkvManager.encodeSettings(BANNER_DISMISSED, version)
    }

    fun banner(snapshot: RelayUpdateSnapshot?, installed: String): CheckUpdateResult? =
        visibleBanner(offer(snapshot, installed), MmkvManager.decodeSettingsString(BANNER_DISMISSED))

    internal fun visibleBanner(update: CheckUpdateResult?, dismissed: String?): CheckUpdateResult? =
        update?.takeIf { it.hasUpdate && it.latestVersion != null && it.latestVersion != dismissed }

    fun offer(snapshot: RelayUpdateSnapshot?, installed: String): CheckUpdateResult? {
        if (!automatic()) return null
        val result = snapshot?.result?.takeIf { it.hasUpdate } ?: return null
        val version = result.latestVersion ?: return null
        if (version == skipped() || !UpdateCheckerManager.newerVersion(version, installed)) return null
        val later = MmkvManager.decodeSettingsString(LATER).orEmpty()
        val last = later.substringAfter(':', "").toLongOrNull() ?: 0
        return result.takeIf { !later.startsWith("$version:") || canCheck(last, System.currentTimeMillis()) }
    }

    suspend fun sync(context: Context, enabled: Boolean? = null) = withContext(Dispatchers.IO) {
        if (enabled != null) MmkvManager.encodeSettings(AUTOMATIC, enabled)
        val manager = RemoteWorkManager.getInstance(context)
        if (automatic()) {
            val request = PeriodicWorkRequestBuilder<CheckTask>(24, TimeUnit.HOURS)
                .setInitialDelay(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        } else manager.cancelUniqueWork(WORK)
        Unit
    }

    suspend fun check(context: Context, manual: Boolean): RelayUpdateSnapshot? = withContext(Dispatchers.IO) {
        SubscriptionRefreshLock.tryRun(File(context.filesDir, "relay-update-check"), WORK) {
            val previous = snapshot()
            val now = System.currentTimeMillis()
            if (!manual && (!automatic() || !shouldRefresh(previous, now, manual))) return@tryRun previous ?: RelayUpdateSnapshot(0, CheckUpdateResult(false))
            val result = try {
                UpdateCheckerManager.findUpdate(context, skipped(), manual)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.w(AppConfig.TAG, "RELAY release check failed (${error.javaClass.simpleName})")
                CheckUpdateResult(false, error = "failed")
            }
            RelayUpdateSnapshot(now, result).also { MmkvManager.encodeSettings(SNAPSHOT, JsonUtil.toJson(it)) }
        }?.takeIf { it.checkedAt > 0 } ?: snapshot()
    }

    class CheckTask(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
        override suspend fun doWork(): Result {
            check(applicationContext, manual = false)
            return Result.success()
        }
    }
}
