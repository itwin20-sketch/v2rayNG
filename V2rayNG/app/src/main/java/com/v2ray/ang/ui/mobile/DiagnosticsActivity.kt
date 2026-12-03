package com.v2ray.ang.ui.mobile

import android.content.Intent
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.DockedSectionActivity
import com.v2ray.ang.ui.mobile.doctor.DoctorScreen
import com.v2ray.ang.ui.mobile.main.component.MainSection
import com.v2ray.ang.vm.DoctorViewModel
import com.v2ray.ang.vm.SettingsViewModel

class DiagnosticsActivity : DockedSectionActivity() {
    override val mainSection = MainSection.Diagnostics
    private val doctor by viewModels<DoctorViewModel> { DoctorViewModel.Factory(application, connectionViewModel) }
    private val settings by viewModels<SettingsViewModel>()

    override fun onResume() {
        super.onResume()
        doctor.setForeground(true)
    }

    override fun onPause() {
        doctor.setForeground(false)
        super.onPause()
    }

    @Composable
    override fun SectionContent() {
        val state by doctor.state.collectAsStateWithLifecycle()
        val connection by connectionViewModel.uiState.collectAsStateWithLifecycle()
        DoctorScreen(state, doctor, connection.isRunning,
            onBrowserTool = { tool -> tool.browserUrl?.let { openRelayBrowserTool(it) } },
            onDns = { startActivity(Intent(this, SettingsActivity::class.java)) },
            onSystemVpn = { settings.openSystemVpnSettings(this) },
            onLogs = { startActivity(Intent(this, LogcatActivity::class.java)) },
            onExport = { text ->
                val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                startActivity(Intent.createChooser(intent, getString(R.string.doctor_report)))
            })
    }
}
