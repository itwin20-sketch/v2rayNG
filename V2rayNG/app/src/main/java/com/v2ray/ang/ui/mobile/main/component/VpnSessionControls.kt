package com.v2ray.ang.ui.mobile.main.component

import android.content.Intent
import android.os.SystemClock
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.VpnSession
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.service.VpnPauseState
import com.v2ray.ang.service.VpnStopDeadline
import com.v2ray.ang.ui.VpnPauseActivity
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.main.MainUiState
import kotlinx.coroutines.delay

@Composable
internal fun VpnSessionControls(state: MainUiState, pause: VpnPauseState?, stopDeadline: Long?, palette: GlassPalette, onTest: () -> Unit) {
    if (!SettingsManager.isVpnMode() || SettingsManager.isRootMode()) {
        if (state.isRunning) SessionAction(R.string.relay_details_check_short, R.drawable.ic_relay_ping,
            Modifier.fillMaxWidth(), onClick = onTest)
        return
    }
    val context = LocalContext.current
    if (pause != null) {
        val deadline = pause.deadline
        if (deadline != null) {
            val remaining = countdown(deadline, System::currentTimeMillis)
            Text(
                if (remaining > 0) stringResource(R.string.relay_vpn_pause_remaining, DateUtils.formatElapsedTime(remaining))
                else stringResource(R.string.relay_vpn_resume_ready),
                color = palette.secondary, style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Text(stringResource(R.string.relay_vpn_pause_manual), color = palette.secondary)
        }
        TextButton(onClick = { LauncherManager.resumeVpn(context) }) {
            Text(stringResource(R.string.relay_vpn_resume_now))
        }
        return
    }
    if (!state.isRunning) return
    val session = state.activeVpnSession()
    fun setStopTimer(minutes: Int) {
        LauncherManager.setVpnStopTimer(context, minutes) {
            if (!it) context.toastError(R.string.relay_vpn_control_unavailable)
        }
    }
    var chooseTimer by rememberSaveable { mutableStateOf(false) }
    if (stopDeadline != null) {
        val remaining = countdown(stopDeadline, SystemClock::elapsedRealtime)
        Text(
            if (remaining > 0) stringResource(R.string.relay_vpn_stop_remaining, DateUtils.formatElapsedTime(remaining))
            else stringResource(R.string.relay_vpn_stop_timer_pending),
            color = palette.secondary, style = MaterialTheme.typography.bodySmall,
        )
    }
    Row(Modifier.fillMaxWidth()) {
        SessionAction(R.string.relay_details_restart_short, R.drawable.ic_refresh_24dp, Modifier.weight(1f),
            session != null && state.connectionTransition == null) { session?.let { reconnectVpn(context, it) } }
        SessionAction(R.string.relay_details_pause_short, R.drawable.ic_relay_pause, Modifier.weight(1f)) {
            context.startActivity(Intent(context, VpnPauseActivity::class.java))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        SessionAction(if (stopDeadline == null) R.string.relay_details_timer_short else R.string.relay_vpn_stop_timer_cancel,
            R.drawable.ic_relay_clock, Modifier.weight(1f)) {
            if (stopDeadline == null) chooseTimer = true else setStopTimer(0)
        }
        SessionAction(R.string.relay_details_check_short, R.drawable.ic_relay_ping, Modifier.weight(1f), onClick = onTest)
    }
    if (chooseTimer) StopTimerDialog(
        onDismiss = { chooseTimer = false },
        onSet = { minutes -> chooseTimer = false; setStopTimer(minutes) }
    )
}

@Composable
private fun SessionAction(label: Int, icon: Int, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier) {
        Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            Icon(painterResource(icon), null, Modifier.size(18.dp))
            Text(stringResource(label), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@Composable
private fun countdown(deadline: Long, now: () -> Long): Long {
    fun seconds() = ((deadline - now()).coerceAtLeast(0) + 999) / 1000
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val remaining by produceState(seconds(), deadline, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            value = seconds()
            while (value > 0) {
                delay(1_000)
                value = seconds()
            }
        }
    }
    return remaining
}

@Composable
private fun StopTimerDialog(onDismiss: () -> Unit, onSet: (Int) -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(15) }
    var custom by rememberSaveable { mutableStateOf("") }
    val intervals = listOf(15 to R.string.relay_vpn_pause_fifteen, 30 to R.string.relay_vpn_pause_thirty,
        60 to R.string.relay_vpn_stop_hour, 120 to R.string.relay_vpn_stop_two_hours, 0 to R.string.relay_vpn_stop_custom)
    val minutes = if (selected == 0) custom.toIntOrNull()?.takeIf { it in 1..VpnStopDeadline.MAX_MINUTES } else selected
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.relay_vpn_stop_timer)) },
        text = {
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    intervals.forEach { (value, label) ->
                        FilterChip(selected = selected == value, onClick = { selected = value },
                            label = { Text(stringResource(label)) })
                    }
                }
                if (selected == 0) OutlinedTextField(custom, { custom = it.take(4).filter { char -> char in '0'..'9' } },
                    singleLine = true, isError = custom.isNotBlank() && minutes == null,
                    label = { Text(stringResource(R.string.relay_vpn_stop_custom_minutes)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text(stringResource(R.string.relay_vpn_stop_timer_warning), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = minutes != null, onClick = { minutes?.let(onSet) }) {
                Text(stringResource(R.string.relay_vpn_stop_timer_set))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}


internal fun MainUiState.activeVpnSession(): VpnSession? {
    if (!isRunning || !SettingsManager.isVpnMode() || SettingsManager.isRootMode()) return null
    return connectedAtElapsedMillis?.let { time ->
        runningServerGuid?.let { guid -> VpnSession(guid, time) }
    }
}

internal fun reconnectVpn(context: android.content.Context, session: VpnSession) {
    LauncherManager.reconnectActiveVpn(context, session) {
        if (!it) context.toastError(R.string.relay_vpn_control_unavailable)
    }
}
