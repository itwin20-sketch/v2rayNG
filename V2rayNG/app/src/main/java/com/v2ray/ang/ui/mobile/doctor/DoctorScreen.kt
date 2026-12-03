package com.v2ray.ang.ui.mobile.doctor

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.style.TextAlign
import com.v2ray.ang.ui.mobile.RelaySettingsCategory
import com.v2ray.ang.ui.mobile.compose.SettingsMenuItem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import com.v2ray.ang.R
import com.v2ray.ang.dto.DoctorRequest
import com.v2ray.ang.handler.ServiceAvailability
import com.v2ray.ang.handler.ServiceCatalog
import com.v2ray.ang.handler.ServiceIssue
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.vm.DoctorSnapshot
import com.v2ray.ang.vm.DoctorState
import com.v2ray.ang.vm.DoctorViewModel
import com.v2ray.ang.vm.label
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun DoctorScreen(
    state: DoctorState,
    doctor: DoctorViewModel,
    connected: Boolean,
    onBrowserTool: (RelaySettingsCategory) -> Unit,
    onDns: () -> Unit,
    onSystemVpn: () -> Unit,
    onLogs: () -> Unit,
    onExport: (String) -> Unit,
) {
    val palette = glassPalette(LocalDarkTheme.current)
    val snapshot = state.snapshot
    val score = connectionScore(state.scoreSamples, now = System.currentTimeMillis(),
        observedOutages = state.scoreOutages)
    val causes = likelyDoctorCauses(snapshot?.physical?.validated, snapshot?.probe)
    var showCauses by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var reserveGuid by rememberSaveable { mutableStateOf<String?>(null) }
    val checks = if (details) doctorChecks(snapshot) else emptyList()

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.doctor_title), Modifier.weight(1f), color = palette.foreground,
                    style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = { dialog = "report" }) { Text(stringResource(R.string.doctor_report)) }
            }
        }
        item {
            DoctorPanel(palette) {
                val status = when {
                    state.running != null -> R.string.svc_checking
                    connected -> R.string.relay_vpn_connected_notice
                    else -> R.string.doctor_tunnel_disconnected
                }
                Text(stringResource(status), color = palette.secondary, style = MaterialTheme.typography.labelLarge)
                ScoreCard(score, palette)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DoctorTab(R.string.doctor_quick, state.running == DoctorRequest.Quick, palette,
                        Modifier.weight(1f), enabled = state.running == null) { doctor.run(DoctorRequest.Quick) }
                    DoctorTab(R.string.doctor_deep, state.running == DoctorRequest.Deep, palette,
                        Modifier.weight(1f), enabled = state.running == null) { doctor.run(DoctorRequest.Deep) }
                }
                val first = causes.firstOrNull()
                when {
                    first != null -> {
                        Text(stringResource(first.title()), color = palette.foreground, style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(first.advice()), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                    }
                    snapshot?.probe != null -> Text(stringResource(R.string.doctor_no_findings),
                        color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                }
                if (causes.size > 1) {
                    TextButton(onClick = { showCauses = !showCauses }) {
                        Text(stringResource(if (showCauses) R.string.doctor_hide_causes else R.string.doctor_show_causes))
                    }
                    if (showCauses) causes.drop(1).forEach {
                        Text(stringResource(it.title()), color = palette.foreground, style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(it.advice()), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
                DoctorLink(if (details) R.string.doctor_hide_causes else R.string.doctor_technical_details) { details = !details }
                if (snapshot != null && (causes.isNotEmpty() || details)) {
                    DoctorLink(R.string.doctor_fix) { dialog = "fix" }
                }
                state.repairResult?.let {
                    Text(stringResource(if (it) R.string.doctor_sent else R.string.doctor_repair_blocked), color = palette.secondary)
                }
            }
        }
        items(checks, key = { it.title }) { DoctorCheckRow(it, palette) }
        if (details) item {
            DoctorPanel(palette) {
                score?.deductions?.forEach { (factor, points) ->
                    Text(stringResource(R.string.doctor_deduction, stringResource(factor.title()), points),
                        color = palette.secondary, style = MaterialTheme.typography.labelMedium)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.doctor_monitor), color = palette.foreground)
                        Text(stringResource(R.string.doctor_monitor_scope), color = palette.secondary,
                            style = MaterialTheme.typography.labelSmall)
                    }
                    Switch(state.monitor, doctor::setMonitor)
                }
            }
        }
        item {
            DoctorPanel(palette) {
                Text(stringResource(R.string.doctor_tools), color = palette.foreground, style = MaterialTheme.typography.titleMedium)
                DoctorLink(R.string.doctor_services) { dialog = "services" }
                DoctorLink(R.string.doctor_history) { dialog = "history-view" }
                DoctorLink(R.string.smart_journal) { dialog = "journal-view" }
                DoctorLink(R.string.glass_logs, onClick = onLogs)
                DoctorLink(R.string.doctor_browser_tools) { dialog = "browser" }
            }
        }
        item { Box(Modifier.height(6.dp)) }
    }

    when (dialog) {
        "services" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.doctor_services)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { Text(stringResource(R.string.svc_limit), style = MaterialTheme.typography.bodySmall) }
                    items(ServiceCatalog.defaults, key = { it.id }) { service ->
                        val result = snapshot?.probe?.services?.get(service.id)
                        val status = when (result?.availability) {
                            ServiceAvailability.Available -> CheckStatus.Good
                            ServiceAvailability.Unstable -> CheckStatus.Warning
                            ServiceAvailability.Unavailable -> CheckStatus.Bad
                            null -> CheckStatus.Unknown
                        }
                        Finding(service.name, status, result?.issue?.let { stringResource(it.explanation()) }
                            ?: stringResource(if (result == null) R.string.doctor_deep_hint else R.string.svc_limit),
                            result?.checkedAtMillis, palette, result?.latencyMillis?.let { stringResource(R.string.svc_latency, it) })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { doctor.run(DoctorRequest.Deep) }, enabled = state.running == null) {
                    Text(stringResource(R.string.doctor_deep))
                }
            },
            dismissButton = { CloseDoctorDialog { dialog = null } },
        )
        "browser" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.doctor_browser_tools)) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.relay_tool_browser_route), color = palette.secondary,
                        style = MaterialTheme.typography.bodySmall)
                    listOf(RelaySettingsCategory.MyIp, RelaySettingsCategory.DnsCheck,
                        RelaySettingsCategory.Speedtest, RelaySettingsCategory.ConnectionCheck)
                        .forEach { tool -> DoctorLink(tool.label) { dialog = null; onBrowserTool(tool) } }
                }
            },
            confirmButton = { CloseDoctorDialog { dialog = null } },
        )
        "history-view", "journal-view" -> {
            val journal = dialog == "journal-view"
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(stringResource(if (journal) R.string.smart_journal else R.string.doctor_history)) },
                text = {
                    LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (journal) {
                            if (state.journal.isEmpty()) item {
                                Text(stringResource(R.string.smart_history_empty), color = palette.secondary)
                            }
                            items(state.journal.take(12)) { Timed(stringResource(it.event.label()), it.time, palette) }
                        } else item { HistoryCard(state, palette) }
                    }
                },
                confirmButton = { CloseDoctorDialog { dialog = null } },
                dismissButton = {
                    TextButton(onClick = { dialog = if (journal) "journal" else "history" },
                        enabled = if (journal) state.journal.isNotEmpty() else state.history.isNotEmpty()) {
                        Text(stringResource(R.string.doctor_clear))
                    }
                },
            )
        }
        "fix" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.doctor_fix)) },
            text = {
                Column {
                    TextButton(onClick = { dialog = null; doctor.run(DoctorRequest.Quick) }) {
                        Text(stringResource(R.string.doctor_repeat))
                    }
                    TextButton(onClick = { dialog = null; doctor.run(DoctorRequest.Latency) }) {
                        Text(stringResource(R.string.doctor_remeasure))
                    }
                    TextButton(onClick = { dialog = "reconnect" }, enabled = state.canRepair) {
                        Text(stringResource(R.string.doctor_reconnect))
                    }
                    TextButton(onClick = { doctor.loadReserves(); dialog = "reserve" }, enabled = state.canRepair) {
                        Text(stringResource(R.string.doctor_reserve))
                    }
                    if (!state.canRepair) Text(stringResource(R.string.profile_protection_required))
                    TextButton(onClick = { dialog = null; onDns() }) { Text(stringResource(R.string.doctor_dns_settings)) }
                    TextButton(onClick = { dialog = null; onSystemVpn() }) { Text(stringResource(R.string.title_system_vpn_settings)) }
                }
            },
            confirmButton = { CloseDoctorDialog { dialog = null } },
        )
        "reserve" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.doctor_reserve)) },
            text = {
                val entries = state.reserves
                when {
                    entries == null -> Text(stringResource(R.string.svc_waiting))
                    entries.isEmpty() -> Text(stringResource(R.string.profile_no_server))
                    else -> LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(entries, key = { it.guid }) { server ->
                            TextButton(onClick = { reserveGuid = server.guid; dialog = "reserve-confirm" }) { Text(server.title) }
                        }
                    }
                }
            },
            confirmButton = { CloseDoctorDialog { dialog = null } },
        )
        "reconnect", "reserve-confirm" -> {
            val reserve = dialog == "reserve-confirm"
            AlertDialog(onDismissRequest = { dialog = null },
                title = { Text(stringResource(if (reserve) R.string.doctor_reserve else R.string.doctor_reconnect)) },
                text = { Text(stringResource(R.string.doctor_confirm_repair)) },
                confirmButton = {
                    TextButton(onClick = { dialog = null; doctor.repair(reserveGuid.takeIf { reserve }) }) { Text(stringResource(android.R.string.ok)) }
                }, dismissButton = { CloseDoctorDialog { dialog = null } })
        }
        "report" -> {
            val text = formattedReport(DoctorReport.from(snapshot?.probe, causes, state.scoreSamples, state.scoreOutages, snapshot?.physical?.network))
            AlertDialog(onDismissRequest = { dialog = null },
                title = { Text(stringResource(R.string.doctor_report)) },
                text = { Column {
                    Text(stringResource(R.string.doctor_redacted), style = MaterialTheme.typography.bodySmall)
                    Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                } },
                confirmButton = { TextButton(onClick = { dialog = null; onExport(text) }) {
                    Text(stringResource(R.string.doctor_share))
                } }, dismissButton = { CloseDoctorDialog { dialog = null } })
        }
        "history", "journal" -> {
            val journal = dialog == "journal"
            AlertDialog(onDismissRequest = { dialog = null },
                title = { Text(stringResource(R.string.doctor_clear)) },
                text = { Text(stringResource(if (journal) R.string.smart_journal else R.string.doctor_history)) },
                confirmButton = { TextButton(onClick = {
                    dialog = null
                    if (journal) doctor.clearJournal() else doctor.clearHistory()
                }) { Text(stringResource(R.string.acc_delete)) } },
                dismissButton = { CloseDoctorDialog { dialog = null } })
        }
    }
}

@Composable
private fun CloseDoctorDialog(onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(stringResource(android.R.string.cancel)) }
}

@Composable
private fun DoctorTab(
    @StringRes label: Int,
    active: Boolean,
    palette: GlassPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier.glassSurface(palette, GlassCardShape)
        .background(palette.accent.copy(alpha = if (active) 0.15f else 0f), GlassCardShape)) {
        Text(stringResource(label), color = if (enabled || active) palette.foreground else palette.secondary)
    }
}

@Composable
private fun DoctorPanel(palette: GlassPalette, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
}

@Composable
private fun DoctorLink(@StringRes label: Int, onClick: () -> Unit) {
    SettingsMenuItem(title = stringResource(label), onClick = onClick)
}

@Composable
private fun ScoreCard(score: DoctorScore?, palette: GlassPalette) {
    val value = score?.let { stringResource(R.string.doctor_score_number, it.value) }
        ?: stringResource(R.string.doctor_insufficient)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.doctor_score), Modifier.weight(1f), color = palette.foreground,
            style = MaterialTheme.typography.titleMedium)
        Text(value, Modifier.weight(1f), color = if (score == null) palette.secondary else palette.accent,
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
    }
}

@Composable
private fun warningColor() = if (LocalDarkTheme.current) Color(0xFFFFBC75) else Color(0xFF945213)

private enum class CheckStatus(@param:StringRes val label: Int) {
    Good(R.string.svc_available), Warning(R.string.svc_unstable), Bad(R.string.svc_unavailable), Unknown(R.string.svc_unchecked);

    @Composable fun color(palette: GlassPalette) = when (this) {
        Good -> palette.connected
        Warning -> warningColor()
        Bad -> MaterialTheme.colorScheme.error
        Unknown -> palette.secondary
    }
}

private data class DoctorCheck(
    @param:StringRes val title: Int,
    val status: CheckStatus,
    @param:StringRes val note: Int,
    val at: Long?,
    val detail: String? = null,
)

@Composable
private fun DoctorCheckRow(check: DoctorCheck, palette: GlassPalette) {
    DoctorPanel(palette) {
        Finding(stringResource(check.title), check.status, stringResource(check.note), check.at, palette, check.detail)
    }
}

@Composable
private fun Finding(title: String, status: CheckStatus, note: String, at: Long?, palette: GlassPalette, detail: String?) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded },
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()) {
            Text(title, Modifier.weight(1f), color = palette.foreground, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(status.label), color = status.color(palette), style = MaterialTheme.typography.labelMedium)
            Icon(painterResource(R.drawable.ic_expand_more_24dp), null, Modifier.size(18.dp).rotate(if (expanded) 180f else 0f),
                tint = palette.secondary)
        }
        if (expanded) {
            if (detail != null) Text(detail, color = palette.foreground, style = MaterialTheme.typography.bodyMedium)
            Text(note, color = palette.secondary, style = MaterialTheme.typography.bodySmall)
            if (at != null) Text(stringResource(R.string.svc_last_at, doctorTime(at)), color = palette.secondary,
                style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun checkStatus(value: Boolean?) = when (value) {
    true -> CheckStatus.Good
    false -> CheckStatus.Bad
    null -> CheckStatus.Unknown
}

@Composable
private fun doctorChecks(state: DoctorSnapshot?): List<DoctorCheck> {
    if (state == null) return emptyList()
    val probe = state.probe
    val link = state.link
    val egress = probe?.egress
    val samples = probe?.samples.orEmpty()
    val successful = samples.mapNotNull { it.latency }
    val native = when {
        samples.isEmpty() -> CheckStatus.Unknown
        successful.isEmpty() -> CheckStatus.Bad
        successful.size < samples.size -> CheckStatus.Warning
        else -> CheckStatus.Good
    }
    val mtuWarning = link?.ipv6 == true && link.mtu?.let { it < 1280 } == true
    val average = successful.takeIf { it.isNotEmpty() }?.average()?.toLong()
    val byFamily = { local: Boolean?, observed: String? -> if (observed != null) CheckStatus.Good
        else if (local == true) CheckStatus.Warning else CheckStatus.Unknown }
    val unmatchedFamily = (link?.defaultIpv4 == false && egress?.ipv4 != null) ||
        (link?.defaultIpv6 == false && egress?.ipv6 != null)
    val route = probe?.routes.orEmpty().map { stringResource(it.title()) }.joinToString(" / ").ifEmpty { null }
    return listOf(
        DoctorCheck(R.string.doctor_physical, if (state.physical?.validated == false) CheckStatus.Warning else checkStatus(state.physical?.validated), R.string.doctor_physical_note,
            state.physical?.let { state.at }, state.physical?.network?.let { stringResource(it.title()) }),
        DoctorCheck(R.string.doctor_server, native, R.string.doctor_server_note, samples.lastOrNull()?.at),
        DoctorCheck(R.string.doctor_core, checkStatus(probe?.core), R.string.doctor_core_note, probe?.at),
        DoctorCheck(R.string.doctor_tunnel, checkStatus(probe?.tunnel), R.string.doctor_tunnel_note, probe?.at),
        DoctorCheck(R.string.glass_home_external_ip, checkStatus(true.takeIf { egress?.ipv4 != null || egress?.ipv6 != null }),
            R.string.doctor_egress_note, egress?.let { state.at }, listOfNotNull(egress?.ipv4, egress?.ipv6).joinToString(" · ").ifEmpty { null }),
        DoctorCheck(R.string.doctor_country, checkStatus(true.takeIf { egress?.country != null }), R.string.doctor_egress_note,
            egress?.let { state.at }, egress?.country),
        DoctorCheck(R.string.doctor_dns, checkStatus(egress?.dns), R.string.doctor_dns_note,
            egress?.let { state.at }, link?.dnsServers?.let { stringResource(R.string.doctor_dns_count, it) }),
        DoctorCheck(R.string.doctor_ipv4, byFamily(link?.ipv4, egress?.ipv4), R.string.doctor_family_note, state.at.takeIf { link != null || egress != null }),
        DoctorCheck(R.string.doctor_ipv6, byFamily(link?.ipv6, egress?.ipv6), R.string.doctor_family_note, state.at.takeIf { link != null || egress != null }),
        DoctorCheck(R.string.doctor_leaks, if (unmatchedFamily) CheckStatus.Warning else CheckStatus.Unknown,
            R.string.doctor_leak_scope, state.at.takeIf { unmatchedFamily }),
        DoctorCheck(R.string.doctor_latency, checkStatus(true.takeIf { average != null }), R.string.doctor_server_note,
            samples.lastOrNull()?.at, average?.let { stringResource(R.string.svc_latency, it) }),
        DoctorCheck(R.string.doctor_stability,
            if (samples.size < 3) CheckStatus.Unknown
            else if (successful.size == samples.size && (connectionScore(samples)?.deductions?.get(DoctorFactor.Variability) ?: 0) < 8)
                CheckStatus.Good else CheckStatus.Warning, R.string.doctor_sample_note, samples.lastOrNull()?.at,
            samples.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.doctor_success_count, successful.size, samples.size) }),
        DoctorCheck(R.string.doctor_loss, CheckStatus.Unknown, R.string.doctor_loss_note, null),
        DoctorCheck(R.string.doctor_mtu, if (mtuWarning) CheckStatus.Warning else checkStatus(true.takeIf { link?.mtu != null }), R.string.doctor_mtu_note,
            link?.let { state.at }, link?.mtu?.let { stringResource(R.string.doctor_mtu_value, it) }),
        DoctorCheck(R.string.doctor_route, when {
            route != null -> CheckStatus.Good
            probe?.diagnosticRoute == false && probe.core && probe.tunnel -> CheckStatus.Warning
            else -> CheckStatus.Unknown
        },
            if (probe?.customConfiguration == true && !probe.transportAvailable) R.string.svc_custom_no_route
            else R.string.doctor_route_note, probe?.at, route),
        DoctorCheck(R.string.doctor_kill, checkStatus(probe?.lockdown), R.string.profile_protection_hint, probe?.at),
    )
}

@Composable
private fun HistoryCard(state: DoctorState, palette: GlassPalette) {
    var week by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable(week) { mutableIntStateOf(-1) }
    val now = System.currentTimeMillis()
    val period = if (week) DOCTOR_RETENTION_MS else DOCTOR_DAY_MS
    val recent = state.history.filter { it.at >= now - period }
    val buckets = doctorBuckets(recent, now, period)
    DoctorPanel(palette) {
        Text(stringResource(R.string.doctor_stability), color = palette.foreground, style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DoctorTab(R.string.doctor_day, !week, palette, Modifier.weight(1f)) { week = false }
            DoctorTab(R.string.doctor_week, week, palette, Modifier.weight(1f)) { week = true }
        }
        Row(Modifier.fillMaxWidth().height(70.dp), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            buckets.forEachIndexed { index, bucket ->
                val content = stringResource(R.string.doctor_success_count, bucket.successes, bucket.successes + bucket.failures)
                Box(Modifier.weight(1f).height(70.dp).clickable(role = Role.Button, onClick = { selected = index })
                    .semantics { contentDescription = content }, contentAlignment = Alignment.BottomCenter) {
                    val fraction = bucket.fraction
                    val tint = if (fraction == null) palette.secondary.copy(alpha = 0.28f)
                    else if (fraction >= 0.85f) palette.connected else warningColor()
                    Box(Modifier.fillMaxWidth().height((7 + 54 * (fraction ?: 0f)).dp)
                        .background(tint.copy(alpha = if (index == selected) 1f else 0.71f), RoundedCornerShape(5.dp)))
                }
            }
        }
        if (selected in buckets.indices) {
            val bucket = buckets[selected]
            val start = now - period + selected * period / buckets.size
            val end = start + period / buckets.size
            Text(stringResource(R.string.doctor_history_bucket, doctorTime(start), doctorTime(end),
                bucket.successes, bucket.successes + bucket.failures), color = palette.secondary)
        } else Text(stringResource(R.string.doctor_history_hint), color = palette.secondary)
        val failures = recent.count { it.type == DoctorObservation.Outage }
        val recoveries = recent.count { it.type == DoctorObservation.Reconnect }
        Text(stringResource(R.string.doctor_history_counts, failures, recoveries), color = palette.foreground)
        val durations = recent.filter { it.type == DoctorObservation.Session }.mapNotNull { it.value }
        if (durations.isNotEmpty()) {
            Text(stringResource(R.string.doctor_duration, durations.sum() / 60_000), color = palette.secondary)
        }
        for (network in listOf(ProfileNetwork.Wifi, ProfileNetwork.Mobile)) {
            val samples = recent.filter { it.network == network }
            val latencies = samples.filter { it.type == DoctorObservation.Success }.mapNotNull { it.value }
            val detail = if (latencies.isEmpty()) stringResource(R.string.doctor_insufficient)
            else stringResource(R.string.doctor_average, latencies.average().toLong(), latencies.size)
            Text("${stringResource(network.title())} · $detail", color = palette.secondary)
        }
        val events = recent.asReversed().filter { it.type !in setOf(DoctorObservation.Success, DoctorObservation.Failure) }.take(14)
        if (events.isEmpty()) Text(stringResource(R.string.doctor_history_empty), color = palette.secondary)
        events.forEach { entry ->
            val title = when (entry.type) {
                DoctorObservation.Outage -> stringResource(R.string.smart_event_outage)
                DoctorObservation.Reconnect -> stringResource(R.string.smart_event_recovered)
                DoctorObservation.Session -> stringResource(R.string.doctor_duration, (entry.value ?: 0) / 60_000)
                DoctorObservation.IpChange -> stringResource(R.string.doctor_ip_change)
                else -> return@forEach
            }
            Timed(title, entry.at, palette)
        }
    }
}

@Composable
private fun Timed(detail: String, time: Long, palette: GlassPalette) {
    Column {
        Text(detail, color = palette.foreground, style = MaterialTheme.typography.bodySmall)
        Text(doctorTime(time), color = palette.secondary, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun doctorTime(time: Long): String {
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.ENGLISH
    return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale).format(Date(time))
}

@Composable
private fun formattedReport(report: DoctorReport): String {
    val score = report.score?.let { stringResource(R.string.doctor_score_number, it) } ?: stringResource(R.string.doctor_insufficient)
    val samples = stringResource(R.string.doctor_success_count, report.successful, report.attempts)
    val latency = report.averageLatency?.let { stringResource(R.string.svc_latency, it) }
    val components = listOf(R.string.doctor_core to report.core, R.string.doctor_tunnel to report.tunnel,
        R.string.doctor_kill to report.lockdown).map { (entry, state) ->
        "${stringResource(entry)} · ${stringResource(checkStatus(state).label)}"
    }
    val causes = report.causes.map { stringResource(it.title()) }
    val scope = report.routes.map { stringResource(it.title()) } +
        listOfNotNull(report.network?.let { stringResource(it.title()) },
            stringResource(R.string.doctor_services_tested, report.servicesChecked))
    return (listOf(stringResource(R.string.doctor_title), score, samples) + listOfNotNull(latency) + components + scope + causes)
        .joinToString("\n")
}

private fun ProfileNetwork.title() = when (this) {
    ProfileNetwork.Wifi -> R.string.profile_wifi
    ProfileNetwork.Mobile -> R.string.profile_mobile
    ProfileNetwork.Offline -> R.string.profile_offline
    ProfileNetwork.Other -> R.string.profile_network_other
}

private fun DoctorCause.title() = when (this) {
    DoctorCause.Physical -> R.string.doctor_cause_physical
    DoctorCause.Server -> R.string.doctor_cause_server
    DoctorCause.Dns -> R.string.doctor_cause_dns
    DoctorCause.Tls -> R.string.doctor_cause_tls
    DoctorCause.Unstable -> R.string.doctor_cause_unstable
    DoctorCause.Region -> R.string.doctor_cause_region
    DoctorCause.Routing -> R.string.doctor_cause_route
    DoctorCause.Service -> R.string.doctor_cause_service
    DoctorCause.Tunnel -> R.string.doctor_cause_tunnel
    DoctorCause.Tcp -> R.string.doctor_cause_tcp
    DoctorCause.Https -> R.string.doctor_cause_https
    DoctorCause.Timeout -> R.string.svc_issue_timeout
}

private fun com.v2ray.ang.dto.DoctorRoute.title() = when (this) {
    com.v2ray.ang.dto.DoctorRoute.NativeOutbound -> R.string.doctor_route_native
    com.v2ray.ang.dto.DoctorRoute.LoopbackProxy -> R.string.doctor_route_proxy
}

private fun DoctorCause.advice() = when (this) {
    DoctorCause.Physical -> R.string.doctor_advice_physical
    DoctorCause.Tunnel, DoctorCause.Routing -> R.string.doctor_advice_tunnel
    DoctorCause.Server, DoctorCause.Tcp -> R.string.doctor_advice_tcp
    DoctorCause.Dns -> R.string.doctor_advice_dns
    DoctorCause.Tls -> R.string.doctor_advice_tls
    else -> R.string.doctor_advice_service
}

private fun DoctorFactor.title() = when (this) {
    DoctorFactor.Availability -> R.string.doctor_server
    DoctorFactor.Latency -> R.string.doctor_latency
    DoctorFactor.Variability -> R.string.doctor_stability
    DoctorFactor.Outages -> R.string.relay_score_outages
}

private fun ServiceIssue.explanation() = when (this) {
    ServiceIssue.Redirect -> R.string.svc_issue_redirect
    ServiceIssue.AccessDenied -> R.string.svc_issue_denied
    ServiceIssue.RateLimited -> R.string.svc_issue_rate
    ServiceIssue.Http -> R.string.svc_issue_http
    ServiceIssue.Slow -> R.string.svc_issue_slow
    ServiceIssue.Dns -> R.string.svc_issue_dns
    ServiceIssue.DnsResolver -> R.string.svc_issue_resolver
    ServiceIssue.Tls -> R.string.svc_issue_tls
    ServiceIssue.Proxy -> R.string.svc_issue_proxy
    ServiceIssue.Timeout -> R.string.svc_issue_timeout
    ServiceIssue.Transport -> R.string.svc_issue_transport
    ServiceIssue.Tcp -> R.string.doctor_cause_tcp
}
