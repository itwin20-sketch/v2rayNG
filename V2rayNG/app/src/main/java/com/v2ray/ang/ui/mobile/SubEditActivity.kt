package com.v2ray.ang.ui.mobile

import com.v2ray.ang.handler.SubscriptionUpdater
import com.v2ray.ang.ui.mobile.compose.SettingsListItem
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassSectionControls
import com.v2ray.ang.ui.mobile.compose.GlassSectionHeader
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.glassBackdrop
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.compose.rememberReducedGlassEffects
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.mobile.compose.FormTextField
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.ServerSelectListDialog
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.SubEditViewModel
import kotlinx.coroutines.launch

class SubEditActivity : BaseComponentActivity() {
    private val viewModel: SubEditViewModel by viewModels()

    private val editSubId by lazy { intent.getStringExtra("subId").orEmpty() }
    private lateinit var suggestions: List<String>
    private lateinit var subItem: SubscriptionItem

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observeViewModel()

        suggestions = viewModel.getProfileSuggestions()
        subItem = viewModel.loadSubscription(editSubId)
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    when (event) {
                        is SubEditViewModel.SubEditViewModelEvent.SaveSuccess,
                        is SubEditViewModel.SubEditViewModelEvent.DeleteSuccess -> {
                            finish()
                        }
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        SubEditScreen(
            editSubId = editSubId,
            initial = subItem,
            profileSuggestions = suggestions,
            onBackClick = { finish() },
            onSave = { item -> viewModel.saveSubscription(editSubId, item) },
            onDelete = { viewModel.deleteSubscription(editSubId) }
        )
    }
}

@Composable
fun SubEditScreen(
    editSubId: String,
    initial: SubscriptionItem,
    profileSuggestions: List<String>,
    onBackClick: () -> Unit,
    onSave: (SubscriptionItem) -> Unit,
    onDelete: () -> Unit
) {
    var remarks by rememberSaveable { mutableStateOf(initial.remarks.orEmpty()) }
    var isRemarksError by rememberSaveable { mutableStateOf(false) }
    var url by rememberSaveable { mutableStateOf(initial.url.orEmpty()) }
    var isUrlError by rememberSaveable { mutableStateOf(false) }
    var userAgent by rememberSaveable { mutableStateOf(initial.userAgent.orEmpty()) }
    var requestHeaders by rememberSaveable { mutableStateOf(initial.requestHeaders.orEmpty()) }
    var filter by rememberSaveable { mutableStateOf(initial.filter ?: "") }
    var enabled by rememberSaveable { mutableStateOf(initial.enabled) }
    var updateInterval by rememberSaveable { mutableStateOf(if (initial.inheritUpdateInterval) SubscriptionUpdater.INHERIT_INTERVAL else if (initial.autoUpdate) initial.updateInterval else 0L) }
    var wifiOnly by rememberSaveable { mutableStateOf(initial.autoUpdateWifiOnly) }
    var lowTrafficReminder by rememberSaveable { mutableStateOf(initial.lowTrafficReminder) }
    var expiryReminders by rememberSaveable { mutableStateOf(initial.expiryReminders != false) }
    var allowInsecureUrl by rememberSaveable { mutableStateOf(initial.allowInsecureUrl) }
    var prevProfile by rememberSaveable { mutableStateOf(initial.prevProfile ?: "") }
    var nextProfile by rememberSaveable { mutableStateOf(initial.nextProfile ?: "") }

    val disabling = initial.enabled && !enabled && editSubId.isNotBlank()
    val assigned by produceState<Boolean?>(null, editSubId) {
        value = if (editSubId.isBlank()) false else withContext(Dispatchers.IO) {
            MmkvManager.subscriptionUsedBySmartConnect(editSubId)
        }
    }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var showPrevProfileDialog by rememberSaveable { mutableStateOf(false) }
    var showNextProfileDialog by rememberSaveable { mutableStateOf(false) }
    val confirmRemove = MmkvManager.decodeSettingsBool(AppConfig.PREF_CONFIRM_REMOVE, false)
    val scrollState = rememberScrollState()

    fun buildSubItem(): SubscriptionItem {
        val subItem = MmkvManager.decodeSubscription(editSubId) ?: SubscriptionItem()
        subItem.remarks = remarks
        subItem.url = url
        subItem.userAgent = userAgent
        subItem.requestHeaders = requestHeaders
        subItem.filter = filter
        subItem.enabled = enabled
        subItem.inheritUpdateInterval = updateInterval == SubscriptionUpdater.INHERIT_INTERVAL
        subItem.autoUpdate = updateInterval > 0
        subItem.lowTrafficReminder = lowTrafficReminder
        if (subItem.autoUpdate) subItem.updateInterval = updateInterval
        subItem.autoUpdateWifiOnly = wifiOnly
        subItem.expiryReminders = expiryReminders
        subItem.prevProfile = prevProfile
        subItem.nextProfile = nextProfile
        subItem.allowInsecureUrl = allowInsecureUrl
        return subItem
    }

    val palette = glassPalette(LocalDarkTheme.current)
    GlassSectionControls {
        Scaffold(
            modifier = Modifier.glassBackdrop(palette, rememberReducedGlassEffects()),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0),
            topBar = {
                GlassSectionHeader(
                    title = stringResource(R.string.glass_subscriptions),
                    onBack = onBackClick,
                    actions = {
                        if (editSubId.isNotEmpty()) {
                            IconButton(onClick = {
                                if (confirmRemove) showDeleteConfirm = true else onDelete()
                            }) {
                                Icon(painterResource(R.drawable.ic_delete_24dp), contentDescription = stringResource(R.string.acc_delete))
                            }
                        }
                        IconButton(enabled = !disabling || assigned != null, onClick = {
                            val remarksErr = remarks.isBlank()
                            val urlErr = url.isNotEmpty() && (
                                    !Utils.isValidUrl(url) || (!Utils.isValidSubUrl(url) && !allowInsecureUrl)
                                    )

                            isRemarksError = remarksErr
                            isUrlError = urlErr

                            val hasError = remarksErr || urlErr
                            if (!hasError) {
                                onSave(buildSubItem())
                            }
                        }) {
                            Icon(painterResource(R.drawable.ic_fab_check), contentDescription = stringResource(R.string.acc_save))
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding()
                    .verticalScroll(scrollState)
                    .verticalScrollbar(scrollState)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape).padding(vertical = 5.dp)) {
                    FormTextField(
                        label = stringResource(R.string.sub_setting_remarks),
                        value = remarks,
                        onValueChange = { remarks = it },
                        isError = isRemarksError
                    )
                    FormTextField(
                        label = stringResource(R.string.sub_setting_url),
                        value = url,
                        onValueChange = { url = it },
                        isError = isUrlError,
                        supportingText = if (isUrlError) stringResource(R.string.toast_invalid_url) else null
                    )
                    FormTextField(stringResource(R.string.sub_setting_user_agent), userAgent, { userAgent = it })
                    FormTextField(stringResource(R.string.sub_setting_request_headers), requestHeaders, { requestHeaders = it })
                    FormTextField(stringResource(R.string.sub_setting_filter), filter, { filter = it })
                    SettingsSwitchItem(
                        title = stringResource(R.string.sub_setting_enable),
                        checked = enabled,
                        onCheckedChange = { enabled = it }
                    )
                    if (disabling && assigned == true) {
                        Text(stringResource(R.string.relay_sub_assigned), Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                    }

                    val presets = listOf(SubscriptionUpdater.INHERIT_INTERVAL) + SubscriptionUpdater.intervalChoices
                    val intervals = if (updateInterval in presets) presets else presets + updateInterval
                    SettingsListItem(
                        title = stringResource(R.string.sub_auto_update),
                        entries = intervals.map { interval ->
                            subscriptionIntervalLabel(interval)
                        },
                        values = intervals.map(Long::toString),
                        selectedValue = updateInterval.toString(),
                        onSelected = { updateInterval = it.toLong() },
                    )
                    SettingsSwitchItem(title = stringResource(R.string.relay_sub_wifi_only),
                        checked = wifiOnly, enabled = updateInterval != 0L, onCheckedChange = { wifiOnly = it })
                    SettingsSwitchItem(title = stringResource(R.string.relay_sub_expiry_title),
                        checked = expiryReminders, onCheckedChange = { expiryReminders = it })
                    SettingsSwitchItem(title = stringResource(R.string.relay_sub_traffic_alert),
                        checked = lowTrafficReminder, onCheckedChange = { lowTrafficReminder = it })

                    SettingsSwitchItem(
                        title = stringResource(R.string.sub_allow_insecure_url),
                        checked = allowInsecureUrl,
                        onCheckedChange = { allowInsecureUrl = it }
                    )
                    ProfileSelectDialogField(
                        label = stringResource(R.string.sub_setting_pre_profile),
                        placeholder = stringResource(R.string.sub_setting_pre_profile_tip),
                        value = prevProfile,
                        onClick = { showPrevProfileDialog = true },
                        onClear = { prevProfile = "" },
                        supportingText = stringResource(R.string.sub_setting_entry_proxy_tip)
                    )
                    ProfileSelectDialogField(
                        label = stringResource(R.string.sub_setting_next_profile),
                        placeholder = stringResource(R.string.sub_setting_pre_profile_tip),
                        value = nextProfile,
                        onClick = { showNextProfileDialog = true },
                        onClear = { nextProfile = "" },
                        supportingText = stringResource(R.string.sub_setting_exit_proxy_tip)
                    )
                }
                NavigationBarsSpacer()
            }
        }

        if (showDeleteConfirm) {
            DeleteConfirmDialog(
                message = stringResource(R.string.confirm_delete_subscription_group),
                itemName = initial.remarks,
                onConfirm = onDelete,
                onDismiss = { showDeleteConfirm = false }
            )
        }
        if (showPrevProfileDialog) {
            ServerSelectListDialog(
                title = stringResource(R.string.sub_setting_pre_profile),
                options = profileSuggestions,
                selectedOption = prevProfile,
                onSelected = {
                    prevProfile = it
                    showPrevProfileDialog = false
                },
                onDismiss = { showPrevProfileDialog = false }
            )
        }
        if (showNextProfileDialog) {
            ServerSelectListDialog(
                title = stringResource(R.string.sub_setting_next_profile),
                options = profileSuggestions,
                selectedOption = nextProfile,
                onSelected = {
                    nextProfile = it
                    showNextProfileDialog = false
                },
                onDismiss = { showNextProfileDialog = false }
            )
        }
    }
}

@Composable
private fun ProfileSelectDialogField(
    label: String,
    placeholder: String,
    value: String,
    onClick: () -> Unit,
    onClear: () -> Unit,
    supportingText: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(role = Role.Button, onClick = onClick),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(
                text = value.ifEmpty { placeholder },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onClear) {
            Icon(
                painterResource(R.drawable.ic_delete_24dp),
                contentDescription = "${stringResource(R.string.logcat_clear)}, $label"
            )
        }
    }
}
