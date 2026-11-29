package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.GlassNavigationShape
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.vm.SmartConnectStatus
import com.v2ray.ang.ui.mobile.main.SmartPhase
import com.v2ray.ang.ui.mobile.main.HomeTraffic
import com.v2ray.ang.ui.mobile.main.MainStatus
import com.v2ray.ang.ui.mobile.main.MainUiState
import com.v2ray.ang.vm.MainViewModel

enum class MainSection {
    Home, Servers, Subscriptions, Diagnostics, Settings;

    companion object {
        const val EXTRA = "com.v2ray.ang.MAIN_SECTION"
    }
}

internal fun MainViewModel.connectionTestText(state: MainUiState): String? = when (val status = state.status) {
    MainStatus.Connected, MainStatus.Disconnected -> null
    is MainStatus.ConnectionTest -> state.connectionTest?.let { formatStatus(status) }
    else -> formatStatus(status)
}

@Composable
internal fun SharedGlassBottomBar(
    section: MainSection,
    state: MainUiState,
    traffic: HomeTraffic?,
    testText: String?,
    dark: Boolean,
    onNavigate: (MainSection) -> Unit,
    onSelectServer: () -> Unit,
    onToggle: () -> Unit,
    onTest: () -> Unit,
    modifier: Modifier = Modifier,
    aboveButton: @Composable () -> Unit = {},
    showStatistics: Boolean = false,
    onStatisticsChange: ((Boolean) -> Unit)? = null,
) {
    var localStatistics by rememberSaveable { mutableStateOf(false) }
    val changeStatistics: (Boolean) -> Unit = onStatisticsChange ?: { localStatistics = it }
    var showActions by rememberSaveable { mutableStateOf(false) }
    val palette = glassPalette(dark)
    val smart by SmartConnectStatus.phase.collectAsStateWithLifecycle()
    val stopping = state.isRunning || smart == SmartPhase.Recovering || smart == SmartPhase.Reserve
    val status = vpnStatusLabel(state, smart)
    val statusText = stringResource(status)
    val action = if (stopping) R.string.glass_disconnect else R.string.glass_connect
    Column(modifier.fillMaxWidth().background(palette.navigationSurface),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        aboveButton()
        Row(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = onToggle,
                enabled = state.connectionTransition == null,
                shape = GlassNavigationShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (stopping) Color(0xFF0B7269) else Color(0xFF374DC7),
                    contentColor = Color.White,
                ),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { stateDescription = statusText },
            ) {
                Canvas(Modifier.size(19.dp)) {
                    drawPowerSymbol(Color.White, size.minDimension * 0.33f, 1.7.dp.toPx())
                }
                Spacer(Modifier.size(8.dp))
                Text(stringResource(if (state.connectionTransition != null) status else action))
            }
            if (section != MainSection.Servers) Box {
                IconButton(onClick = { showActions = true }) {
                    Icon(painterResource(R.drawable.ic_expand_more_24dp),
                        stringResource(R.string.glass_home_statistics), tint = palette.secondary)
                }
                DropdownMenu(showActions, onDismissRequest = { showActions = false }) {
                    DropdownMenuItem(text = { Text(statusText, color = vpnStatusColor(state, smart, palette)) },
                        onClick = { showActions = false; changeStatistics(true) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.glass_choose_server)) },
                        onClick = { showActions = false; onSelectServer() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.glass_home_statistics)) },
                        onClick = { showActions = false; changeStatistics(true) })
                    if (state.isRunning && state.connectionTransition == null) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.connection_test_pending)) },
                            onClick = { showActions = false; onTest() })
                    }
                }
            }
        }
        GlassHomeNavigation(
            section = section,
            dark = dark,
            onHome = { onNavigate(MainSection.Home) },
            onServers = { onNavigate(MainSection.Servers) },
            onSubscriptions = { onNavigate(MainSection.Subscriptions) },
            onDiagnostics = { onNavigate(MainSection.Diagnostics) },
            onSettings = { onNavigate(MainSection.Settings) },
        )
    }
    if (showStatistics || localStatistics) {
        GlassConnectionStatistics(
            traffic = traffic,
            speedEnabled = state.speedEnabled,
            testText = testText,
            dark = dark,
            onClose = { changeStatistics(false) },
            onTest = onTest.takeIf { state.isRunning && state.connectionTransition == null },
            onSettings = {
                changeStatistics(false)
                onNavigate(MainSection.Settings)
            },
        )
    }
}
