package com.v2ray.ang.ui.mobile

import com.v2ray.ang.handler.SubscriptionUpdater
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.compose.SettingsListItem
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import android.content.Intent
import androidx.compose.ui.draw.rotate
import android.os.Bundle
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import android.text.format.Formatter
import androidx.compose.ui.platform.LocalContext
import java.text.DateFormat
import java.util.Date
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import com.v2ray.ang.ui.mobile.compose.RelayRowSwipe
import com.v2ray.ang.ui.mobile.compose.subscriptionMarkerColor
import androidx.compose.runtime.produceState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.handler.subscriptionDisplayName
import com.v2ray.ang.handler.MmkvManager.rememberMmkvBool
import com.v2ray.ang.ui.mobile.base.DockedSectionActivity
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.ui.mobile.main.component.MainSection
import com.v2ray.ang.ui.mobile.compose.RelayPullRefresh
import com.v2ray.ang.ui.mobile.compose.relayGesturesEnabled
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassSectionControls
import com.v2ray.ang.ui.mobile.compose.GlassSectionHeader
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.softAccentSurface
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.compose.reorderableDragHandle
import com.v2ray.ang.ui.mobile.compose.QRCodeDialog
import com.v2ray.ang.ui.mobile.compose.SelectListDialog
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.SubscriptionsViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private enum class SubscriptionShareAction(@StringRes val labelRes: Int) {
    QRCode(R.string.share_subscription_qrcode),
    Clipboard(R.string.share_subscription_clipboard)
}

private data class SubscriptionDeleteTarget(val guid: String, val name: String)

class SubSettingActivity : DockedSectionActivity() {
    override val mainSection = MainSection.Subscriptions
    private val viewModel: SubscriptionsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    @Composable
    override fun SectionContent() {
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        GlassSectionControls {
            SubSettingScreen(
                viewModel = viewModel,
                isLoading = isLoading,
                onBackClick = { finish() },
                onAddClick = { startActivity(Intent(this, SubEditActivity::class.java)) },
                onImportClipboard = viewModel::importClipboard,
                onImportQr = { launchQRCodeScanner { scan -> scan?.let(viewModel::importText) } },
                onSubUpdate = { viewModel.updateSubscriptions() },
                onSingleSubUpdate = { subId -> viewModel.updateSubscriptions(subId) },
                onOpenSub = { subId ->
                    startActivity(Intent(this, MainActivity::class.java)
                        .putExtra(MainSection.EXTRA, MainSection.Servers.name)
                        .putExtra(MainSection.GROUP_EXTRA, subId))
                },
                onEditSub = { subId ->
                    startActivity(Intent(this, SubEditActivity::class.java).putExtra("subId", subId))
                },
                onRemoveSub = { subId -> removeSub(subId) },
                onShareQRCode = viewModel::shareQRCode,
                onShareClipboard = { url -> viewModel.shareClipboard(url) }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.reload()
    }

    private fun removeSub(subId: String) {
        viewModel.remove(subId)
    }
}

@Composable
fun SubSettingScreen(
    viewModel: SubscriptionsViewModel,
    isLoading: Boolean,
    onBackClick: () -> Unit,
    onAddClick: () -> Unit,
    onImportClipboard: () -> Unit,
    onImportQr: () -> Unit,
    onSubUpdate: () -> Unit,
    onSingleSubUpdate: (String) -> Unit,
    onOpenSub: (String) -> Unit,
    onEditSub: (String) -> Unit,
    onRemoveSub: (String) -> Unit,
    onShareQRCode: (String) -> Unit,
    onShareClipboard: (String) -> Unit
) {
    var disabling by remember { mutableStateOf<String?>(null) }
    var coloring by remember { mutableStateOf<String?>(null) }
    val dark = LocalDarkTheme.current
    val allSubscriptions by viewModel.subsFlow.collectAsStateWithLifecycle()
    val subscriptions = remember(allSubscriptions) {
        allSubscriptions.filter { it.guid != AppConfig.DEFAULT_SUBSCRIPTION_ID }
    }
    val serverCounts by viewModel.serverCounts.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val backgroundRefresh by viewModel.backgroundRefresh.collectAsStateWithLifecycle()
    val batchProgress by viewModel.batchProgress.collectAsStateWithLifecycle()
    val updating = refreshing.isNotEmpty() || batchProgress != null
    var removeTarget by remember { mutableStateOf<SubscriptionDeleteTarget?>(null) }

    var shareTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    val qrCodeBitmap by viewModel.qrCode.collectAsStateWithLifecycle()

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromGuid = from.key as? String
        val toGuid = to.key as? String
        if (fromGuid != null && toGuid != null) viewModel.move(fromGuid, toGuid)
    }

    val palette = glassPalette(LocalDarkTheme.current)
    val gestures = relayGesturesEnabled()
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            GlassSectionHeader(
                title = stringResource(R.string.glass_subscriptions),
                onBack = onBackClick,
                loading = isLoading,
            )
        },
    ) { innerPadding ->
        RelayPullRefresh(
            enabled = gestures && !isLoading && !updating && backgroundRefresh.isEmpty() &&
                subscriptions.any { it.subscription.enabled && it.subscription.url.isNotBlank() },
            refreshing = gestures && batchProgress != null,
            palette = palette, onRefresh = onSubUpdate,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize().verticalScrollbar(lazyListState),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            item(contentType = "subscription actions") {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Button(onClick = onAddClick, enabled = !isLoading, modifier = Modifier.fillMaxWidth().weight(1f),
                            shape = GlassCardShape, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            SubscriptionActionLabel(R.drawable.ic_add_24dp, R.string.soft_subscription)
                        }
                        OutlinedButton(onClick = onImportClipboard, enabled = !isLoading,
                            modifier = Modifier.fillMaxWidth().weight(1f), shape = GlassCardShape,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            SubscriptionActionLabel(R.drawable.ic_copy, R.string.soft_clipboard)
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        OutlinedButton(onClick = onImportQr, enabled = !isLoading,
                            modifier = Modifier.fillMaxWidth().weight(1f), shape = GlassCardShape,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            SubscriptionActionLabel(R.drawable.ic_scan_24dp, R.string.soft_qr)
                        }
                        OutlinedButton(onClick = onSubUpdate,
                            enabled = subscriptions.any { it.subscription.enabled && it.subscription.url.isNotBlank() } && !isLoading && !updating,
                            modifier = Modifier.fillMaxWidth().weight(1f), shape = GlassCardShape,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            val progress = batchProgress
                            if (progress == null) SubscriptionActionLabel(R.drawable.ic_refresh_24dp, R.string.soft_update_all)
                            else {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.relay_sub_progress, progress.first, progress.second))
                            }
                        }
                    }
                }
            }
            if (subscriptions.isEmpty()) item {
                Column(Modifier.fillMaxWidth().softAccentSurface(palette).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(painterResource(R.drawable.ic_subscriptions_24dp), null, tint = palette.accent)
                    Text(stringResource(R.string.title_update_subscription_no_subscription), color = palette.foreground,
                        style = MaterialTheme.typography.titleMedium)
                }
            }
            items(items = subscriptions, key = { it.guid }) { cache ->
                ReorderableItem(reorderableState, key = cache.guid) { isDragging ->
                    val handle = reorderableDragHandle()
                    var expandedUsage by remember(cache.guid) { mutableStateOf(false) }
                    val subscription = cache.subscription
                    val cardPalette = if (isDragging) palette.copy(edgeShadow = palette.accent) else palette
                    var showCardActions by remember { mutableStateOf(false) }
                    val canUpdate = subscription.url.isNotBlank() && subscription.enabled &&
                        !isLoading && !updating && cache.guid !in backgroundRefresh && cache.guid !in refreshing
                    Box {
                        RelayRowSwipe(gestures && !isDragging, canUpdate, palette,
                            { showCardActions = true }, { onSingleSubUpdate(cache.guid) },
                            R.drawable.ic_menu_24dp, R.drawable.ic_refresh_24dp) {
                        Row(Modifier.fillMaxWidth().glassSurface(cardPalette, GlassCardShape)
                            .combinedClickable(
                                onClick = { if (subscription.enabled) onOpenSub(cache.guid) else showCardActions = true },
                                onLongClickLabel = stringResource(R.string.acc_more),
                                onLongClick = { showCardActions = true },
                            )
                            .heightIn(min = if (palette.modern) 48.dp else 52.dp)
                            .padding(start = 12.dp, end = 4.dp, top = if (palette.modern) 0.dp else 4.dp, bottom = if (palette.modern) 0.dp else 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(painterResource(R.drawable.ic_subscriptions_24dp), null, tint = subscriptionMarkerColor(subscription.catalogColor, dark) ?: palette.accent)
                            Column(Modifier.weight(1f)) {
                                val label = remember(subscription) { subscriptionDisplayName(subscription) }
                                val caption = if (palette.modern && !expandedUsage) label?.let { com.v2ray.ang.ui.mobile.compose.compactLabel(it) } else label
                                Text(caption ?: stringResource(R.string.soft_subscription), color = palette.foreground,
                                    style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val context = LocalContext.current
                                if (!palette.modern || expandedUsage) serverCounts[cache.guid]?.let {
                                    Text(pluralStringResource(R.plurals.relay_server_count, it, it),
                                        color = palette.secondary, style = MaterialTheme.typography.labelMedium)
                                }
                                if (!palette.modern || expandedUsage) subscription.usageInfo?.let { usage ->
                                    val used = if (usage.trafficReported ?: (usage.used > 0)) {
                                        stringResource(R.string.relay_traffic_used, Formatter.formatShortFileSize(context, usage.used))
                                    } else null
                                    val quota = if (usage.quotaReported ?: (usage.total > 0)) {
                                        if (usage.total == 0L) stringResource(R.string.sub_info_unlimited)
                                        else stringResource(R.string.relay_traffic_limit, Formatter.formatShortFileSize(context, usage.total))
                                    } else null
                                    val remaining = usage.remainingBytes?.let {
                                        stringResource(R.string.relay_sub_traffic_remaining, Formatter.formatShortFileSize(context, it))
                                    }
                                    val trafficParts = listOfNotNull(remaining ?: used, quota)
                                    val trafficLabel = if (palette.modern && palette.liquidOpacity != null)
                                        trafficParts.joinToString("\n") { it.replace(' ', '\u00a0') }
                                    else trafficParts.joinToString(" · ")
                                    if (trafficLabel.isNotEmpty()) Text(trafficLabel,
                                        color = palette.secondary, style = MaterialTheme.typography.labelMedium)
                                    if (usage.expire in 1..253402300799L) {
                                        val expires = remember(usage.expire) {
                                            DateFormat.getDateInstance(DateFormat.SHORT).format(Date(usage.expire * 1000))
                                        }
                                        val days = usage.remainingDays(System.currentTimeMillis() / 1000) ?: 0
                                        val label = if (days == 0) stringResource(R.string.relay_sub_expired, expires)
                                            else pluralStringResource(R.plurals.relay_sub_days_remaining, days, days, expires)
                                        Text(label,
                                            color = palette.secondary, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            if (palette.modern) IconButton(onClick = { expandedUsage = !expandedUsage }) {
                                Icon(painterResource(R.drawable.ic_expand_more_24dp), stringResource(R.string.acc_more),
                                    Modifier.rotate(if (expandedUsage) 180f else 0f), tint = palette.secondary)
                            }
                            if (subscription.url.isNotBlank()) {
                                IconButton(
                                    onClick = { onSingleSubUpdate(cache.guid) },
                                    enabled = canUpdate,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    if (cache.guid in refreshing || cache.guid in backgroundRefresh) {
                                        CircularProgressIndicator(Modifier.size(19.dp), color = palette.accent,
                                            trackColor = Color.Transparent, strokeWidth = 2.dp)
                                    } else Icon(painterResource(R.drawable.ic_refresh_24dp),
                                        stringResource(R.string.title_sub_update), Modifier.size(19.dp))
                                }
                            }
                            Icon(painterResource(R.drawable.ic_menu_24dp), stringResource(R.string.browser_reorder),
                                handle.padding(9.dp), tint = palette.secondary)
                        }
                        }
                        DropdownMenu(showCardActions, onDismissRequest = { showCardActions = false }, containerColor = if (palette.liquidOpacity != null) palette.surfaceTop.copy(alpha = .94f) else palette.surfaceTop) {
                            if (subscription.lastUpdated > 0) {
                                DropdownMenuItem(enabled = false, onClick = {}, text = {
                                    Text(stringResource(R.string.relay_updated, Utils.formatTimestamp(subscription.lastUpdated)),
                                        color = palette.secondary, style = MaterialTheme.typography.labelSmall)
                                })
                            }
                            DropdownMenuItem(text = { Text(stringResource(if (subscription.enabled) R.string.relay_sub_disable else R.string.relay_sub_enable)) },
                                onClick = {
                                    showCardActions = false
                                    if (subscription.enabled) disabling = cache.guid
                                    else viewModel.setSubscriptionEnabled(cache.guid, true)
                                })
                            DropdownMenuItem(text = { Text(stringResource(R.string.relay_sub_color)) },
                                onClick = { showCardActions = false; coloring = cache.guid })
                            DropdownMenuItem(text = { Text(stringResource(R.string.acc_edit)) },
                                onClick = { showCardActions = false; onEditSub(cache.guid) })
                            if (subscription.url.isNotBlank()) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.acc_share_subscription)) },
                                    onClick = { showCardActions = false; shareTarget = cache.guid to subscription.url })
                            }
                            DropdownMenuItem(text = { Text(stringResource(R.string.acc_delete)) }, onClick = {
                                showCardActions = false
                                removeTarget = SubscriptionDeleteTarget(cache.guid, subscription.remarks)
                            })
                        }
                    }
                }
            }
        }
        }
    }

    disabling?.let { id ->
        val assigned by produceState<Boolean?>(null, id) { value = viewModel.usesSmartConnect(id) }
        AlertDialog(onDismissRequest = { disabling = null },
            title = { Text(stringResource(R.string.relay_sub_disable)) },
            text = { Text(stringResource(if (assigned == true) R.string.relay_sub_assigned else R.string.relay_sub_disable_hint)) },
            confirmButton = { TextButton(enabled = assigned != null, onClick = {
                viewModel.setSubscriptionEnabled(id, false); disabling = null
            }) { Text(stringResource(android.R.string.ok)) } },
            dismissButton = { TextButton(onClick = { disabling = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
    coloring?.let { id ->
        AlertDialog(onDismissRequest = { coloring = null },
            title = { Text(stringResource(R.string.relay_sub_color)) },
            text = {
                Column {
                    repeat(2) { row ->
                        Row {
                            repeat(4) { column ->
                                val index = row * 4 + column
                                IconButton(onClick = { viewModel.setSubscriptionColor(id, index); coloring = null }) {
                                    Icon(painterResource(R.drawable.ic_subscriptions_24dp),
                                        stringResource(R.string.relay_sub_color_option, index + 1),
                                        tint = subscriptionMarkerColor(index, dark) ?: palette.accent)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.setSubscriptionColor(id, null); coloring = null }) {
                Text(stringResource(R.string.relay_sub_color_reset))
            } },
            dismissButton = { TextButton(onClick = { coloring = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
    if (shareTarget != null) {
        val (_, url) = shareTarget!!
        SelectListDialog(
            options = SubscriptionShareAction.entries,
            optionText = { stringResource(it.labelRes) },
            onSelected = { action ->
                shareTarget = null
                when (action) {
                    SubscriptionShareAction.QRCode -> onShareQRCode(url)
                    SubscriptionShareAction.Clipboard -> onShareClipboard(url)
                }
            },
            onDismiss = { shareTarget = null }
        )
    }

    // QR Code Dialog
    if (qrCodeBitmap != null) {
        QRCodeDialog(
            bitmap = qrCodeBitmap,
            onDismiss = viewModel::dismissQRCode
        )
    }

    removeTarget?.let { target ->
        DeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_subscription_group),
            itemName = target.name,
            onConfirm = {
                removeTarget = null
                onRemoveSub(target.guid)
            },
            onDismiss = { removeTarget = null }
        )
    }

}

@Composable
internal fun RelaySubscriptionUpdateOptions(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var interval by remember { mutableStateOf(SubscriptionUpdater.globalInterval()) }
    var autoTest by rememberMmkvBool(AppConfig.PREF_AUTO_TEST_AFTER_UPDATE_SUBSCRIPTION, false)
    var autoSort by rememberMmkvBool(AppConfig.PREF_AUTO_SORT_AFTER_TEST, false)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.relay_subscription_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SettingsListItem(
                    title = stringResource(R.string.relay_sub_global_interval),
                    entries = SubscriptionUpdater.intervalChoices.map { subscriptionIntervalLabel(it) },
                    values = SubscriptionUpdater.intervalChoices.map(Long::toString),
                    selectedValue = interval.toString(),
                    onSelected = {
                        if (MmkvManager.encodeSettings(AppConfig.PREF_RELAY_SUB_INTERVAL, it)) {
                            interval = it.toLong()
                            SubscriptionUpdater.syncInherited(context)
                        }
                    },
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_auto_test_after_update_subscription),
                    summary = stringResource(R.string.summary_pref_auto_test_after_update_subscription),
                    checked = autoTest,
                    onCheckedChange = { autoTest = it },
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.title_pref_auto_sort_after_test),
                    summary = stringResource(R.string.summary_pref_auto_sort_after_test),
                    checked = autoSort,
                    enabled = autoTest,
                    onCheckedChange = { autoSort = it },
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } },
    )
}

@Composable
private fun RowScope.SubscriptionActionLabel(icon: Int, label: Int) {
    Icon(painterResource(icon), null, Modifier.size(17.dp))
    Spacer(Modifier.width(5.dp))
    Text(stringResource(label), Modifier.weight(1f, fill = false))
}

@Composable
internal fun subscriptionIntervalLabel(interval: Long): String = when (interval) {
    SubscriptionUpdater.INHERIT_INTERVAL -> stringResource(R.string.relay_sub_inherit_interval)
    0L -> stringResource(R.string.relay_sub_manual_only)
    4320L -> stringResource(R.string.relay_sub_three_days)
    10080L -> stringResource(R.string.relay_sub_seven_days)
    360L, 720L, 1440L, 2880L -> stringResource(R.string.relay_sub_hours, interval / 60)
    else -> stringResource(R.string.relay_sub_minutes, interval)
}
