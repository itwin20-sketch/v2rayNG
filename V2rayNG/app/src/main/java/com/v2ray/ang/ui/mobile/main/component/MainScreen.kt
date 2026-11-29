package com.v2ray.ang.ui.mobile.main.component

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.GlassNavigationShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.vm.MainViewModel
import com.v2ray.ang.vm.ServiceChecksViewModel
import com.v2ray.ang.vm.ConnectionProfilesViewModel
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.QRCodeDialog
import com.v2ray.ang.ui.mobile.compose.glassBackdrop
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.rememberReducedGlassEffects
import com.v2ray.ang.ui.mobile.main.HomeLayout
import com.v2ray.ang.ui.mobile.main.MainAction
import kotlinx.coroutines.launch

@Composable
internal fun MainScreen(
    mainViewModel: MainViewModel,
    serviceChecks: ServiceChecksViewModel,
    profiles: ConnectionProfilesViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    onAndroidSettings: () -> Unit,
    onRequestWifiPermission: () -> Unit,
    serverPageRequest: Int = 0,
) {
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val isLoading by mainViewModel.isLoading.collectAsStateWithLifecycle()
    val testText = mainViewModel.connectionTestText(uiState)
    val selectedGuid = uiState.selectedGuid
    val confirmRemove = uiState.confirmRemove
    val shareQRCodeBitmap = uiState.shareQRCodeBitmap

    val isDarkTheme = LocalDarkTheme.current
    val palette = glassPalette(isDarkTheme)
    val reducedEffects = rememberReducedGlassEffects()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showServers by rememberSaveable { mutableStateOf(true) }
    val serverListState = rememberSaveableStateHolder()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val loadedServer by produceState<ServerRowUiModel?>(null, lifecycle, selectedGuid, showServers, uiState.isTesting) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = selectedGuid?.let { mainViewModel.loadHomeServer(it) }
        }
    }
    val selectedServer = loadedServer?.takeIf { it.guid == selectedGuid }
    val savedLayout by mainViewModel.homeLayout.collectAsStateWithLifecycle()
    val serverPolicy by mainViewModel.serverBrowserPolicy.collectAsStateWithLifecycle()
    val traffic by mainViewModel.homeTraffic.collectAsStateWithLifecycle()
    var draftEncoding by rememberSaveable { mutableStateOf<String?>(null) }
    var savingLayout by remember { mutableStateOf(false) }
    val draft = draftEncoding?.let { HomeLayout.decode(it) }
    val showServerList = { showServers = true }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showStatistics by rememberSaveable { mutableStateOf(false) }
    val closeSearch = {
        searchQuery = ""
    }
    LaunchedEffect(serverPageRequest) {
        if (serverPageRequest != 0) {
            showServers = serverPageRequest > 0
        }
    }
    val showHome = {
        showServers = false
    }
    BackHandler(enabled = !showServers && draft != null && !savingLayout && drawerState.isClosed) {
        draftEncoding = null
    }
    BackHandler(enabled = showServers && searchQuery.isNotEmpty() && drawerState.isClosed) { closeSearch() }
    BackHandler(enabled = !showServers && draft == null && drawerState.isClosed) { showServerList() }
    var showDelAllConfirm by remember { mutableStateOf(false) }
    var showDelDuplicateConfirm by remember { mutableStateOf(false) }
    var showDelInvalidConfirm by remember { mutableStateOf(false) }
    var showRemoveConfirm by rememberSaveable(stateSaver = ServerDeleteTarget.Saver) {
        mutableStateOf<ServerDeleteTarget?>(null)
    }

    var shareTarget by remember { mutableStateOf<Triple<String, ProfileItem, Boolean>?>(null) }
    val removeServer: (String, String) -> Unit = { guid, profileName ->
        if (confirmRemove) {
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

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            MainDrawerContent(
                drawerState = drawerState,
                onNavigate = { route ->
                    scope.launch { drawerState.close() }
                    onNavigate(route)
                }
            )
        }
    ) {
        Scaffold(
            modifier = Modifier.glassBackdrop(palette, reducedEffects),
            containerColor = Color.Transparent,
            contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
            topBar = {
                if (showServers) MainTopBar(
                    palette = palette,
                    isLoading = isLoading,
                    onMenuClick = { scope.launch { drawerState.open() } },
                    onAction = onAction,
                    onMoreMenuAction = { action ->
                        when (action) {
                            MainMoreMenuAction.RestartService -> onAction(MainAction.RestartService)
                            MainMoreMenuAction.DeleteAll -> showDelAllConfirm = true
                            MainMoreMenuAction.DeleteDuplicate -> showDelDuplicateConfirm = true
                            MainMoreMenuAction.DeleteInvalid -> showDelInvalidConfirm = true
                            MainMoreMenuAction.ExportAll -> onAction(MainAction.ExportAll)
                            MainMoreMenuAction.LocateSelected -> {
                                closeSearch()
                                mainViewModel.locateBrowserSelection()
                            }
                            MainMoreMenuAction.SortByTestResults -> onAction(MainAction.SortByTestResults)
                            MainMoreMenuAction.TestAll -> onAction(MainAction.TestAllServers)
                            MainMoreMenuAction.TestAllRealPing -> onAction(MainAction.TestRealAllServers)
                            MainMoreMenuAction.UpdateSubscriptions -> onAction(MainAction.UpdateSubscriptions)
                        }
                    }
                )
            },
            bottomBar = {
                SharedGlassBottomBar(
                    section = if (showServers) MainSection.Servers else MainSection.Home,
                    modifier = Modifier.imePadding(),
                    search = if (showServers) {
                        { fieldModifier ->
                            CatalogSearchField(searchQuery, { searchQuery = it }, closeSearch, palette, fieldModifier)
                        }
                    } else null,
                    showStatistics = showStatistics,
                    onStatisticsChange = { showStatistics = it },
                    state = uiState,
                    traffic = traffic,
                    testText = testText,
                    dark = isDarkTheme,
                    onNavigate = { section ->
                        when (section) {
                            MainSection.Home -> showHome()
                            MainSection.Servers -> showServerList()
                            MainSection.Subscriptions -> onNavigate(MainDestination.Subscriptions)
                            MainSection.Diagnostics -> onNavigate(MainDestination.Diagnostics)
                            MainSection.Settings -> onNavigate(MainDestination.Settings)
                        }
                    },
                    onTest = { onAction(MainAction.TestCurrentServer) },
                    onToggle = { onAction(MainAction.ToggleService) },
                )
            },
        ) { innerPadding ->
            if (showServers) {
                serverListState.SaveableStateProvider("servers") {
                    GlassServerBrowser(
                        viewModel = mainViewModel,
                        uiState = uiState,
                        policy = serverPolicy,
                        query = searchQuery,
                        profiles = profiles,
                        selectedServer = selectedServer,
                        serviceChecks = serviceChecks,
                        reducedEffects = reducedEffects,
                        onConnectionDetails = { showStatistics = true },
                        palette = palette,
                        onAction = onAction,
                        onMore = { guid, profile -> shareTarget = Triple(guid, profile, true) },
                        modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding),
                    )
                }
            } else if (draft != null) {
                GlassHomeEditor(
                    draft = draft,
                    saving = savingLayout,
                    palette = palette,
                    onChange = { draftEncoding = it.encode() },
                    onSave = {
                        if (!savingLayout) {
                            savingLayout = true
                            scope.launch {
                                try {
                                    if (mainViewModel.saveHomeLayout(draft)) draftEncoding = null
                                } finally {
                                    savingLayout = false
                                }
                            }
                        }
                    },
                    onCancel = { draftEncoding = null },
                    modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding),
                )
            } else {
                GlassVpnHome(
                    layout = savedLayout ?: HomeLayout(),
                    serviceChecks = serviceChecks,
                    profiles = profiles,
                    onAndroidSettings = onAndroidSettings,
                    onRequestWifiPermission = onRequestWifiPermission,
                    server = selectedServer,
                    uiState = uiState,
                    traffic = traffic,
                    favorite = selectedGuid != null && serverPolicy?.favorites?.contains(selectedGuid) == true,
                    testText = testText,
                    dark = isDarkTheme,
                    reducedEffects = reducedEffects,
                    onEdit = savedLayout?.let { stored -> { draftEncoding = stored.encode() } },
                    onFavorite = { selectedGuid?.let(mainViewModel::toggleFavoriteServer) },
                    onAction = onAction,
                    onServers = showServerList,
                    onNavigate = onNavigate,
                    modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding),
                )
            }
        }
    }
}

@Composable
private fun CatalogSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    palette: GlassPalette,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(R.string.menu_item_search)
    val style = MaterialTheme.typography.bodyMedium
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.glassSurface(palette, GlassNavigationShape)
            .semantics { contentDescription = label },
        textStyle = style.copy(color = palette.foreground),
        cursorBrush = SolidColor(palette.accent),
        singleLine = true,
        decorationBox = { field ->
            Row(
                Modifier.fillMaxHeight().padding(start = 8.dp, end = if (query.isEmpty()) 8.dp else 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (query.isEmpty()) {
                    Icon(painterResource(R.drawable.ic_search_24dp), null,
                        Modifier.size(16.dp), tint = palette.secondary)
                }
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(label, color = palette.secondary, style = style,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    field()
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = onClear, modifier = Modifier.size(36.dp)) {
                        Icon(painterResource(R.drawable.ic_catalog_clear), stringResource(android.R.string.cancel),
                            Modifier.size(16.dp), tint = palette.secondary)
                    }
                }
            }
        },
    )
}
