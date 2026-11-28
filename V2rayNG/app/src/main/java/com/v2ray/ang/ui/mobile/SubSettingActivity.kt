package com.v2ray.ang.ui.mobile

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.MmkvManager.rememberMmkvBool
import com.v2ray.ang.ui.mobile.base.DockedSectionActivity
import com.v2ray.ang.ui.mobile.main.component.MainSection
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassSectionControls
import com.v2ray.ang.ui.mobile.compose.GlassSectionHeader
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.glassPalette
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
                onSubUpdate = { viewModel.updateSubscriptions() },
                onSingleSubUpdate = { subId -> viewModel.updateSubscriptions(subId) },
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
    onSubUpdate: () -> Unit,
    onSingleSubUpdate: (String) -> Unit,
    onEditSub: (String) -> Unit,
    onRemoveSub: (String) -> Unit,
    onShareQRCode: (String) -> Unit,
    onShareClipboard: (String) -> Unit
) {
    val subscriptions by viewModel.subsFlow.collectAsStateWithLifecycle()
    var showUpdateDialog by remember { mutableStateOf(false) }
    var pendingUpdateSubId by remember { mutableStateOf<String?>(null) }
    var removeTarget by remember { mutableStateOf<SubscriptionDeleteTarget?>(null) }
    val confirmRemove = MmkvManager.decodeSettingsBool(AppConfig.PREF_CONFIRM_REMOVE, false)

    var shareTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    val qrCodeBitmap by viewModel.qrCode.collectAsStateWithLifecycle()

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromGuid = from.key as? String
        val toGuid = to.key as? String
        if (fromGuid != null && toGuid != null) viewModel.move(fromGuid, toGuid)
    }

    val palette = glassPalette(LocalDarkTheme.current)
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            GlassSectionHeader(
                title = stringResource(R.string.glass_subscriptions),
                onBack = onBackClick,
                loading = isLoading,
            ) {
                IconButton(onClick = onAddClick) {
                    Icon(painterResource(R.drawable.ic_add_24dp), stringResource(R.string.acc_add_subscription),
                        tint = palette.accent)
                }
                IconButton(enabled = subscriptions.isNotEmpty() && !isLoading, onClick = {
                    pendingUpdateSubId = null
                    showUpdateDialog = true
                }) {
                    Icon(painterResource(R.drawable.ic_restore_24dp), stringResource(R.string.acc_update_subscriptions))
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize().padding(innerPadding).verticalScrollbar(lazyListState),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            if (subscriptions.isEmpty()) item {
                Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(painterResource(R.drawable.ic_subscriptions_24dp), null, tint = palette.accent)
                    Text(stringResource(R.string.title_update_subscription_no_subscription), color = palette.foreground,
                        style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onAddClick) { Text(stringResource(R.string.acc_add_subscription)) }
                }
            }
            items(items = subscriptions, key = { it.guid }) { cache ->
                ReorderableItem(reorderableState, key = cache.guid) { isDragging ->
                    val handle = reorderableDragHandle()
                    val subscription = cache.subscription
                    val cardPalette = if (isDragging) palette.copy(edgeShadow = palette.accent) else palette
                    Column(Modifier.fillMaxWidth().glassSurface(cardPalette, GlassCardShape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Icon(painterResource(R.drawable.ic_subscriptions_24dp), null, tint = palette.accent)
                            Column(Modifier.weight(1f)) {
                                Text(subscription.remarks, color = palette.foreground,
                                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (subscription.url.isNotEmpty()) Text(subscription.url, color = palette.secondary,
                                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Switch(
                                checked = subscription.enabled,
                                onCheckedChange = { checked ->
                                    viewModel.update(cache.guid, subscription.copy().apply { enabled = checked })
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = palette.backdropTop,
                                    checkedTrackColor = palette.accent),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            val usage = subscription.usageInfo
                            if (usage != null) {
                                val total = if (usage.total > 0L) usage.total.toTrafficString()
                                else stringResource(R.string.sub_info_unlimited)
                                Text(stringResource(R.string.sub_info_traffic, usage.used.toTrafficString(), total),
                                    Modifier.weight(1f), color = palette.secondary, style = MaterialTheme.typography.labelMedium)
                            }
                            Text(Utils.formatTimestamp(subscription.lastUpdated), color = palette.secondary,
                                style = MaterialTheme.typography.labelMedium)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically) {
                            if (subscription.url.isNotEmpty()) {
                                IconButton(enabled = !isLoading, onClick = {
                                    pendingUpdateSubId = cache.guid
                                    showUpdateDialog = true
                                }) {
                                    Icon(painterResource(R.drawable.ic_refresh_24dp), stringResource(R.string.title_sub_update))
                                }
                                IconButton(onClick = { shareTarget = cache.guid to subscription.url }) {
                                    Icon(painterResource(R.drawable.ic_share_24dp), stringResource(R.string.acc_share_subscription))
                                }
                            }
                            IconButton(onClick = { onEditSub(cache.guid) }) {
                                Icon(painterResource(R.drawable.ic_edit_24dp), stringResource(R.string.acc_edit))
                            }
                            IconButton(onClick = {
                                if (confirmRemove) removeTarget = SubscriptionDeleteTarget(cache.guid, subscription.remarks)
                                else onRemoveSub(cache.guid)
                            }) {
                                Icon(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.acc_delete))
                            }
                            Icon(painterResource(R.drawable.ic_menu_24dp), stringResource(R.string.browser_reorder),
                                handle.padding(12.dp), tint = palette.secondary)
                        }
                    }
                }
            }
        }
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

    if (showUpdateDialog) {

        var updateSubscription by rememberMmkvBool(AppConfig.PREF_UPDATE_SUBSCRIPTION, false)
        var autoTestAfterUpdateSubscription by rememberMmkvBool(AppConfig.PREF_AUTO_TEST_AFTER_UPDATE_SUBSCRIPTION, false)
        var autoRemoveInvalidAfterTest by rememberMmkvBool(AppConfig.PREF_AUTO_REMOVE_INVALID_AFTER_TEST, false)
        var autoSortAfterTest by rememberMmkvBool(AppConfig.PREF_AUTO_SORT_AFTER_TEST, false)

        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            text = {
                Column {
                    SettingsSwitchItem(
                        title = stringResource(R.string.title_sub_update),
                        checked = updateSubscription,
                        onCheckedChange = { updateSubscription = it }
                    )
                    SettingsSwitchItem(
                        title = stringResource(R.string.title_pref_auto_test_after_update_subscription),
                        summary = stringResource(R.string.summary_pref_auto_test_after_update_subscription),
                        checked = autoTestAfterUpdateSubscription,
                        onCheckedChange = { autoTestAfterUpdateSubscription = it }
                    )
                    SettingsSwitchItem(
                        title = stringResource(R.string.title_pref_auto_remove_invalid_after_test),
                        summary = stringResource(R.string.summary_pref_auto_remove_invalid_after_test),
                        checked = autoRemoveInvalidAfterTest,
                        enabled = autoTestAfterUpdateSubscription,
                        onCheckedChange = { autoRemoveInvalidAfterTest = it }
                    )
                    SettingsSwitchItem(
                        title = stringResource(R.string.title_pref_auto_sort_after_test),
                        summary = stringResource(R.string.summary_pref_auto_sort_after_test),
                        checked = autoSortAfterTest,
                        enabled = autoTestAfterUpdateSubscription,
                        onCheckedChange = { autoSortAfterTest = it }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showUpdateDialog = false
                    val targetId = pendingUpdateSubId
                    if (targetId != null) {
                        onSingleSubUpdate(targetId)
                    } else {
                        onSubUpdate()
                    }
                }) {
                    Text(text = stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateDialog = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
