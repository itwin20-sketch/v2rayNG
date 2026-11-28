package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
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
    server: ServerRowUiModel?,
    country: String?,
    traffic: HomeTraffic?,
    testText: String?,
    dark: Boolean,
    onNavigate: (MainSection) -> Unit,
    onSelectServer: () -> Unit,
    onToggle: () -> Unit,
    onTest: () -> Unit,
) {
    var showStatistics by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GlassConnectionDock(
            server = server,
            state = state,
            country = country,
            traffic = traffic,
            dark = dark,
            onServers = onSelectServer,
            onExpand = { showStatistics = true },
            onTest = onTest,
            onToggle = onToggle,
        )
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
    if (showStatistics) {
        GlassConnectionStatistics(
            traffic = traffic,
            speedEnabled = state.speedEnabled,
            testText = testText,
            dark = dark,
            onClose = { showStatistics = false },
            onSettings = {
                showStatistics = false
                onNavigate(MainSection.Settings)
            },
        )
    }
}
