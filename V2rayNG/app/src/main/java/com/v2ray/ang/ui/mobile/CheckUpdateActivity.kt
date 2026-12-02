package com.v2ray.ang.ui.mobile

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.handler.RelayUpdateSchedule
import com.v2ray.ang.handler.UpdateCheckerManager
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.CheckUpdateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

class CheckUpdateActivity : BaseComponentActivity() {
    private val viewModel: CheckUpdateViewModel by viewModels()
    private var needsPermission by mutableStateOf(false)
    private var installError by mutableStateOf(false)
    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (canInstall()) install()
    }

    private fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()

    private fun install() {
        if (!canInstall()) {
            needsPermission = true
            return
        }
        lifecycleScope.launch {
            val file = viewModel.verifiedFile() ?: return@launch
            try {
                val uri = FileProvider.getUriForFile(this@CheckUpdateActivity, "$packageName.cache", file)
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (_: ActivityNotFoundException) {
                installError = true
            } catch (_: SecurityException) {
                installError = true
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
        val automatic by viewModel.automatic.collectAsStateWithLifecycle()
        val loading by viewModel.isLoading.collectAsStateWithLifecycle()
        val download by viewModel.download.collectAsStateWithLifecycle()
        val result = snapshot?.result
        val busy = download?.let { it.file == null && it.error == null } == true
        val palette = glassPalette(LocalDarkTheme.current)
        val context = LocalContext.current
        val fromOffer = intent.getBooleanExtra("relay_offer", false)
        var offerStarted by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(result, fromOffer) {
            if (fromOffer && !offerStarted && result?.hasUpdate == true) {
                offerStarted = true
                viewModel.download(result)
            }
        }
        Scaffold(contentWindowInsets = WindowInsets(0),
            topBar = {
                AppTopBar(stringResource(R.string.update_check_for_update), onBackClick = { finish() }, isLoading = loading)
            }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp)
                .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = palette.surfaceTop, shape = GlassCardShape) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RelayVersion(result)
                        val date = snapshot?.checkedAt?.let { DateFormat.getDateTimeInstance().format(Date(it)) }
                            ?: stringResource(R.string.relay_ota_unchecked)
                        Text(stringResource(R.string.relay_ota_last_check, date), style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(when {
                            result == null -> R.string.relay_ota_unchecked
                            result.hasUpdate -> R.string.relay_ota_available
                            result.error == "no_releases" -> R.string.relay_update_no_releases
                            result.error == "incompatible" -> R.string.relay_ota_incompatible
                            result.error == "skipped" -> R.string.relay_ota_skipped
                            result.error != null -> R.string.relay_update_failed
                            else -> R.string.update_already_latest_version
                        }))
                    }
                }
                Surface(color = palette.surfaceTop, shape = GlassCardShape) {
                    SettingsSwitchItem(title = stringResource(R.string.relay_ota_auto), checked = automatic,
                        onCheckedChange = viewModel::setAutomatic)
                }
                Button(onClick = viewModel::checkForUpdates, enabled = !loading && !busy) {
                    Text(stringResource(R.string.update_check_for_update))
                }
                if (result?.hasUpdate == true) {
                    Surface(color = palette.surfaceTop, shape = GlassCardShape) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            val notes = result.releaseNotes.orEmpty()
                            if (notes.isNotBlank()) {
                                Text(stringResource(R.string.relay_ota_changes), style = MaterialTheme.typography.titleSmall)
                                Text(notes, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
                            }
                            download?.let { state ->
                                val error = state.error
                                when {
                                    error != null -> Text(stringResource(when (error) {
                                        "space" -> R.string.relay_ota_space
                                        "rejected" -> R.string.relay_ota_rejected
                                        else -> R.string.relay_ota_download_error
                                    }), color = MaterialTheme.colorScheme.error)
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
                            if (download?.file != null) Button(onClick = ::install) { Text(stringResource(R.string.relay_ota_install)) }
                            else if (!busy) Button(onClick = { viewModel.download(result) }) { Text(stringResource(R.string.update_now)) }
                            if (busy) TextButton(onClick = viewModel::cancelDownload) { Text(stringResource(android.R.string.cancel)) }
                            else TextButton(onClick = { result.latestVersion?.let(viewModel::skip) }) { Text(stringResource(R.string.relay_ota_skip)) }
                        }
                    }
                }
                if (result?.hasUpdate != true && !result?.releaseNotes.isNullOrBlank()) {
                    Surface(color = palette.surfaceTop, shape = GlassCardShape) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            Text(stringResource(R.string.relay_ota_changes), style = MaterialTheme.typography.titleSmall)
                            Text(result?.releaseNotes.orEmpty(), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                TextButton(onClick = { Utils.openUri(context, UpdateCheckerManager.REPOSITORY) }) {
                    Text(stringResource(R.string.relay_ota_repository))
                }
                NavigationBarsSpacer()
            }
        }
        if (needsPermission) AlertDialog(onDismissRequest = { needsPermission = false },
            title = { Text(stringResource(R.string.relay_ota_permission_title)) },
            text = { Text(stringResource(R.string.relay_ota_permission)) },
            confirmButton = {
                TextButton(onClick = {
                    needsPermission = false
                    if (Build.VERSION.SDK_INT >= 26) {
                        try {
                            permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                        } catch (_: ActivityNotFoundException) { installError = true }
                    }
                }) { Text(stringResource(R.string.relay_ota_settings)) }
            },
            dismissButton = { TextButton(onClick = { needsPermission = false }) { Text(stringResource(android.R.string.cancel)) } })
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

@Composable
internal fun RelayUpdateOffer() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val palette = glassPalette(LocalDarkTheme.current)
    var offer by remember { mutableStateOf<CheckUpdateResult?>(null) }
    var offeredVersion by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(lifecycle) {
        if (context.packageName != "com.v2ray.ang.glass") return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(600)
            RelayUpdateSchedule.sync(context)
            val snapshot = RelayUpdateSchedule.check(context, manual = false)
            val candidate = withContext(Dispatchers.IO) { RelayUpdateSchedule.offer(snapshot, BuildConfig.VERSION_NAME) }
            if (candidate != null && candidate.latestVersion != offeredVersion) {
                offeredVersion = candidate.latestVersion
                offer = candidate
                withContext(Dispatchers.IO) { candidate.latestVersion?.let(RelayUpdateSchedule::later) }
            }
        }
    }
    val update = offer ?: return
    val version = update.latestVersion ?: return
    fun dismiss(skip: Boolean = false) {
        offer = null
        scope.launch(Dispatchers.IO) {
            if (skip) RelayUpdateSchedule.skip(version) else RelayUpdateSchedule.later(version)
        }
    }
    AlertDialog(
        onDismissRequest = { dismiss() },
        title = { Text(stringResource(R.string.relay_ota_available)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RelayVersion(update)
                Text(update.releaseNotes.orEmpty().take(900),
                    Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()))
                TextButton(onClick = { dismiss(skip = true) }) { Text(stringResource(R.string.relay_ota_skip)) }
            }
        },
        confirmButton = {
            Button(onClick = {
                dismiss()
                context.startActivity(Intent(context, CheckUpdateActivity::class.java).putExtra("relay_offer", true))
            }) { Text(stringResource(R.string.update_now)) }
        },
        dismissButton = { TextButton(onClick = { dismiss() }) { Text(stringResource(R.string.relay_ota_later)) } },
        containerColor = palette.surfaceTop,
    )
}
