package com.v2ray.ang.vm

import android.app.Application
import android.net.Uri
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.WebDavConfig
import com.v2ray.ang.handler.RelayBackupReadException
import com.v2ray.ang.handler.RelayPortableBackup
import com.v2ray.ang.handler.RelayAutomaticBackup
import com.v2ray.ang.handler.RelayAutoBackupResult
import com.v2ray.ang.handler.RelayAutoBackupState
import com.v2ray.ang.handler.RelayBackupInterval
import com.v2ray.ang.handler.message
import com.v2ray.ang.handler.RelayBackupRestore
import com.v2ray.ang.handler.RelayRestoreTransaction
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SubscriptionUpdater
import com.v2ray.ang.handler.RelayUpdateSchedule
import com.v2ray.ang.ui.mobile.compose.ThemeManager
import kotlinx.coroutines.NonCancellable
import com.v2ray.ang.handler.RelayBackupPreview
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.WebDavManager
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.AppManagerUtil
import com.v2ray.ang.util.Utils
import com.v2ray.ang.util.ZipUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale

class BackupViewModel(application: Application) : BaseViewModel(application) {

    private val _webDavConfig = MutableStateFlow(MmkvManager.decodeWebDavConfig())
    val webDavConfig: StateFlow<WebDavConfig?> = _webDavConfig.asStateFlow()

    private val _automatic = MutableStateFlow(RelayAutoBackupState())
    internal val automatic = _automatic.asStateFlow()

    internal suspend fun refreshAutomatic() {
        _automatic.value = withContext(Dispatchers.IO) { RelayAutomaticBackup.read() }
    }

    internal fun setAutomaticFolder(uri: Uri, flags: Int) = automaticAction(RelayAutoBackupResult.FolderUnavailable) {
        RelayAutomaticBackup.setFolder(app, uri, flags)
    }

    internal fun setAutomaticPassword(password: CharArray) {
        automaticAction(RelayAutoBackupResult.KeystoreFailed, onComplete = { password.fill('\u0000') }) {
            RelayAutomaticBackup.setPassword(app, password)
        }
    }

    internal fun setAutomaticEnabled(enabled: Boolean) = automaticAction {
        RelayAutomaticBackup.setEnabled(app, enabled)
    }

    internal fun setAutomaticInterval(interval: RelayBackupInterval) = automaticAction {
        RelayAutomaticBackup.setInterval(app, interval)
    }

    internal fun setAutomaticRetention(keep: Int) = automaticAction {
        RelayAutomaticBackup.setRetention(app, keep)
    }

    internal fun createAutomaticFolderBackup() = automaticAction(RelayAutoBackupResult.WriteFailed) {
        RelayAutomaticBackup.create(app)
    }

    private fun automaticAction(
        fallback: RelayAutoBackupResult = RelayAutoBackupResult.ScheduleFailed,
        onComplete: () -> Unit = {},
        action: () -> RelayAutoBackupResult,
    ) {
        launchLoading {
            try {
                val result = try {
                    withContext(Dispatchers.IO) { action() }
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (_: Exception) {
                    fallback
                }
                refreshAutomatic()
                result.message?.let { message ->
                    if (result == RelayAutoBackupResult.Saved) toastSuccess(message) else toastError(message)
                }
            } finally {
                onComplete()
            }
        }
    }

    sealed interface BackupViewModelEvent : ViewModelEvent {
        data class ShareFile(val filePath: String) : BackupViewModelEvent
    }

    private val _preview = MutableStateFlow<RelayBackupPreview?>(null)
    internal val preview = _preview.asStateFlow()

    private val _restoring = MutableStateFlow(false)
    internal val restoring = _restoring.asStateFlow()

    private var prepared: RelayPortableBackup.Prepared? = null

    private fun showPreview(result: RelayPortableBackup.Prepared) {
        prepared = result
        _preview.value = result.preview
    }

    internal data class RestoreBlock(val reason: RelayBackupRestore.Blocker, val alwaysOn: Boolean = false)

    private val _restoreBlock = kotlinx.coroutines.flow.MutableStateFlow<RestoreBlock?>(null)
    internal val restoreBlock = _restoreBlock.asStateFlow()

    internal fun disconnectForRestore() {
        com.v2ray.ang.core.LauncherManager.stopService(app)
        _restoreBlock.value = null
    }

    internal fun clearPreview() {
        _restoreBlock.value = null
        prepared = null
        _preview.value = null
    }

    internal fun restorePreview() {
        val candidate = prepared ?: return
        if (_restoring.value) return
        _restoring.value = true
        _restoreBlock.value = null
        launchLoading {
            try {
                val removed = withContext(Dispatchers.IO + NonCancellable) {
                    RelayBackupRestore.apply(app, candidate.state)
                }
                clearPreview()
                SettingsChangeManager.makeSetupGroupTab()
                ThemeManager.refresh()
                com.v2ray.ang.receiver.WidgetProvider.refresh(app)
                com.v2ray.ang.ui.mobile.main.component.ControlPanelSettings.refresh()
                withContext(Dispatchers.IO) {
                    try {
                        removed.forEach { SubscriptionUpdater.cancelOne(app, it) }
                        SubscriptionUpdater.sync(app, forceReschedule = true)
                        RelayUpdateSchedule.sync(app)
                    } catch (error: kotlinx.coroutines.CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        LogUtil.w(AppConfig.TAG, "Unable to reschedule work after backup restore (${error.javaClass.simpleName})")
                    }
                }
                toastSuccess(getString(R.string.relay_restore_done, candidate.preview.subscriptions,
                    candidate.preview.servers, candidate.state.settings.size()))
            } catch (busy: RelayBackupRestore.Busy) {
                val alwaysOn = busy.blocker == RelayBackupRestore.Blocker.Core &&
                    com.v2ray.ang.handler.BatteryStatus.readVpn(app)?.alwaysOn == true
                _restoreBlock.value = RestoreBlock(busy.blocker, alwaysOn)
            } catch (_: RelayRestoreTransaction.InsufficientSpace) {
                toastError(R.string.relay_restore_space)
            } catch (_: RelayRestoreTransaction.RolledBack) {
                toastError(R.string.relay_restore_rolled_back)
            } catch (error: RelayRestoreTransaction.RecoveryRequired) {
                // A failed rollback must not let this process continue with mixed settings.
                throw IllegalStateException("Backup recovery required at next startup")
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                toastError(R.string.relay_restore_not_applied)
            } finally {
                _restoring.value = false
            }
        }
    }

    private var pendingRelayExport: Pair<String, CharArray?>? = null

    internal fun prepareRelayDocument(name: String, password: CharArray?) {
        pendingRelayExport?.second?.fill('\u0000')
        pendingRelayExport = name to password
    }

    internal fun finishRelayDocument(uri: Uri?) {
        val (name, password) = pendingRelayExport.also { pendingRelayExport = null } ?: return
        if (uri != null) exportRelay(uri, password, name)
        else password?.fill('\u0000')
    }

    override fun onCleared() {
        pendingRelayExport?.second?.fill('\u0000')
        pendingRelayExport = null
    }

    internal fun exportRelay(uri: Uri?, password: CharArray?, fileName: String) {
        launchLoading {
            try {
                val shared = withContext(Dispatchers.IO) {
                    val bytes = RelayPortableBackup.export(app, password)
                    try {
                        RelayPortableBackup.preview(bytes.inputStream(), password)
                        if (uri != null) {
                            checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                            null
                        } else {
                            val file = File.createTempFile(fileName.removeSuffix(".relay") + "-", ".relay", app.cacheDir)
                            try {
                                file.writeBytes(bytes)
                                file.absolutePath
                            } catch (error: Exception) {
                                file.delete()
                                throw error
                            }
                        }
                    } finally {
                        bytes.fill(0)
                    }
                }
                if (shared != null) _viewModelEvent.send(BackupViewModelEvent.ShareFile(shared))
                else toastSuccess(R.string.toast_success)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: RelayBackupReadException) {
                toastError(R.string.relay_backup_error_content)
            } catch (_: Exception) {
                toastError(R.string.toast_failure)
            } finally {
                password?.fill('\u0000')
            }
        }
    }

    internal fun previewRelay(uri: Uri, password: CharArray?) {
        launchLoading {
            try {
                showPreview(withContext(Dispatchers.IO) {
                    val installed = installedPackages()
                    val assets = File(Utils.userAssetPath(app))
                    checkNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                        RelayPortableBackup.prepare(input, password, installed) { name -> File(assets, name).isFile }
                    }
                })
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                toastError(when ((error as? RelayBackupReadException)?.reason) {
                    RelayBackupReadException.Reason.Authentication -> R.string.relay_backup_error_authentication
                    RelayBackupReadException.Reason.Damaged -> R.string.relay_backup_error_damaged
                    RelayBackupReadException.Reason.Unsupported -> R.string.relay_backup_error_format
                    RelayBackupReadException.Reason.Content -> R.string.relay_backup_error_content
                    RelayBackupReadException.Reason.Read, null -> R.string.relay_backup_error_io
                })
            } finally {
                password?.fill('\u0000')
            }
        }
    }

    fun saveWebDavConfig(config: WebDavConfig) {
        MmkvManager.encodeWebDavConfig(config)
        _webDavConfig.value = config
        toastSuccess(R.string.toast_success)
    }

    fun cleanupProfileStorage() {
        launchLoading {
            try {
                val removed = withContext(Dispatchers.IO) {
                    MmkvManager.removeOrphanedServerProfiles()
                }
                if (removed == null) {
                    toastError(R.string.toast_profile_storage_cleanup_skipped)
                } else {
                    toastSuccess(getString(R.string.toast_profile_storage_cleanup, removed))
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to clean up profile storage", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    fun generateBackupFileName(appName: String): String {
        val dateFormatted = SimpleDateFormat(
            "yyyy-MM-dd-HH-mm-ss",
            Locale.getDefault()
        ).format(System.currentTimeMillis())
        return "${appName}_${dateFormatted}.zip"
    }

    fun shareBackup(cacheDir: File, appName: String) {
        launchLoading {
            val ret = backupConfigurationToCache(cacheDir, appName)
            if (ret.first) {
                _viewModelEvent.send(BackupViewModelEvent.ShareFile(ret.second))
            } else {
                toastError(R.string.toast_failure)
            }
        }
    }

    fun exportBackupToUri(cacheDir: File, appName: String, targetUri: Uri) {
        launchLoading {
            withContext(Dispatchers.IO) {
                var cacheFile: File? = null
                try {
                    val ret = backupConfigurationToCache(cacheDir, appName)
                    if (!ret.first) {
                        toastError(R.string.toast_failure)
                        return@withContext
                    }
                    cacheFile = File(ret.second)
                    app.contentResolver.openOutputStream(targetUri)?.use { output ->
                        cacheFile.inputStream().use { input ->
                            input.copyTo(output)
                        }
                    } ?: throw IOException("Unable to open output stream for targetUri: $targetUri")

                    toastSuccess(R.string.toast_success)
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Failed to copy backup to Uri", e)
                    toastError(R.string.toast_failure)
                } finally {
                    cacheFile?.delete()
                }
            }
        }
    }

    fun previewLegacyFromUri(uri: Uri) {
        launchLoading {
            try {
                showPreview(withContext(Dispatchers.IO) {
                    val installed = installedPackages()
                    checkNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                        RelayPortableBackup.prepareLegacy(app, input, installed)
                    }
                })
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                toastError(R.string.relay_backup_read_failed)
            }
        }
    }

    private suspend fun installedPackages(): Set<String>? =
        AppManagerUtil.loadNetworkAppList(app).map { it.packageName }.toSet().takeUnless { it.isEmpty() }

    fun backupViaWebDav(cacheDir: File, appName: String) {
        val config = _webDavConfig.value
        if (config == null || (config.baseUrl.isEmpty())) {
            toastError(R.string.title_webdav_config_setting_unknown)
            return
        }

        launchLoading {
            var tempFile: File? = null
            try {
                val ret = backupConfigurationToCache(cacheDir, appName)
                if (!ret.first) {
                    toastError(R.string.toast_failure)
                    return@launchLoading
                }

                tempFile = File(ret.second)
                WebDavManager.init(config)

                val ok = try {
                    WebDavManager.uploadFile(tempFile, AppConfig.WEBDAV_BACKUP_FILE_NAME)
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "WebDAV upload error", e)
                    false
                }

                if (ok) {
                    toastSuccess(R.string.toast_success)
                } else {
                    toastError(R.string.toast_failure)
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "WebDAV backup error", e)
                toastError(R.string.toast_failure)
            } finally {
                tempFile?.delete()
            }
        }
    }

    fun previewViaWebDav() {
        val config = _webDavConfig.value
        if (config == null || config.baseUrl.isEmpty()) {
            toastError(R.string.title_webdav_config_setting_unknown)
            return
        }

        launchLoading {
            try {
                showPreview(withContext(Dispatchers.IO) {
                    val file = File.createTempFile("relay-webdav-", ".zip", app.noBackupFilesDir)
                    try {
                        WebDavManager.init(config)
                        check(WebDavManager.downloadFile(AppConfig.WEBDAV_BACKUP_FILE_NAME, file))
                        val installed = installedPackages()
                        file.inputStream().use { RelayPortableBackup.prepareLegacy(app, it, installed) }
                    } finally {
                        file.delete()
                    }
                })
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                toastError(R.string.relay_backup_read_failed)
            }
        }
    }

    private fun backupConfigurationToCache(cacheDir: File, appName: String): Pair<Boolean, String> {
        val dateFormatted = SimpleDateFormat(
            "yyyy-MM-dd-HH-mm-ss",
            Locale.getDefault()
        ).format(System.currentTimeMillis())
        val folderName = "${appName}_$dateFormatted"
        val backupDir = cacheDir.absolutePath + "/$folderName"
        val outputZipFilePath = "${cacheDir.absolutePath}/$folderName.zip"

        val count = MMKV.backupAllToDirectory(backupDir)
        if (count <= 0) {
            return Pair(false, "")
        }

        return if (ZipUtil.zipFromFolder(backupDir, outputZipFilePath)) {
            Pair(true, outputZipFilePath)
        } else {
            Pair(false, "")
        }
    }
}
