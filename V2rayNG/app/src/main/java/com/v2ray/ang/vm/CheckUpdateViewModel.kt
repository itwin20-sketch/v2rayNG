package com.v2ray.ang.vm

import android.app.Application
import android.net.Uri
import com.v2ray.ang.handler.RelayOtaTrace
import android.os.SystemClock
import com.v2ray.ang.handler.RelayDownloadEstimate
import com.v2ray.ang.handler.RelayDownloadRate
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.dto.offerKey
import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.handler.RelayUpdateSchedule
import com.v2ray.ang.handler.RelayUpdateSnapshot
import kotlinx.coroutines.flow.StateFlow
import com.v2ray.ang.handler.UpdateCheckerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal enum class RelayDownloadPhase { Idle, Downloading, Failed, Ready }

internal fun relayDownloadPhase(download: RelayDownload?, version: String): RelayDownloadPhase = when {
    download == null || download.version != version -> RelayDownloadPhase.Idle
    download.error != null -> RelayDownloadPhase.Failed
    download.file != null -> RelayDownloadPhase.Ready
    else -> RelayDownloadPhase.Downloading
}

internal data class RelayDownload(
    val loaded: Long = 0,
    val total: Long = -1,
    val file: File? = null,
    val error: String? = null,
    val version: String? = null,
    val estimate: RelayDownloadEstimate? = null,
)

class CheckUpdateViewModel(application: Application) : BaseViewModel(application) {
    private val _snapshot = MutableStateFlow<RelayUpdateSnapshot?>(null)
    internal val snapshot: StateFlow<RelayUpdateSnapshot?> = _snapshot.asStateFlow()
    private val _preview = MutableStateFlow(RelayUpdateSchedule.preview())
    internal val preview: StateFlow<Boolean> = _preview.asStateFlow()
    private val _automatic = MutableStateFlow<Boolean>(RelayUpdateSchedule.automatic())
    internal val automatic: StateFlow<Boolean> = _automatic.asStateFlow()
    private val _download = MutableStateFlow<RelayDownload?>(null)
    internal val download = _download.asStateFlow()
    private var transfer: Job? = null
    @Volatile private var otaTrace: RelayOtaTrace? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            _snapshot.compareAndSet(null, RelayUpdateSchedule.snapshot())
        }
    }

    internal suspend fun checkForBanner(): CheckUpdateResult? {
        val current = RelayUpdateSchedule.check(app, manual = false)
        _snapshot.value = current
        return withContext(Dispatchers.IO) { RelayUpdateSchedule.banner(current, version) }
    }


    fun setAutomatic(enabled: Boolean) {
        _automatic.value = enabled
        viewModelScope.launch { RelayUpdateSchedule.sync(app, enabled) }
    }

    fun setPreview(enabled: Boolean) {
        if (isLoading.value || transfer?.isActive == true || enabled == _preview.value) return
        cancelDownload()
        RelayUpdateSchedule.setPreview(enabled)
        _preview.value = enabled
        _snapshot.value = RelayUpdateSchedule.snapshot()
    }

    fun checkForUpdates() {
        if (isLoading.value || transfer?.isActive == true) return
        cancelDownload()
        launchLoading { _snapshot.value = RelayUpdateSchedule.check(app, manual = true) }
    }

    fun skip(version: String) {
        cancelDownload()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { RelayUpdateSchedule.skip(version) }
            val previous = _snapshot.value
            _snapshot.value = previous?.copy(result = previous.result.copy(hasUpdate = false, error = "skipped"))
        }
    }

    internal fun download(update: CheckUpdateResult) {
        if (transfer?.isActive == true) return
        val old = _download.value?.file
        _download.value = RelayDownload(total = update.size, version = update.offerKey)
        transfer = viewModelScope.launch {
            var trace: RelayOtaTrace? = null
            try {
                val file = withContext(Dispatchers.IO) {
                    val attempt = RelayOtaTrace.begin(app)
                    otaTrace = attempt
                    trace = attempt
                    old?.delete()
                    val transferContext = currentCoroutineContext()
                    val rate = RelayDownloadRate()
                    UpdateCheckerManager.download(app, update, attempt) { loaded, total ->
                        transferContext.ensureActive()
                        _download.value = RelayDownload(loaded, total, version = update.offerKey,
                            estimate = rate.sample(loaded, total, SystemClock.elapsedRealtime()))
                    }
                }
                _download.value = _download.value?.copy(file = file)
            } catch (cancelled: CancellationException) {
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                    trace?.exception(RelayOtaTrace.Stage.Download, cancelled)
                }
                _download.value = null
                throw cancelled
            } catch (error: Exception) {
                withContext(Dispatchers.IO) {
                    if (error is UpdateCheckerManager.Rejected) trace?.rejected(error.reason)
                    else trace?.exception(RelayOtaTrace.Stage.Download, error)
                }
                _download.value = RelayDownload(error = when (error) {
                    is UpdateCheckerManager.NoSpace -> "space"
                    is UpdateCheckerManager.Rejected -> error.reason.name
                    else -> "download"
                }, version = update.offerKey)
            }
        }
    }

    fun cancelDownload() {
        transfer?.cancel()
        val file = _download.value?.file
        _download.value = null
        if (file != null) viewModelScope.launch(Dispatchers.IO) { file.delete() }
    }

    internal suspend fun verifiedFile(): File? = withContext(Dispatchers.IO) {
        val file = _download.value?.file ?: return@withContext null
        val release = RelayUpdateSchedule.snapshot()?.result?.takeIf {
            it.hasUpdate && it.offerKey == _download.value?.version
        } ?: run {
            otaTrace?.stage(RelayOtaTrace.Stage.InstallerVerification, false)
            return@withContext null
        }
        try {
            UpdateCheckerManager.verifyArtifact(app, file, release, otaTrace)
            otaTrace?.stage(RelayOtaTrace.Stage.InstallerVerification, true)
            file
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            file.delete()
            otaTrace?.stage(RelayOtaTrace.Stage.InstallerVerification, false)
            if (error is UpdateCheckerManager.Rejected) otaTrace?.rejected(error.reason)
            else otaTrace?.exception(RelayOtaTrace.Stage.InstallerVerification, error)
            val reason = (error as? UpdateCheckerManager.Rejected)?.reason?.name ?: "rejected"
            _download.value = RelayDownload(error = reason, version = release.offerKey)
            null
        }
    }

    internal suspend fun traceInstaller(stage: RelayOtaTrace.Stage, passed: Boolean, error: Throwable? = null) =
        withContext(Dispatchers.IO) {
            otaTrace?.stage(stage, passed)
            if (error != null) otaTrace?.exception(stage, error)
        }

    internal suspend fun exportOtaTrace(destination: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            RelayOtaTrace.export(app, destination)
        } catch (_: java.io.IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    val version = BuildConfig.VERSION_NAME
}
