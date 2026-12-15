package com.v2ray.ang.handler

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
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

    fun preview(): Boolean = MmkvManager.decodeSettingsBool("relay_ota_preview", false)

    fun setPreview(enabled: Boolean) { MmkvManager.encodeSettings("relay_ota_preview", enabled) }

    private fun channelKey(key: String, preview: Boolean = preview()): String =
        if (preview) "${key}_preview" else key

    fun snapshot(preview: Boolean = preview()): RelayUpdateSnapshot? = MmkvManager.decodeSettingsString(channelKey(SNAPSHOT, preview))
        ?.let { JsonUtil.fromJsonSafe(it, RelayUpdateSnapshot::class.java) }

    fun canCheck(last: Long, now: Long): Boolean = last <= 0 || now < last || now - last >= INTERVAL

    internal fun shouldRefresh(previous: RelayUpdateSnapshot?, now: Long, manual: Boolean): Boolean {
        if (manual || previous == null) return true
        val interval = if (previous.result.hasUpdate) INTERVAL else NO_UPDATE_INTERVAL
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
            val request = PeriodicWorkRequestBuilder<CheckTask>(24, TimeUnit.HOURS)
                .setInitialDelay(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        } else manager.cancelUniqueWork(WORK)
        Unit
    }

    suspend fun check(context: Context, manual: Boolean): RelayUpdateSnapshot? = withContext(Dispatchers.IO) {
        val directory = File(context.filesDir, "relay-update-check")
        val checked = runCheckWhenAvailable(manual) {
            SubscriptionRefreshLock.tryRun(directory, WORK) {
                val preview = preview()
                val previous = snapshot(preview)
                val now = System.currentTimeMillis()
                if (!manual && (!automatic() || !shouldRefresh(previous, now, manual))) {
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
            check(applicationContext, manual = false)
            return Result.success()
        }
    }
}
