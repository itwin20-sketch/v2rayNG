package com.v2ray.ang.ui.mobile.base

import android.content.Intent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.glassBackdrop
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.rememberReducedGlassEffects
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.ui.mobile.main.component.MainSection
import com.v2ray.ang.ui.mobile.main.component.ServerRowUiModel
import com.v2ray.ang.ui.mobile.main.component.SharedGlassBottomBar
import com.v2ray.ang.ui.mobile.main.component.connectionTestText
import com.v2ray.ang.vm.MainViewModel
import com.v2ray.ang.vm.SmartConnectStatus

/** Hosts the same connection controls next to an existing section's content and navigation. */
abstract class DockedSectionActivity : VpnConnectionActivity() {
    protected abstract val mainSection: MainSection
    protected open val allowParentSectionNavigation: Boolean = false
    override val connectionViewModel by viewModels<MainViewModel> { MainViewModel.Factory(application, dockOnly = true) }

    override fun onResume() {
        super.onResume()
        connectionViewModel.refreshUiSettings()
        connectionViewModel.refreshSelectedGuid()
    }

    @Composable
    final override fun ScreenContent() {
        val state by connectionViewModel.uiState.collectAsStateWithLifecycle()
        val traffic by connectionViewModel.homeTraffic.collectAsStateWithLifecycle()
        val guid = state.selectedGuid
        val server by produceState<ServerRowUiModel?>(null, guid) {
            value = guid?.let { connectionViewModel.loadDockServer(it) }
        }
        val dark = LocalDarkTheme.current
        Column(Modifier.fillMaxSize().glassBackdrop(glassPalette(dark), rememberReducedGlassEffects())) {
            Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars)) {
                SectionContent()
            }
            SharedGlassBottomBar(
                section = mainSection,
                state = state,
                server = server?.takeIf { it.guid == guid },
                country = null,
                traffic = traffic,
                testText = connectionViewModel.connectionTestText(state),
                dark = dark,
                onNavigate = { if (allowParentSectionNavigation || it != mainSection) openMainSection(it) },
                onSelectServer = { openMainSection(MainSection.Servers) },
                onToggle = {
                    if (connectionViewModel.uiState.value.isRunning || SmartConnectStatus.switching()) {
                        SmartConnectStatus.cancel()
                        LauncherManager.stopService(this@DockedSectionActivity)
                    } else prepareVpnConnection()
                },
                onTest = ::onDockTest,
            )
        }
    }

    protected open fun onDockTest() {
        connectionViewModel.testCurrentServerRealPing()
    }

    @Composable
    protected abstract fun SectionContent()

    private fun openMainSection(section: MainSection) {
        startActivity(Intent(this, MainActivity::class.java).putExtra(MainSection.EXTRA, section.name))
    }
}
