package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.QRCodeDialog
import com.v2ray.ang.ui.mobile.compose.glassBackdrop
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.rememberReducedGlassEffects
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.vm.CheckUpdateViewModel
import com.v2ray.ang.vm.MainViewModel

@Composable
internal fun MainScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    requestedGroup: String?,
    groupRequest: Int,
    updateViewModel: CheckUpdateViewModel,
    home: Boolean,
    setHome: (Boolean) -> Unit,
) {
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val loading by mainViewModel.isLoading.collectAsStateWithLifecycle()
    val serverPolicy by mainViewModel.serverBrowserPolicy.collectAsStateWithLifecycle()
    val dark = LocalDarkTheme.current
    val palette = glassPalette(dark)
    val reduced = rememberReducedGlassEffects()
    val selectedGuid = uiState.runningServerGuid ?: uiState.selectedGuid
    val selectedServer by produceState<ServerRowUiModel?>(null, selectedGuid, uiState.isTesting) {
        value = selectedGuid?.let { mainViewModel.loadHomeServer(it) }
    }
    var showStatistics by rememberSaveable { mutableStateOf(false) }
    val shareQRCodeBitmap = uiState.shareQRCodeBitmap
    var showDelAllConfirm by remember { mutableStateOf(false) }
    var showDelDuplicateConfirm by remember { mutableStateOf(false) }
    var showDelInvalidConfirm by remember { mutableStateOf(false) }
    var showRemoveConfirm by rememberSaveable(stateSaver = ServerDeleteTarget.Saver) {
        mutableStateOf<ServerDeleteTarget?>(null)
    }

    var shareTarget by remember { mutableStateOf<Triple<String, ProfileItem, Boolean>?>(null) }
    val removeServer: (String, String) -> Unit = { guid, profileName ->
        if (uiState.confirmRemove) {
            showRemoveConfirm = ServerDeleteTarget(guid, profileName)
        } else {
            onAction(MainAction.RemoveServer(guid))
        }
    }

    MainDialogs(
        showDelAllConfirm = showDelAllConfirm,
        onDismissDelAll = { showDelAllConfirm = false },
        onConfirmDelAll = { showDelAllConfirm = false; onAction(MainAction.RemoveAllServers) },
        showDelDuplicateConfirm = showDelDuplicateConfirm,
        onDismissDelDuplicate = { showDelDuplicateConfirm = false },
        onConfirmDelDuplicate = { showDelDuplicateConfirm = false; onAction(MainAction.RemoveDuplicateServers) },
        showDelInvalidConfirm = showDelInvalidConfirm,
        onDismissDelInvalid = { showDelInvalidConfirm = false },
        onConfirmDelInvalid = { showDelInvalidConfirm = false; onAction(MainAction.RemoveInvalidServers) },
        showRemoveConfirm = showRemoveConfirm,
        onDismissRemove = { showRemoveConfirm = null },
        onConfirmRemove = { guid -> showRemoveConfirm = null; onAction(MainAction.RemoveServer(guid)) }
    )

    if (shareTarget != null) {
        val (guid, profile, more) = shareTarget!!
        ShareMethodDialog(
            guid = guid,
            profile = profile,
            more = more,
            onDismiss = { shareTarget = null },
            onAction = onAction,
            onRemove = removeServer,
        )
    }
    if (shareQRCodeBitmap != null) {
        QRCodeDialog(bitmap = shareQRCodeBitmap, onDismiss = { onAction(MainAction.DismissQRCodeDialog) })
    }

    GlassServerBrowser(
        home = home, setHome = setHome,
        viewModel = mainViewModel,
        uiState = uiState,
        policy = serverPolicy,
        selectedServer = selectedServer?.takeIf { it.guid == selectedGuid },
        requestedGroup = requestedGroup,
        groupRequest = groupRequest,
        loading = loading,
        dark = dark,
        palette = palette,
        updateViewModel = updateViewModel,
        onConnectionDetails = { showStatistics = true },
        onAction = onAction,
        onNavigate = onNavigate,
        onClear = { action ->
            when (action) {
                MainMoreMenuAction.DeleteAll -> showDelAllConfirm = true
                MainMoreMenuAction.DeleteDuplicate -> showDelDuplicateConfirm = true
                MainMoreMenuAction.DeleteInvalid -> showDelInvalidConfirm = true
                else -> Unit
            }
        },
        onMore = { guid, profile -> shareTarget = Triple(guid, profile, true) },
        modifier = Modifier.fillMaxSize().glassBackdrop(palette, reduced),
    )
    if (showStatistics) {
        val traffic by mainViewModel.homeTraffic.collectAsStateWithLifecycle()
        val pause by mainViewModel.vpnPause.collectAsStateWithLifecycle()
        val stopDeadline by mainViewModel.vpnStopDeadline.collectAsStateWithLifecycle()
        val smartPhase by com.v2ray.ang.vm.SmartConnectStatus.phase.collectAsStateWithLifecycle()
        val smartUpdate by com.v2ray.ang.vm.SmartConnectStatus.update.collectAsStateWithLifecycle()
        GlassConnectionStatistics(
            traffic = traffic?.takeIf { it.sample.downloadedBytes > 0L || it.sample.uploadedBytes > 0L },
            serverName = selectedServer?.takeIf { it.guid == uiState.runningServerGuid }?.remarks,
            connectedAt = uiState.connectedAtElapsedMillis,
            speedEnabled = uiState.speedEnabled,
            testText = mainViewModel.connectionTestText(uiState),
            verifiedHttps = vpnStatusLabel(uiState, smartPhase, smartUpdate?.verificationFor(
                uiState.runningServerGuid, uiState.connectedAtElapsedMillis,
            )) == com.v2ray.ang.R.string.relay_vpn_confirmed_connected,
            dark = dark,
            onClose = { showStatistics = false },
            onSettings = { showStatistics = false; onNavigate(MainDestination.Settings) },
            controls = {
                VpnSessionControls(uiState, pause, stopDeadline, palette,
                    onTest = { onAction(MainAction.TestCurrentServer) })
            },
        )
    }
}
