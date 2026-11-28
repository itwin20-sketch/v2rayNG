package com.v2ray.ang.ui.mobile.main.component

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.vm.MainViewModel
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.QRCodeDialog
import com.v2ray.ang.ui.mobile.compose.glassBackdrop
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.rememberReducedGlassEffects
import com.v2ray.ang.ui.mobile.main.HomeLayout
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainStatus
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Composable
fun MainScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
) {
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val groups = uiState.groups
    val isLoading by mainViewModel.isLoading.collectAsStateWithLifecycle()
    val isRunning = uiState.isRunning
    val testText = when (uiState.status) {
        MainStatus.Connected, MainStatus.Disconnected -> null
        is MainStatus.ConnectionTest -> if (uiState.connectionTest != null) {
            mainViewModel.formatStatus(uiState.status)
        } else {
            null
        }
        else -> mainViewModel.formatStatus(uiState.status)
    }
    val selectedGuid = uiState.selectedGuid
    val doubleColumnDisplay = uiState.doubleColumnDisplay
    val confirmRemove = uiState.confirmRemove
    val shareQRCodeBitmap = uiState.shareQRCodeBitmap

    val isDarkTheme = LocalDarkTheme.current
    val palette = glassPalette(isDarkTheme)
    val reducedEffects = rememberReducedGlassEffects()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showServers by rememberSaveable { mutableStateOf(false) }
    val serverListState = rememberSaveableStateHolder()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val loadedServer by produceState<ServerRowUiModel?>(null, lifecycle, selectedGuid, showServers) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = selectedGuid?.let { mainViewModel.loadHomeServer(it) }
        }
    }
    val selectedServer = loadedServer?.takeIf { it.guid == selectedGuid }
    val savedLayout by mainViewModel.homeLayout.collectAsStateWithLifecycle()
    val favoriteServers by mainViewModel.favoriteServers.collectAsStateWithLifecycle()
    val traffic by mainViewModel.homeTraffic.collectAsStateWithLifecycle()
    var draftEncoding by rememberSaveable { mutableStateOf<String?>(null) }
    var savingLayout by remember { mutableStateOf(false) }
    var showStatistics by rememberSaveable { mutableStateOf(false) }
    val draft = draftEncoding?.let { HomeLayout.decode(it) }
    val showServerList = { showServers = true }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    val searchQuery = uiState.searchQuery
    val closeSearch = {
        onAction(MainAction.Search(""))
        showSearch = false
    }
    val showHome = {
        if (showSearch) closeSearch()
        showServers = false
    }
    BackHandler(enabled = !showServers && draft != null && !savingLayout && drawerState.isClosed) {
        draftEncoding = null
    }
    BackHandler(enabled = showServers && drawerState.isClosed) {
        if (showSearch) closeSearch() else showHome()
    }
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

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { groups.size.coerceAtLeast(1) }
    )

    LaunchedEffect(groups, uiState.selectedGroupId) {
        if (groups.isEmpty()) return@LaunchedEffect
        val selectedIndex = groups.indexOfFirst { it.id == uiState.selectedGroupId }
            .takeIf { it >= 0 } ?: 0
        if (!pagerState.isScrollInProgress && pagerState.settledPage != selectedIndex) {
            pagerState.scrollToPage(selectedIndex)
        }
    }

    val latestGroups by rememberUpdatedState(groups)

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val currentGroups = latestGroups
                if (page in currentGroups.indices) {
                    onAction(MainAction.SelectGroup(currentGroups[page].id))
                }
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
                    showSearch = showSearch,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { onAction(MainAction.Search(it)) },
                    onSearchClose = closeSearch,
                    onSearchToggle = { show: Boolean -> showSearch = show },
                    onMenuClick = { scope.launch { drawerState.open() } },
                    onAction = onAction,
                    onMoreMenuAction = { action ->
                        when (action) {
                            MainMoreMenuAction.RestartService -> onAction(MainAction.RestartService)
                            MainMoreMenuAction.DeleteAll -> showDelAllConfirm = true
                            MainMoreMenuAction.DeleteDuplicate -> showDelDuplicateConfirm = true
                            MainMoreMenuAction.DeleteInvalid -> showDelInvalidConfirm = true
                            MainMoreMenuAction.ExportAll -> onAction(MainAction.ExportAll)
                            MainMoreMenuAction.LocateSelected -> onAction(MainAction.LocateSelectedServer)
                            MainMoreMenuAction.SortByTestResults -> onAction(MainAction.SortByTestResults)
                            MainMoreMenuAction.TestAll -> onAction(MainAction.TestAllServers)
                            MainMoreMenuAction.TestAllRealPing -> onAction(MainAction.TestRealAllServers)
                            MainMoreMenuAction.UpdateSubscriptions -> onAction(MainAction.UpdateSubscriptions)
                        }
                    }
                )
            },
            bottomBar = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassConnectionDock(
                        server = selectedServer,
                        isRunning = isRunning,
                        connectionError = uiState.connectionError,
                        traffic = traffic,
                        dark = isDarkTheme,
                        onServers = when {
                            !showServers -> showServerList
                            selectedGuid != null -> ({ onAction(MainAction.LocateSelectedServer) })
                            else -> null
                        },
                        onExpand = { showStatistics = true },
                        onTest = { onAction(MainAction.TestCurrentServer) },
                        onToggle = { onAction(MainAction.ToggleService) },
                    )
                    GlassHomeNavigation(
                        showServers = showServers,
                        dark = isDarkTheme,
                        onHome = showHome,
                        onServers = showServerList,
                        onSubscriptions = { onNavigate(MainDestination.Subscriptions) },
                        onLogs = { onNavigate(MainDestination.Logcat) },
                        onSettings = { onNavigate(MainDestination.Settings) },
                    )
                }
            },
        ) { innerPadding ->
            if (showServers) {
                serverListState.SaveableStateProvider("servers") {
                    val layoutDirection = LocalLayoutDirection.current

                    if (groups.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(
                                    start = innerPadding.calculateStartPadding(layoutDirection),
                                    top = innerPadding.calculateTopPadding(),
                                    end = innerPadding.calculateEndPadding(layoutDirection),
                                    bottom = innerPadding.calculateBottomPadding(),
                                )
                                .consumeWindowInsets(innerPadding)
                        ) {
                            if (groups.size > 1) {
                                GroupTabBar(
                                    groups = groups,
                                    selectedTabIndex = pagerState.currentPage.coerceIn(0, groups.lastIndex),
                                    mainViewModel = mainViewModel,
                                    onTabClick = { targetIndex ->
                                        scope.launch {
                                            pagerState.navigateToPageOptimized(
                                                targetPage = targetIndex,
                                                animateAdjacentPage = true
                                            )
                                        }
                                    }
                                )
                            }

                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                                userScrollEnabled = true,
                                beyondViewportPageCount = 1,
                                key = { page -> groups.getOrNull(page)?.id ?: "group-page-$page" }
                            ) { page ->
                                val group = groups.getOrNull(page) ?: return@HorizontalPager

                                GroupPagerPage(
                                    groupId = group.id,
                                    mainViewModel = mainViewModel,
                                    selectedGuid = selectedGuid,
                                    locateTarget = uiState.locateTarget,
                                    doubleColumnDisplay = doubleColumnDisplay,
                                    searchQuery = searchQuery,
                                    onSelectServer = { guid -> onAction(MainAction.SelectServer(guid)) },
                                    onEditServer = { guid, profile -> onAction(MainAction.EditServer(guid, profile)) },
                                    onShareServer = { guid, profile ->
                                        shareTarget = Triple(guid, profile, false)
                                    },
                                    onMoreServer = { guid, profile ->
                                        shareTarget = Triple(guid, profile, true)
                                    },
                                    onRemoveServer = removeServer,
                                    contentPadding = PaddingValues(
                                        start = 0.dp,
                                        top = 0.dp,
                                        end = 0.dp,
                                        bottom = 8.dp
                                    )
                                )
                            }
                        }
                    }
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
                    server = selectedServer,
                    uiState = uiState,
                    traffic = traffic,
                    favorite = selectedGuid != null && selectedGuid in favoriteServers,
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
        if (showStatistics) {
            GlassConnectionStatistics(
                traffic = traffic,
                speedEnabled = uiState.speedEnabled,
                testText = testText,
                dark = isDarkTheme,
                onClose = { showStatistics = false },
                onSettings = {
                    showStatistics = false
                    onNavigate(MainDestination.Settings)
                },
            )
        }
    }
}
