package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
    onToggle: () -> Unit,
    onTest: () -> Unit,
    modifier: Modifier = Modifier,
    search: (@Composable (Modifier) -> Unit)? = null,
    showStatistics: Boolean = false,
    onStatisticsChange: ((Boolean) -> Unit)? = null,
) {
    var localStatistics by rememberSaveable { mutableStateOf(false) }
    val changeStatistics: (Boolean) -> Unit = onStatisticsChange ?: { localStatistics = it }
    val palette = glassPalette(dark)
    val smart by SmartConnectStatus.phase.collectAsStateWithLifecycle()
    val stopping = state.isRunning || smart == SmartPhase.Recovering || smart == SmartPhase.Reserve
    val status = vpnStatusLabel(state, smart)
    val statusText = stringResource(status)
    val action = if (stopping) R.string.glass_disconnect else R.string.glass_connect
    Column(modifier.fillMaxWidth().background(palette.navigationSurface),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            Modifier.widthIn(max = 480.dp).fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp).height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onToggle,
                enabled = state.connectionTransition == null,
                shape = GlassNavigationShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (stopping) Color(0xFF0B7269) else Color(0xFF374DC7),
                    contentColor = Color.White,
                ),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.weight(if (search == null) 1f else 0.6f)
                    .heightIn(min = 48.dp).fillMaxHeight().semantics { stateDescription = statusText },
            ) {
                Canvas(Modifier.size(17.dp)) {
                    drawPowerSymbol(Color.White, size.minDimension * 0.33f, 1.7.dp.toPx())
                }
                Spacer(Modifier.size(6.dp))
                Text(stringResource(if (state.connectionTransition != null) status else action))
            }
            if (search != null) {
                search(Modifier.weight(0.4f).heightIn(min = 48.dp).fillMaxHeight())
            } else if (section != MainSection.Servers) {
                IconButton(onClick = { changeStatistics(true) }) {
                    Icon(painterResource(R.drawable.ic_expand_more_24dp),
                        stringResource(R.string.glass_home_statistics), tint = palette.secondary)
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
