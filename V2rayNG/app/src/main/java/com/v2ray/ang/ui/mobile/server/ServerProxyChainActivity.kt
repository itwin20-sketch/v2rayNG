package com.v2ray.ang.ui.mobile.server

import android.os.Bundle
import android.content.Intent
import com.v2ray.ang.core.MultihopDiagnostics
import com.v2ray.ang.helper.MessageHelper
import android.net.VpnService
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.TextButton
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.VpnSession
import com.v2ray.ang.ui.mobile.main.component.activeVpnSession
import com.v2ray.ang.vm.MainViewModel
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.moveItem
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.mobile.compose.FormTextField
import com.v2ray.ang.ui.mobile.compose.NavigationBarsBottomPadding
import com.v2ray.ang.ui.mobile.compose.ServerSelectListDialog
import com.v2ray.ang.ui.mobile.compose.reorderableDragHandle
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.util.UUID

class ServerProxyChainActivity : BaseComponentActivity() {

    private val multihopScreen by lazy { intent.getBooleanExtra(MULTIHOP_SCREEN, false) }
    private var screenGuid by mutableStateOf("")
    private val editGuid get() = if (multihopScreen) screenGuid else intent.getStringExtra("guid").orEmpty()
    private val connectionViewModel by viewModels<MainViewModel> { MainViewModel.Factory(application, dockOnly = true) }
    private var pendingGuid: String? = null
    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val guid = pendingGuid.also { pendingGuid = null }
        if (result.resultCode == RESULT_OK && guid != null) connectChain(guid)
    }

    private fun connectChain(guid: String) {
        val state = connectionViewModel.uiState.value
        if (state.isRunning || state.connectionTransition != null || !LauncherManager.startMultihop(this, guid)) {
            toast(R.string.relay_multihop_vpn_required)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(PENDING_GUID, pendingGuid)
        super.onSaveInstanceState(outState)
    }

    companion object {
        const val MULTIHOP_SCREEN = "relay_multihop_screen"
        private const val LAST_CHAIN = "relay_multihop_last_chain"
        private const val PENDING_GUID = "relay_multihop_pending"
    }
    private val isRunning by lazy {
        intent.getBooleanExtra("isRunning", false)
                && editGuid.isNotEmpty()
                && editGuid == MmkvManager.getSelectServer()
    }
    private val subscriptionId by lazy { intent.getStringExtra("subscriptionId") }

    private lateinit var allRemarks: List<String>
    private lateinit var initialRemarks: String
    private lateinit var initialMembers: List<String>
    private var strict = false
    private var hopLabels = emptyMap<String, String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        pendingGuid = savedInstanceState?.getString(PENDING_GUID)
        if (multihopScreen) {
            screenGuid = MmkvManager.decodeSettingsString(LAST_CHAIN).orEmpty().takeIf {
                it.isNotBlank() && MmkvManager.decodeServerConfig(it)?.strictChainGuids != null
            }.orEmpty()
        }
        allRemarks = SettingsManager.getProfileRemarks(
            excludeConfigTypes = setOf(
                EConfigType.CUSTOM,
                EConfigType.CUSTOM_OUTBOUND,
                EConfigType.POLICYGROUP,
                EConfigType.PROXYCHAIN,
            )
        )
        val config = MmkvManager.decodeServerConfig(editGuid)
        strict = config == null || config.strictChainGuids != null
        if (strict) {
            hopLabels = MmkvManager.readCatalogIndex("", null).mapNotNull { (guid, profile) ->
                profile?.takeIf { com.v2ray.ang.core.supportsStrictChainHop(it) }?.let {
                    guid to "${it.remarks} · ${it.server}:${it.serverPort} · ${guid.takeLast(8)}"
                }
            }.toMap()
            allRemarks = hopLabels.keys.toList()
        }
        initialRemarks = config?.remarks ?: if (multihopScreen) getString(R.string.relay_multihop_title) else ""
        initialMembers = if (strict) config?.strictChainGuids?.takeIf { it.size == 2 } ?: listOf("", "")
            else config?.proxyChainProfileList?.map { it.trim() }?.filter { it.isNotEmpty() } ?: listOf("", "")
    }

    @Composable
    override fun ScreenContent() {
        val state = if (multihopScreen) connectionViewModel.uiState.collectAsStateWithLifecycle().value else null
        val active = state?.activeVpnSession()?.takeIf { it.serverGuid == screenGuid }
        ProxyChainScreen(
            editGuid = editGuid,
            isRunning = if (multihopScreen) active != null else isRunning,
            initialRemarks = initialRemarks,
            initialMembers = initialMembers,
            allRemarks = allRemarks,
            strict = strict,
            hopLabels = hopLabels,
            onBackClick = { finish() },
            onSave = { remarks, members -> saveServer(remarks, members) },
            onDelete = { deleteServer() },
            connectionAction = if (!multihopScreen) null else ({
                if (active != null) {
                    LauncherManager.stopMultihop(this, active)
                } else if (screenGuid.isBlank()) {
                    toast(R.string.relay_multihop_save_first)
                } else {
                    if (state?.isRunning == true || !SettingsManager.isVpnMode() || SettingsManager.isRootMode()) {
                        toast(R.string.relay_multihop_vpn_required)
                    } else {
                        val request = VpnService.prepare(this)
                        if (request == null) connectChain(screenGuid) else {
                            pendingGuid = screenGuid
                            permission.launch(request)
                        }
                    }
                }
            }),
            runDiagnostics = if (!multihopScreen || active == null) null else ({
                MessageHelper.sendMsg2ServiceForResult(this, MultihopDiagnostics.COMMAND, "",
                    action = AppConfig.BROADCAST_ACTION_DOCTOR) { handled ->
                    toast(if (handled) R.string.relay_multihop_probe_started else R.string.relay_multihop_probe_unavailable)
                }
            }),
            shareDiagnostics = if (!multihopScreen) null else ({
                val report = MultihopDiagnostics.read()
                if (report.isBlank()) toast(R.string.relay_multihop_probe_unavailable)
                else startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, report), getString(R.string.relay_multihop_share_probe)))
            }),
            connected = active != null,
            connectionBusy = state?.connectionTransition != null
        )
    }

    private fun saveServer(
        remarks: String,
        members: List<String>
    ): Boolean {
        if (remarks.isBlank()) {
            return false
        }

        val chainMembers = members
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (chainMembers.size != members.size) {
            toast(R.string.server_proxy_chain_members_unselected)
            return false
        }

        if (chainMembers.size < 2) {
            toast(R.string.server_proxy_chain_members_insufficient)
            return false
        }

        if (strict && com.v2ray.ang.core.resolveStrictChain(chainMembers, MmkvManager::decodeServerConfig) == null) {
            toast(R.string.relay_strict_chain_invalid)
            return false
        }
        if (!strict && chainMembers.any {
                val entry = SettingsManager.getProfileEntryViaRemarks(it)
                entry == null || entry.profile.configType.isComplexType()
            }) {
            toast(getString(R.string.server_proxy_chain_members_invalid, chainMembers.joinToString(", ")))
            return false
        }

        val config =
            MmkvManager.decodeServerConfig(editGuid)
                ?: ProfileItem.create(EConfigType.PROXYCHAIN)

        config.remarks = remarks.trim()
        if (strict) config.strictChainGuids = chainMembers else config.proxyChainProfileList = chainMembers

        config.description =
            chainMembers.joinToString(" → ") { hopLabels[it] ?: it }

        if (
            config.subscriptionId.isEmpty() &&
            !subscriptionId.isNullOrEmpty()
        ) {
            config.subscriptionId = subscriptionId.orEmpty()
        }

        val savedGuid = MmkvManager.encodeServerConfig(
            editGuid,
            config
        )

        toastSuccess(R.string.toast_success)

        if (multihopScreen) {
            screenGuid = savedGuid
            MmkvManager.encodeSettings(LAST_CHAIN, savedGuid)
            setResult(RESULT_OK)
            return true
        }

        ProfileEditorResult.run {
            finishSaved(
                guid = savedGuid,
                restartService = isRunning
            )
        }

        return true
    }

    private fun deleteServer(): Boolean {
        if (editGuid.isEmpty()) {
            return false
        }

        if (editGuid == MmkvManager.getSelectServer()) {
            toast(R.string.toast_action_not_allowed)
            return false
        }

        MmkvManager.removeServer(editGuid)

        ProfileEditorResult.run {
            finishDeleted(editGuid)
        }

        return true
    }
}

@Composable
fun ProxyChainScreen(
    editGuid: String,
    isRunning: Boolean,
    initialRemarks: String,
    initialMembers: List<String>,
    allRemarks: List<String>,
    strict: Boolean,
    hopLabels: Map<String, String>,
    onBackClick: () -> Unit,
    onSave: (String, List<String>) -> Boolean,
    onDelete: () -> Unit,
    connectionAction: (() -> Unit)?,
    runDiagnostics: (() -> Unit)?,
    shareDiagnostics: (() -> Unit)?,
    connected: Boolean,
    connectionBusy: Boolean,
) {
    var remarks by rememberSaveable { mutableStateOf(initialRemarks) }
    var isRemarksError by rememberSaveable { mutableStateOf(false) }
    var members by rememberSaveable { mutableStateOf(initialMembers) }
    var memberKeys by rememberSaveable { mutableStateOf(List(initialMembers.size) { UUID.randomUUID().toString() }) }
    var showProfileDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var memberToDeleteKey by rememberSaveable { mutableStateOf<String?>(null) }
    var editingMemberKey by rememberSaveable { mutableStateOf<String?>(null) }
    val showDelete = editGuid.isNotEmpty() && !isRunning

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromIndex = memberKeys.indexOf(from.key)
        val toIndex = memberKeys.indexOf(to.key)
        if (!strict && fromIndex != -1 && toIndex != -1) {
            val reordered = members.toMutableList()
            val reorderedKeys = memberKeys.toMutableList()
            if (reordered.moveItem(fromIndex, toIndex)) {
                reorderedKeys.moveItem(fromIndex, toIndex)
                members = reordered
                memberKeys = reorderedKeys
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            AppTopBar(
                title = if (connectionAction != null) stringResource(R.string.relay_multihop_title) else EConfigType.PROXYCHAIN.toString(),
                onBackClick = onBackClick,
                actions = {
                    if (showDelete) {
                        IconButton(onClick = { showProfileDeleteConfirm = true }) {
                            Icon(painterResource(R.drawable.ic_delete_24dp), contentDescription = stringResource(R.string.acc_delete))
                        }
                    }
                    IconButton(enabled = connectionAction == null || (!connected && !connectionBusy), onClick = {
                        val remarksErr = remarks.isBlank()
                        isRemarksError = remarksErr

                        val hasError = remarksErr
                        if (!hasError) {
                            onSave(remarks, members)
                        }
                    }) {
                        Icon(painterResource(R.drawable.ic_fab_check), contentDescription = stringResource(R.string.acc_save))
                    }
                }
            )
        },
        floatingActionButton = {
            if (!strict) FloatingActionButton(
                onClick = {
                    members = members + ""
                    memberKeys = memberKeys + UUID.randomUUID().toString()
                },
                modifier = Modifier
                    .offset(y = -20.dp)
                    .navigationBarsPadding()
            ) {
                Icon(painterResource(R.drawable.ic_add_24dp), contentDescription = stringResource(R.string.acc_add_member))
            }
        }
    ) { innerPadding ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScrollbar(lazyListState),
            contentPadding = NavigationBarsBottomPadding()
        ) {
            item(key = "remarks_field") {
                FormTextField(
                    label = stringResource(R.string.server_lab_remarks),
                    value = remarks,
                    onValueChange = { remarks = it },
                    isError = isRemarksError
                )
            }

            item {
                Text(
                    text = stringResource(R.string.server_proxy_chain_members),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp)
                )
            }

            if (connectionAction != null) item {
                TextButton(
                    onClick = connectionAction,
                    enabled = !connectionBusy,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) {
                    Text(stringResource(if (connected) R.string.glass_disconnect else R.string.glass_connect))
                }
            }

            if (shareDiagnostics != null) item {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    if (runDiagnostics != null) TextButton(onClick = runDiagnostics, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.relay_multihop_run_probe))
                    }
                    TextButton(onClick = shareDiagnostics, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.relay_multihop_share_probe))
                    }
                }
            }

            itemsIndexed(items = members, key = { index, _ -> memberKeys[index] }) { index, member ->
                val memberKey = memberKeys[index]
                ReorderableItem(reorderableState, key = memberKey) { isDragging ->
                    val elevation by animateDpAsState(if (isDragging) 4.dp else 0.dp)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shadowElevation = elevation
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .then(if (strict) Modifier else with(this@ReorderableItem) { reorderableDragHandle() })
                                    .padding(4.dp)
                            ) {
                                if (!strict) Icon(
                                    painter = painterResource(R.drawable.ic_menu_24dp),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { editingMemberKey = memberKey },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            ) {
                                Text(
                                    text = if (strict) {
                                        val role = stringResource(if (index == 0) R.string.relay_chain_entry else R.string.relay_chain_exit)
                                        val label = hopLabels[member] ?: stringResource(R.string.server_proxy_chain_member_unselected)
                                        "$role · $label"
                                    } else member.ifBlank { stringResource(R.string.server_proxy_chain_member_unselected) },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (member.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                    else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (member.isBlank()) FontWeight.Normal else FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                            if (!strict) IconButton(
                                onClick = {
                                    if (member.isBlank()) {
                                        val (remainingMembers, remainingKeys) = withoutProxyChainMember(members, memberKeys, memberKey)
                                        members = remainingMembers
                                        memberKeys = remainingKeys
                                    } else {
                                        memberToDeleteKey = memberKey
                                    }
                                },
                                modifier = Modifier
                                    .padding(start = 4.dp)
                                    .size(36.dp)
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_delete_24dp),
                                    contentDescription = stringResource(R.string.acc_remove),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showProfileDeleteConfirm) {
        DeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_profile),
            itemName = initialRemarks,
            onConfirm = { showProfileDeleteConfirm = false; onDelete() },
            onDismiss = { showProfileDeleteConfirm = false }
        )
    }
    memberToDeleteKey?.let { memberKey ->
        DeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_proxy_chain_member),
            itemName = members.getOrNull(memberKeys.indexOf(memberKey)).orEmpty(),
            onConfirm = {
                val (remainingMembers, remainingKeys) = withoutProxyChainMember(members, memberKeys, memberKey)
                members = remainingMembers
                memberKeys = remainingKeys
                memberToDeleteKey = null
            },
            onDismiss = { memberToDeleteKey = null }
        )
    }
    editingMemberKey?.let { memberKey ->
        val currentIndex = memberKeys.indexOf(memberKey)
        if (currentIndex != -1) {
            ServerSelectListDialog(
                title = stringResource(R.string.server_proxy_chain_pick_members),
                options = if (strict) hopLabels.values.toList() else allRemarks,
                selectedOption = members.getOrNull(currentIndex)?.let { if (strict) hopLabels[it] else it },
                onSelected = { selectedRemark ->
                    members = members.toMutableList().also { it[currentIndex] = if (strict) hopLabels.entries.first { it.value == selectedRemark }.key else selectedRemark }
                    editingMemberKey = null
                },
                onDismiss = { editingMemberKey = null }
            )
        }
    }
}
