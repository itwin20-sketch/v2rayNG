package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.ui.mobile.main.MainAction

@Composable
internal fun MainTopBar(
    palette: GlassPalette,
    isLoading: Boolean,
    searchOpen: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onSearchClose: () -> Unit,
    onSearchOpen: () -> Unit,
    onAction: (MainAction) -> Unit,
    showPingActions: Boolean,
    pingActionLabel: Int,
    canPing: Boolean,
    onMoreMenuAction: (RelayCatalogAction) -> Unit
) {
    var showImportMenu by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    val importMenuScrollState = rememberScrollState()
    val moreMenuScrollState = rememberScrollState()
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val maxMenuHeight = (windowHeight - statusBarHeight - navBarHeight - 20.dp).coerceAtLeast(48.dp)

    AppTopBar(
        title = "Relay",
        onBackClick = {},
        isLoading = isLoading,
        isSearchActive = searchOpen,
        searchQuery = query,
        onSearchQueryChange = onQueryChange,
        onSearchClose = onSearchClose,
        searchPlaceholder = stringResource(R.string.menu_item_search),
        navigationIcon = if (searchOpen) null else ({
            Image(
                painter = painterResource(R.drawable.relay_logo),
                contentDescription = stringResource(R.string.app_name),
                modifier = Modifier.padding(start = 14.dp).size(28.dp),
            )
        }),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            titleContentColor = palette.foreground,
            navigationIconContentColor = palette.foreground,
            actionIconContentColor = palette.foreground,
        ),
        actions = {
            IconButton(onClick = onSearchOpen) {
                Icon(painterResource(R.drawable.ic_search_24dp), contentDescription = stringResource(R.string.relay_search_server))
            }
            Box(modifier = Modifier.wrapContentSize(Alignment.TopEnd)) {
                IconButton(onClick = { showImportMenu = true }) {
                    Icon(painterResource(R.drawable.ic_add_24dp), contentDescription = stringResource(R.string.acc_add))
                }
                DropdownMenu(
                    expanded = showImportMenu,
                    onDismissRequest = { showImportMenu = false },
                    scrollState = importMenuScrollState,
                    containerColor = if (palette.liquidOpacity != null) palette.surfaceTop.copy(alpha = .94f) else palette.surfaceTop,
                    shape = GlassCardShape,
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .heightIn(max = maxMenuHeight)
                        .verticalScrollbar(importMenuScrollState)
                ) {
                    val imports = listOf(
                        ImportMenuAction.Clipboard to R.drawable.ic_copy,
                        ImportMenuAction.QRCode to R.drawable.ic_scan_24dp,
                        ImportMenuAction.LocalFile to R.drawable.ic_backup_24dp,
                    )
                    imports.forEach { (entry, icon) ->
                        DropdownMenuItem(
                            text = { Text(stringResource(entry.labelRes)) },
                            leadingIcon = { Icon(painterResource(icon), null, tint = palette.accent) },
                            onClick = { showImportMenu = false; onAction(entry.action) },
                        )
                    }
                }
            }
            Box(modifier = Modifier.wrapContentSize(Alignment.TopEnd)) {
                IconButton(onClick = { showMenu = true }) {
                    Icon(painterResource(R.drawable.ic_more_vert_24dp), contentDescription = stringResource(R.string.acc_more))
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                    scrollState = moreMenuScrollState,
                    containerColor = if (palette.liquidOpacity != null) palette.surfaceTop.copy(alpha = .94f) else palette.surfaceTop,
                    shape = GlassCardShape,
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .heightIn(max = maxMenuHeight)
                        .verticalScrollbar(moreMenuScrollState)
                ) {
                    RelayCatalogAction.entries.filter {
                        showPingActions || (it != RelayCatalogAction.Ping && it != RelayCatalogAction.PingMethod)
                    }.forEach { action ->
                        DropdownMenuItem(
                            enabled = action != RelayCatalogAction.Ping || canPing,
                            text = { Text(stringResource(if (action == RelayCatalogAction.Ping) pingActionLabel else action.label)) },
                            leadingIcon = { Icon(painterResource(action.icon), null, tint = palette.accent) },
                            onClick = { showMenu = false; onMoreMenuAction(action) },
                        )
                    }
                }
            }
        }
    )
}


internal enum class RelayCatalogAction(val label: Int, val icon: Int) {
    Ping(R.string.relay_ping, R.drawable.ic_relay_ping),
    PingMethod(R.string.relay_ping_method, R.drawable.ic_relay_ping),
    Groups(R.string.browser_groups, R.drawable.ic_subscriptions_24dp),
    Filters(R.string.browser_filters, R.drawable.ic_outline_filter_alt_24),
    AutoSelect(R.string.browser_auto, R.drawable.ic_catalog_auto),
    Recent(R.string.relay_recent_servers, R.drawable.ic_relay_clock),
    Multihop(R.string.relay_multihop_title, R.drawable.ic_routing_24dp),
    Clean(R.string.relay_catalog_maintenance, R.drawable.ic_delete_24dp),
}
