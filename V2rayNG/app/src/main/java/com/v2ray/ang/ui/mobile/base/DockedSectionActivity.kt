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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.ui.mobile.compose.relayNoticeClearance
import com.v2ray.ang.ui.mobile.compose.relayTabSwipe
import com.v2ray.ang.ui.mobile.compose.relayGesturesEnabled
import com.v2ray.ang.ui.mobile.compose.adjacentRelayTab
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
        val primary = mainSection == MainSection.Subscriptions || mainSection == MainSection.Settings
        val owner = LocalSaveableStateRegistry.current
        val registry = remember(owner) {
            @Suppress("UNCHECKED_CAST")
            val restored = owner?.consumeRestored(TAB_STATE) as? Map<String, List<Any?>>
            SaveableStateRegistry(restored ?: tabStates.remove(mainSection)) { owner?.canBeSaved(it) ?: false }
        }
        DisposableEffect(owner, registry) {
            val entry = owner?.registerProvider(TAB_STATE) { LinkedHashMap(registry.performSave()) }
            onDispose { entry?.unregister() }
        }
        val select: (MainSection) -> Unit = { section ->
            if (section != mainSection || allowParentSectionNavigation) {
                if (primary) tabStates[mainSection] = registry.performSave()
                openMainSection(section)
            }
        }
        Column(Modifier.fillMaxSize().glassBackdrop(glassPalette(dark), rememberReducedGlassEffects())
            .relayTabSwipe(primary && relayGesturesEnabled()) { step ->
                adjacentRelayTab(primaryTabs, mainSection, step)?.let(select)
            }) {
            Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars)) {
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { SectionContent() }
            }
            if (primary) {
                Box(relayNoticeClearance()) { RelayNavigation(mainSection, dark, select) }
            }
        }
    }

    private companion object {
        const val TAB_STATE = "relay_primary_tab_state"
        val primaryTabs = listOf(MainSection.Servers, MainSection.Subscriptions, MainSection.Settings)
        val tabStates = mutableMapOf<MainSection, Map<String, List<Any?>>>()
    }

    @Composable
    protected abstract fun SectionContent()

    private fun openMainSection(section: MainSection) {
        val options = ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out)
        startActivity(Intent(this, MainActivity::class.java).putExtra(MainSection.EXTRA, section.name), options.toBundle())
    }
}
