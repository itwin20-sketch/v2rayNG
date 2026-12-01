package com.v2ray.ang.ui.mobile.base

import android.app.ActivityOptions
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
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.ui.mobile.compose.relayNoticeClearance
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.glassBackdrop
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.rememberReducedGlassEffects
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.ui.mobile.main.component.MainSection
import com.v2ray.ang.ui.mobile.main.component.RelayNavigation
import com.v2ray.ang.ui.mobile.main.component.connectionTestText
import com.v2ray.ang.vm.MainViewModel
import com.v2ray.ang.vm.SmartConnectStatus

/** Connects the primary sections to the server catalog. */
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
        val dark = LocalDarkTheme.current
        Column(Modifier.fillMaxSize().glassBackdrop(glassPalette(dark), rememberReducedGlassEffects())) {
            Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars)) { SectionContent() }
            if (mainSection == MainSection.Subscriptions || mainSection == MainSection.Settings) {
                Box(relayNoticeClearance()) {
                    RelayNavigation(mainSection, dark) {
                        if (it != mainSection || allowParentSectionNavigation) openMainSection(it)
                    }
                }
            }
        }
    }

    @Composable
    protected abstract fun SectionContent()

    private fun openMainSection(section: MainSection) {
        val options = ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out)
        startActivity(Intent(this, MainActivity::class.java).putExtra(MainSection.EXTRA, section.name), options.toBundle())
    }
}
