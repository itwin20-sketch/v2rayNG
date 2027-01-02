package com.v2ray.ang.ui.mobile.main.component

import com.v2ray.ang.dto.offerKey
import com.v2ray.ang.handler.UpdateCheckerManager
import com.v2ray.ang.ui.mobile.otaDownloadErrorMessage

import android.text.format.Formatter
import android.text.format.DateUtils
import java.text.NumberFormat
import com.v2ray.ang.vm.RelayDownloadPhase
import com.v2ray.ang.vm.relayDownloadPhase
import com.v2ray.ang.ui.mobile.compose.glassSurface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.handler.RelayUpdateSchedule
import com.v2ray.ang.ui.mobile.RelayInstallAction
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.vm.CheckUpdateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun RelayUpdateBanner(palette: GlassPalette, model: CheckUpdateViewModel) {
    val context = LocalContext.current
    if (context.packageName != "com.v2ray.ang.glass") return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var offer by remember { mutableStateOf<CheckUpdateResult?>(null) }
    var dismissed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lifecycle, model) {
        delay(600)
        RelayUpdateSchedule.sync(context)
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            launch {
                RelayUpdateSchedule.changes(context).collect { offer = model.readBanner() }
            }
            RelayUpdateSchedule.checkOnForeground(context)
        }
    }
    val update = offer ?: return
    val version = update.latestVersion ?: return
    val key = update.offerKey ?: return
    if (key == dismissed) return
    val download by model.download.collectAsStateWithLifecycle()
    val state = download?.takeIf { it.version == key }
    val phase = relayDownloadPhase(state, key)
    val description = remember(update.releaseNotes) {
        val lines = update.releaseNotes.orEmpty().lineSequence().map(String::trim)
        lines.firstOrNull { it.startsWith("- ") }?.drop(2)?.let(UpdateCheckerManager::plainReleaseNotes)?.take(220)
    }
    val glow = lerp(palette.surfaceTop, palette.connected, 0.14f)
    RelayInstallAction(model) { install, installError ->
        Column(
            Modifier.fillMaxWidth().clip(GlassCardShape)
                .then(if (palette.liquidOpacity != null) Modifier.glassSurface(palette, GlassCardShape) else Modifier.background(Brush.linearGradient(listOf(glow, palette.surfaceTop, palette.surfaceBottom))))
                .padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(R.drawable.ic_check_update_24dp), null, Modifier.size(22.dp), tint = palette.connected)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.relay_ota_available), color = palette.foreground, style = MaterialTheme.typography.titleSmall)
                    val title = update.releaseTitle?.takeIf(String::isNotBlank)
                    val versionLabel = stringResource(R.string.relay_banner_version, version)
                    Text(
                        when {
                            title == null -> versionLabel
                            version in title -> title
                            else -> "$versionLabel · $title"
                        },
                        color = palette.secondary, style = MaterialTheme.typography.bodySmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = {
                    model.cancelDownload()
                    dismissed = key
                    scope.launch(Dispatchers.IO) { RelayUpdateSchedule.dismissBanner(key) }
                }) {
                    Icon(painterResource(android.R.drawable.ic_menu_close_clear_cancel),
                        stringResource(R.string.relay_banner_dismiss), tint = palette.secondary)
                }
            }
            description?.let {
                Text(it, color = palette.secondary, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val total = state?.total?.takeIf { it > 0 } ?: update.size
            if (phase == RelayDownloadPhase.Downloading && state != null) {
                val fraction = if (total > 0) (state.loaded.toFloat() / total).coerceIn(0f, 1f) else null
                if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                val loaded = Formatter.formatShortFileSize(context, state.loaded)
                Text(if (fraction == null) loaded else stringResource(R.string.relay_ota_progress,
                    (fraction * 100).toInt(), loaded, Formatter.formatShortFileSize(context, total)),
                    color = palette.secondary, style = MaterialTheme.typography.labelSmall)
                state.estimate?.let { metrics ->
                    val speed = NumberFormat.getNumberInstance().apply {
                        maximumFractionDigits = 2
                    }.format(metrics.bytesPerSecond / 1_000_000.0)
                    val rate = stringResource(R.string.relay_banner_download_rate, speed)
                    val eta = metrics.secondsLeft?.let {
                        stringResource(R.string.relay_banner_download_eta, DateUtils.formatElapsedTime(it))
                    }
                    Text(listOfNotNull(rate, eta).joinToString(" · "), color = palette.secondary,
                        style = MaterialTheme.typography.labelSmall)
                }
                TextButton(onClick = model::cancelDownload) { Text(stringResource(android.R.string.cancel)) }
            } else {
                if (total > 0) Text(stringResource(R.string.relay_ota_size, Formatter.formatShortFileSize(context, total)),
                    color = palette.secondary, style = MaterialTheme.typography.labelSmall)
                val error = when {
                    state?.error != null -> otaDownloadErrorMessage(state.error)
                    installError -> R.string.relay_ota_install_error
                    else -> null
                }
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                Button(onClick = { if (phase == RelayDownloadPhase.Ready) install() else model.download(update) }) {
                    Text(stringResource(when {
                        phase == RelayDownloadPhase.Ready -> R.string.relay_ota_install
                        error != null -> R.string.relay_banner_retry
                        else -> R.string.update_now
                    }))
                }
            }
        }
    }
}
