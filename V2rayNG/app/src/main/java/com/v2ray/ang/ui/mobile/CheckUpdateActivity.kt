package com.v2ray.ang.ui.mobile

import com.v2ray.ang.dto.offerKey

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.v2ray.ang.ui.mobile.compose.liquidOr
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.handler.UpdateCheckerManager
import com.v2ray.ang.handler.RelayOtaTrace
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.CheckUpdateViewModel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class CheckUpdateActivity : BaseComponentActivity() {
    private val viewModel: CheckUpdateViewModel by viewModels()
    @Composable
    override fun ScreenContent() {
        val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
        val automatic by viewModel.automatic.collectAsStateWithLifecycle()
        val preview by viewModel.preview.collectAsStateWithLifecycle()
        val loading by viewModel.isLoading.collectAsStateWithLifecycle()
        val transfer by viewModel.download.collectAsStateWithLifecycle()
        val result = snapshot?.result
        val download = transfer?.takeIf { it.version != null && it.version == result?.offerKey }
        val busy = download?.let { it.file == null && it.error == null } == true
        val palette = glassPalette(LocalDarkTheme.current)
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var exportResult by rememberSaveable { mutableStateOf<Boolean?>(null) }
        val exportTrace = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) scope.launch { exportResult = viewModel.exportOtaTrace(uri) }
        }
        RelayInstallAction(viewModel) { install, installError ->
            Scaffold(contentWindowInsets = WindowInsets(0),
                topBar = {
                    AppTopBar(stringResource(R.string.update_check_for_update), onBackClick = { finish() }, isLoading = loading)
                }) { padding ->
                Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp)
                    .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(modifier = Modifier.liquidOr(palette, Modifier), shape = GlassCardShape,
                        color = if (palette.liquidOpacity != null) Color.Transparent else palette.surfaceTop) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            RelayVersion(result)
                            val date = snapshot?.checkedAt?.takeIf { it > 0 }?.let { DateFormat.getDateTimeInstance().format(Date(it)) }
                                ?: stringResource(R.string.relay_ota_unchecked)
                            Text(stringResource(R.string.relay_ota_last_check, date), style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(when {
                                result == null -> R.string.relay_ota_unchecked
                                result.hasUpdate -> R.string.relay_ota_available
                                result.error == "no_releases" -> R.string.relay_update_no_releases
                                result.error == "incompatible" -> R.string.relay_ota_incompatible
                                result.error == "skipped" -> R.string.relay_ota_skipped
                                result.error == "busy" -> R.string.relay_ota_check_busy
                                result.error != null -> R.string.relay_update_failed
                                else -> R.string.update_already_latest_version
                            }))
                        }
                    }
                    Surface(modifier = Modifier.liquidOr(palette, Modifier), shape = GlassCardShape,
                        color = if (palette.liquidOpacity != null) Color.Transparent else palette.surfaceTop) {
                        SettingsSwitchItem(title = stringResource(R.string.relay_ota_auto), checked = automatic,
                            onCheckedChange = viewModel::setAutomatic)
                    }
                    Surface(modifier = Modifier.liquidOr(palette, Modifier), shape = GlassCardShape,
                        color = if (palette.liquidOpacity != null) Color.Transparent else palette.surfaceTop) {
                        SettingsSwitchItem(title = stringResource(R.string.relay_ota_preview_channel),
                            summary = stringResource(R.string.relay_ota_preview_channel_summary),
                            checked = preview, enabled = !loading && !busy, onCheckedChange = viewModel::setPreview)
                    }
                    Button(onClick = viewModel::checkForUpdates, enabled = !loading && !busy) {
                        Text(stringResource(R.string.update_check_for_update))
                    }
                    TextButton(onClick = { exportTrace.launch("RELAY-OTA.txt") }) {
                        Text(stringResource(R.string.relay_ota_export_trace))
                    }
                    exportResult?.let {
                        Text(stringResource(if (it) R.string.relay_ota_export_ok else R.string.relay_ota_export_failed))
                    }
                    if (result?.hasUpdate == true) {
                        Surface(modifier = Modifier.liquidOr(palette, Modifier), shape = GlassCardShape,
                        color = if (palette.liquidOpacity != null) Color.Transparent else palette.surfaceTop) {
                            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                download?.let { state ->
                                    val error = state.error
                                    when {
                                        error != null -> Text(stringResource(otaDownloadErrorMessage(error)),
                                            color = MaterialTheme.colorScheme.error)
                                        state.file != null -> Text(stringResource(R.string.relay_ota_verified))
                                        else -> {
                                            val fraction = if (state.total > 0) (state.loaded.toFloat() / state.total).coerceIn(0f, 1f) else null
                                            if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                                            else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                                            val loaded = Formatter.formatShortFileSize(context, state.loaded)
                                            Text(if (fraction == null) loaded else stringResource(R.string.relay_ota_progress,
                                                (fraction * 100).toInt(), loaded, Formatter.formatShortFileSize(context, state.total)))
                                        }
                                    }
                                }
                                if (installError) Text(stringResource(R.string.relay_ota_install_error))
                                if (download?.file != null) Button(onClick = install) { Text(stringResource(R.string.relay_ota_install)) }
                                else if (!busy) Button(onClick = { viewModel.download(result) }) { Text(stringResource(R.string.update_now)) }
                                if (busy) TextButton(onClick = viewModel::cancelDownload) { Text(stringResource(android.R.string.cancel)) }
                                else TextButton(onClick = { result.offerKey?.let(viewModel::skip) }) { Text(stringResource(R.string.relay_ota_skip)) }
                                val notes = UpdateCheckerManager.plainReleaseNotes(result.releaseNotes.orEmpty())
                                if (notes.isNotBlank()) {
                                    Text(stringResource(R.string.relay_ota_changes), style = MaterialTheme.typography.titleSmall)
                                    Text(notes, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    if (result?.hasUpdate != true && !result?.releaseNotes.isNullOrBlank()) {
                        Surface(modifier = Modifier.liquidOr(palette, Modifier), shape = GlassCardShape,
                        color = if (palette.liquidOpacity != null) Color.Transparent else palette.surfaceTop) {
                            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                Text(stringResource(R.string.relay_ota_changes), style = MaterialTheme.typography.titleSmall)
                                Text(UpdateCheckerManager.plainReleaseNotes(result?.releaseNotes.orEmpty()), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    TextButton(onClick = { Utils.openUri(context, UpdateCheckerManager.REPOSITORY) }) {
                        Text(stringResource(R.string.relay_ota_repository))
                    }
                    NavigationBarsSpacer()
                }
            }
        }

    }
}

@Composable
private fun RelayVersion(result: CheckUpdateResult?) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Image(painterResource(R.drawable.relay_logo), contentDescription = null, modifier = Modifier.size(42.dp))
        Column {
            Text(stringResource(R.string.relay_ota_installed, BuildConfig.VERSION_NAME))
            result?.latestVersion?.let { Text(stringResource(R.string.relay_ota_latest, it)) }
            if (result?.hasUpdate == true) {
                val size = if (result.size > 0) Formatter.formatShortFileSize(context, result.size)
                else stringResource(R.string.relay_ota_unchecked)
                Text(stringResource(R.string.relay_ota_size, size), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

internal fun otaDownloadErrorMessage(error: String): Int = when (error) {
    "space" -> R.string.relay_ota_space
    "rejected" -> R.string.relay_ota_rejected
    UpdateCheckerManager.Failure.Source.name -> R.string.relay_ota_failure_source
    UpdateCheckerManager.Failure.Size.name -> R.string.relay_ota_failure_file_size
    UpdateCheckerManager.Failure.ChecksumMetadata.name -> R.string.relay_ota_failure_checksum_metadata
    UpdateCheckerManager.Failure.Checksum.name -> R.string.relay_ota_failure_checksum
    UpdateCheckerManager.Failure.Archive.name -> R.string.relay_ota_failure_archive
    UpdateCheckerManager.Failure.Architecture.name -> R.string.relay_ota_failure_architecture
    UpdateCheckerManager.Failure.Signature.name -> R.string.relay_ota_failure_signature
    UpdateCheckerManager.Failure.Package.name -> R.string.relay_ota_failure_package
    UpdateCheckerManager.Failure.Version.name -> R.string.relay_ota_failure_version
    UpdateCheckerManager.Failure.AndroidVersion.name -> R.string.relay_ota_failure_android_version
    UpdateCheckerManager.Failure.Debug.name -> R.string.relay_ota_failure_debug
    else -> R.string.relay_ota_download_error
}

@Composable
internal fun RelayInstallAction(viewModel: CheckUpdateViewModel, content: @Composable (() -> Unit, Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var needsPermission by rememberSaveable { mutableStateOf(false) }
    var installError by rememberSaveable { mutableStateOf(false) }
    fun canInstall() = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()
    fun install() {
        scope.launch {
            val allowed = try {
                canInstall()
            } catch (error: RuntimeException) {
                viewModel.traceInstaller(RelayOtaTrace.Stage.InstallerPermission, false, error)
                installError = true
                return@launch
            }
            viewModel.traceInstaller(RelayOtaTrace.Stage.InstallerPermission, allowed)
            if (!allowed) {
                needsPermission = true
                return@launch
            }
            val file = viewModel.verifiedFile() ?: return@launch
            installError = try {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.cache", file)
                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                viewModel.traceInstaller(RelayOtaTrace.Stage.InstallerLaunch, true)
                false
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: RuntimeException) {
                viewModel.traceInstaller(RelayOtaTrace.Stage.InstallerLaunch, false, error)
                true
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (canInstall()) install()
        else scope.launch { viewModel.traceInstaller(RelayOtaTrace.Stage.InstallerPermission, false) }
    }
    content(::install, installError)
    if (needsPermission) AlertDialog(onDismissRequest = { needsPermission = false },
        title = { Text(stringResource(R.string.relay_ota_permission_title)) },
        text = { Text(stringResource(R.string.relay_ota_permission)) },
        confirmButton = {
            TextButton(onClick = {
                needsPermission = false
                if (Build.VERSION.SDK_INT >= 26) {
                    try {
                        permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                        scope.launch { viewModel.traceInstaller(RelayOtaTrace.Stage.InstallerSettings, true) }
                    } catch (error: RuntimeException) {
                        scope.launch { viewModel.traceInstaller(RelayOtaTrace.Stage.InstallerSettings, false, error) }
                        installError = true
                    }
                }
            }) { Text(stringResource(R.string.relay_ota_settings)) }
        },
        dismissButton = { TextButton(onClick = { needsPermission = false }) { Text(stringResource(android.R.string.cancel)) } })
}
