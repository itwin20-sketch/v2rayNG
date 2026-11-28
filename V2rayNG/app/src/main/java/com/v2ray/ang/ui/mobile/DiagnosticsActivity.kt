package com.v2ray.ang.ui.mobile

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.DockedSectionActivity
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.main.component.MainSection
import com.v2ray.ang.ui.mobile.main.component.connectionTestText

import com.v2ray.ang.vm.SmartConnectStatus
import com.v2ray.ang.vm.SmartJournal
import com.v2ray.ang.vm.SmartJournalEntry
import com.v2ray.ang.vm.label
import java.text.DateFormat
import java.util.Date

class DiagnosticsActivity : DockedSectionActivity() {
    override val mainSection = MainSection.Diagnostics

    @Composable
    override fun SectionContent() {
        val state by connectionViewModel.uiState.collectAsStateWithLifecycle()
        var showHistory by rememberSaveable { mutableStateOf(false) }
        val phase by SmartConnectStatus.phase.collectAsStateWithLifecycle()
        val history by produceState(emptyList<SmartJournalEntry>(), showHistory, phase) {
            value = if (showHistory) SmartJournal.read() else emptyList()
        }
        val palette = glassPalette(LocalDarkTheme.current)
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.glass_home_diagnostics), color = palette.foreground,
                style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape).padding(12.dp)) {
                Text(
                    connectionViewModel.connectionTestText(state)
                        ?: stringResource(if (state.isRunning) R.string.glass_home_no_test else R.string.connection_not_connected),
                    color = palette.foreground,
                )
                TextButton(
                    onClick = { connectionViewModel.testCurrentServerRealPing() },
                    enabled = state.isRunning && !state.isTesting,
                ) { Text(stringResource(R.string.svc_test)) }
            }
            Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                TextButton(onClick = { showHistory = !showHistory }) {
                    Text(stringResource(R.string.smart_journal))
                }
                if (showHistory) {
                    if (history.isEmpty()) Text(stringResource(R.string.smart_history_empty), color = palette.secondary)
                    val dateFormat = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    history.forEach { entry ->
                        Column(Modifier.fillMaxWidth().padding(bottom = 5.dp)) {
                            Text(stringResource(entry.event.label()), color = palette.foreground)
                            Text(dateFormat.format(Date(entry.time)), color = palette.secondary,
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            TextButton(
                onClick = { startActivity(Intent(this@DiagnosticsActivity, LogcatActivity::class.java)) },
                modifier = Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape),
            ) { Text(stringResource(R.string.glass_logs)) }
        }
    }
}
