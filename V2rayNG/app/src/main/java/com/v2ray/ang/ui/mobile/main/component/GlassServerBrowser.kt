package com.v2ray.ang.ui.mobile.main.component

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.compose.reorderableDragHandle
import com.v2ray.ang.ui.mobile.main.CatalogNetwork
import com.v2ray.ang.ui.mobile.main.catalogMode
import com.v2ray.ang.ui.mobile.main.catalogNetworkLabel
import com.v2ray.ang.ui.mobile.main.filterCatalogNetwork
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainUiState
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ProfileRules
import com.v2ray.ang.ui.mobile.main.catalogProfileRules
import com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy
import com.v2ray.ang.ui.mobile.main.ServerCandidate
import com.v2ray.ang.ui.mobile.main.ServerRegion
import com.v2ray.ang.ui.mobile.main.serverCountryCodes
import com.v2ray.ang.ui.mobile.main.serverCountryFlag
import com.v2ray.ang.vm.ConnectionProfilesViewModel
import com.v2ray.ang.vm.MainViewModel
import com.v2ray.ang.vm.ServiceChecksViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.util.Locale

internal enum class ServerBrowserTab(@StringRes val label: Int) {
    Favorites(R.string.browser_favorites),
    All(R.string.browser_all),
    Groups(R.string.browser_groups),
}

@StringRes
internal fun ServerRegion.label(): Int = when (this) {
    ServerRegion.Europe -> R.string.browser_europe
    ServerRegion.Asia -> R.string.browser_asia
    ServerRegion.NorthAmerica -> R.string.browser_north_america
    ServerRegion.SouthAmerica -> R.string.browser_south_america
    ServerRegion.Africa -> R.string.browser_africa
    ServerRegion.MiddleEast -> R.string.browser_middle_east
    ServerRegion.Oceania -> R.string.browser_oceania
}

private data class BrowserFilterKey(
    val group: String,
    val query: String,
    val region: ServerRegion?,
    val tab: ServerBrowserTab,
    val rules: ProfileRules?,
    val networkMode: ProfileMode,
    val includeUnclassified: Boolean,
)

private data class BrowserResults(val key: BrowserFilterKey, val shown: List<ServerCandidate>, val testGuids: List<String>)

private data class BrowserIndex(
    val group: String? = null,
    val rows: Map<String, ServerRowUiModel> = emptyMap(),
    val candidates: List<ServerCandidate> = emptyList(),
)

@Composable
internal fun GlassServerBrowser(
    viewModel: MainViewModel,
    uiState: MainUiState,
    policy: ServerBrowserPolicy?,
    query: String,
    profiles: ConnectionProfilesViewModel,
    selectedServer: ServerRowUiModel?,
    serviceChecks: ServiceChecksViewModel,
    reducedEffects: Boolean,
    onConnectionDetails: () -> Unit,
    palette: GlassPalette,
    onAction: (MainAction) -> Unit,
    onMore: (String, ProfileItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var tab by rememberSaveable { mutableStateOf(ServerBrowserTab.All) }
    var profileFilter by rememberSaveable { mutableStateOf(ProfileMode.Auto) }
    val profileState by profiles.state.collectAsStateWithLifecycle()
    val networkMode = catalogMode(profileFilter, profileState.link.network)
    val rules = catalogProfileRules(profileState.settings, profileState.link.network, profileFilter)
    var region by rememberSaveable { mutableStateOf<ServerRegion?>(null) }
    var groupId by rememberSaveable { mutableStateOf<String?>(null) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var networkTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var countryTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var noMatch by rememberSaveable { mutableStateOf(false) }
    var catalogReady by remember { mutableStateOf(false) }
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.ENGLISH
    val currentPolicy = policy ?: ServerBrowserPolicy()
    val favorites = remember(currentPolicy.favorites) { currentPolicy.favorites.toHashSet() }
    val groups = uiState.groups.filter { it.id.isNotEmpty() }
    val groupLabels = remember(groups) {
        groups.associate { it.id to catalogNetworkLabel(listOfNotNull(it.remarks, it.subscriptionTitle).joinToString(" ")) }
    }
    val activeGroup = if (tab == ServerBrowserTab.Groups) groupId?.takeIf { id -> groups.any { it.id == id } } else ""
    val catalogGroup = activeGroup.orEmpty()
    val groupFlow = remember(catalogGroup) { viewModel.serverGroupState(catalogGroup) }
    val available by key(catalogGroup) { groupFlow.collectAsStateWithLifecycle() }
    LaunchedEffect(viewModel) {
        viewModel.loadBrowserCatalog()
        catalogReady = true
    }
    val index by produceState(BrowserIndex(), available.rows, currentPolicy.countries, currentPolicy.networks, groupLabels, locale, catalogGroup, uiState.isTesting) {
        if (uiState.isTesting && value.group == catalogGroup && value.rows.isNotEmpty()) return@produceState
        val rows = available.rows
        val countries = currentPolicy.countries
        value = withContext(Dispatchers.Default) {
            val displayNames = mutableMapOf<String, String>()
            val candidates = rows.map { row ->
                val country = countries[row.guid] ?: row.countryFromLabel
                val displayName = country?.let { code ->
                    displayNames.getOrPut(code) { Locale.Builder().setRegion(code).build().getDisplayCountry(locale) }
                }.orEmpty()
                val network = currentPolicy.networks[row.guid] ?: catalogNetworkLabel(row.remarks)
                    ?: groupLabels[row.profile.subscriptionId]
                ServerCandidate(row.guid, row.remarks, row.typeDescription, row.testDelayMillis, country, displayName, network)
            }
            BrowserIndex(
                catalogGroup, rows.associateBy(ServerRowUiModel::guid), candidates,
            )
        }
    }
    val filterKey = BrowserFilterKey(catalogGroup, query, region, tab, rules, networkMode, profileFilter == ProfileMode.Auto)
    val filtered by produceState<BrowserResults?>(null, index, currentPolicy, filterKey) {
        if (index.group != catalogGroup) return@produceState
        val requestedIndex = index
        if (query.isNotBlank()) delay(180)
        value = withContext(Dispatchers.Default) {
            val favoritesOnly = tab == ServerBrowserTab.Favorites
            val relevant = filterCatalogNetwork(requestedIndex.candidates, networkMode, rules, filterKey.includeUnclassified)
            val matching = currentPolicy.copy(hideUnavailable = false)
                .filtered(relevant, favoritesOnly, region, query)
            BrowserResults(
                filterKey,
                if (currentPolicy.hideUnavailable) matching.filter { it.delay >= 0 } else matching,
                matching.map(ServerCandidate::guid),
            )
        }
    }
    val currentResults = filtered?.takeIf { it.key == filterKey }
    val shown = currentResults?.shown.orEmpty()
    val testGuids = currentResults?.testGuids.orEmpty()
    val listState = rememberLazyListState()
    val canReorder = policy != null && query.isBlank() && region == null && when (tab) {
        ServerBrowserTab.Favorites -> !currentPolicy.hideUnavailable && !currentPolicy.sortByDelay
        ServerBrowserTab.All -> false
        ServerBrowserTab.Groups -> rules == null && !currentPolicy.hideUnavailable && !currentPolicy.sortByDelay && catalogGroup.isNotEmpty()
    }
    fun move(from: Any?, to: Any?) {
        if (!canReorder || from !is String || to !is String) return
        if (tab == ServerBrowserTab.Favorites) {
            viewModel.updateServerBrowserPolicy { it.moveFavorite(from, to) }
        } else {
            onAction(MainAction.MoveServer(catalogGroup, from, to))
        }
    }
    val listDrag = rememberReorderableLazyListState(listState) { from, to -> move(from.key, to.key) }
    LaunchedEffect(filterKey) { noMatch = false }
    LaunchedEffect(activeGroup) {
        if (tab == ServerBrowserTab.Groups && activeGroup != null && uiState.selectedGroupId != catalogGroup) {
            onAction(MainAction.SelectGroup(catalogGroup))
        }
    }
    val locate = uiState.locateTarget
    LaunchedEffect(locate, shown, tab, region, currentResults, catalogReady) {
        if (locate != null && catalogReady) {
            val indexOfRow = shown.indexOfFirst { it.guid == locate.serverGuid }
            if (indexOfRow >= 0) {
                listState.scrollToItem(indexOfRow)
                onAction(MainAction.LocateHandled(locate))
            } else if (tab != ServerBrowserTab.All || region != null) {
                tab = ServerBrowserTab.All
                region = null
            } else if (currentResults != null && index.rows.containsKey(locate.serverGuid)) {
                onAction(MainAction.LocateHandled(locate))
            }
        }
    }
    val busy = uiState.isTesting
    val isGroupPicker = tab == ServerBrowserTab.Groups && activeGroup == null
    Column(
        modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val rowContent: @Composable (ServerCandidate, Boolean, Modifier?) -> Unit = rowContent@{ candidate, dragging, handle ->
            val row = index.rows[candidate.guid] ?: return@rowContent
            GlassBrowserServerRow(
                candidate = candidate,
                row = row,
                policy = currentPolicy,
                favorite = row.guid in favorites,
                selected = uiState.selectedGuid == row.guid,
                dragging = dragging,
                dragHandle = handle,
                palette = palette,
                canTest = !busy,
                onSelect = { onAction(MainAction.SelectServer(row.guid)) },
                onFavorite = { viewModel.toggleFavoriteServer(row.guid) },
                onPin = { viewModel.updateServerBrowserPolicy { it.togglePin(row.guid) } },
                onTest = { viewModel.testServerDelays(catalogGroup, listOf(row.guid)) },
                onCountry = { countryTarget = row.guid },
                onNetwork = { networkTarget = row.guid },
                onEdit = { onAction(MainAction.EditServer(row.guid, row.profile)) },
                onMore = { onMore(row.guid, row.profile) },
            )
        }
        val listModifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().weight(1f)
        val listPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 8.dp)
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            SoftVpnSummary(uiState, selectedServer, palette, onConnectionDetails)
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ProfileMode.entries.forEach { mode ->
                    val (label, icon) = when (mode) {
                        ProfileMode.Auto -> R.string.profile_auto to R.drawable.ic_catalog_auto
                        ProfileMode.Wifi -> R.string.profile_wifi to R.drawable.ic_catalog_wifi
                        ProfileMode.Mobile -> R.string.soft_lte to R.drawable.ic_catalog_lte
                    }
                    val active = profileFilter == mode
                    Box(
                        Modifier.width(48.dp).heightIn(min = 42.dp)
                            .glassSurface(palette, GlassCardShape)
                            .background(palette.accent.copy(alpha = if (active) 0.17f else 0f))
                            .selectable(selected = active, role = Role.Tab, onClick = { profileFilter = mode }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(icon), stringResource(label), Modifier.size(20.dp),
                            tint = if (active) palette.accent else palette.foreground)
                    }
                }
            }
            var regionsOpen by rememberSaveable { mutableStateOf(false) }
            var actionsOpen by rememberSaveable { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrowserChip(stringResource(R.string.browser_favorites), tab == ServerBrowserTab.Favorites,
                    palette, Modifier.weight(1f)) {
                    tab = if (tab == ServerBrowserTab.Favorites) ServerBrowserTab.All else ServerBrowserTab.Favorites
                    onAction(MainAction.SelectGroup(""))
                }
                Box(Modifier.weight(1f)) {
                    BrowserChip(stringResource(region?.label() ?: R.string.browser_all_regions),
                        region != null, palette, Modifier.fillMaxWidth()) { regionsOpen = true }
                    DropdownMenu(regionsOpen, onDismissRequest = { regionsOpen = false }) {
                        (listOf(null) + ServerRegion.entries).forEach { option ->
                            DropdownMenuItem(text = { Text(stringResource(option?.label() ?: R.string.browser_all_regions)) },
                                onClick = { region = option; regionsOpen = false })
                        }
                    }
                }
                Box {
                    IconButton(onClick = { actionsOpen = true }) {
                        Icon(painterResource(R.drawable.ic_routing_24dp), stringResource(R.string.browser_filters),
                            tint = palette.secondary)
                    }
                    DropdownMenu(actionsOpen, onDismissRequest = { actionsOpen = false }) {
                        val section = if (tab == ServerBrowserTab.Groups) ServerBrowserTab.All else ServerBrowserTab.Groups
                        DropdownMenuItem(text = { Text(stringResource(section.label)) }, onClick = {
                            actionsOpen = false
                            tab = section
                            groupId = null
                            region = null
                            if (section == ServerBrowserTab.All) onAction(MainAction.SelectGroup(""))
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.browser_filters)) },
                            onClick = { actionsOpen = false; dialog = "filters" })
                        DropdownMenuItem(text = { Text(stringResource(if (busy) android.R.string.cancel else R.string.browser_ping)) },
                            enabled = !isGroupPicker && (busy || testGuids.isNotEmpty()), onClick = {
                                actionsOpen = false
                                if (busy) onAction(MainAction.CancelTesting)
                                else viewModel.testServerDelays(catalogGroup, testGuids)
                            })
                        DropdownMenuItem(text = { Text(stringResource(R.string.browser_auto)) },
                            enabled = !isGroupPicker && policy != null && !busy && shown.isNotEmpty(), onClick = {
                                actionsOpen = false
                                val best = currentPolicy.best(shown, region)
                                noMatch = best == null
                                best?.let { onAction(MainAction.SelectServer(it.guid)) }
                            })
                        DropdownMenuItem(text = { Text(stringResource(R.string.soft_show_services)) }, onClick = {
                            actionsOpen = false
                            dialog = "services"
                        })
                    }
                }
            }
            if (tab == ServerBrowserTab.Groups && activeGroup != null) {
                TextButton(onClick = { groupId = null }) { Text(stringResource(R.string.browser_groups)) }
            }
            if (noMatch) Text(stringResource(R.string.browser_no_candidate), color = palette.secondary)
        }
        if (!isGroupPicker && currentResults == null) {
            BrowserEmpty(palette, R.string.browser_loading)
        } else {
            LazyColumn(
                listModifier,
                state = listState,
                contentPadding = listPadding,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (isGroupPicker) {
                    val matchingGroups = groups.filter { it.remarks.contains(query, ignoreCase = true) }
                    items(matchingGroups, key = { it.id }) { group ->
                        Box(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)
                            .clickable {
                                groupId = group.id
                                onAction(MainAction.SelectGroup(group.id))
                            }.padding(15.dp)) {
                            Text(group.remarks, color = palette.foreground)
                        }
                    }
                    if (matchingGroups.isEmpty()) item { BrowserEmpty(palette, R.string.browser_no_groups) }
                } else if (shown.isEmpty()) {
                    item {
                        BrowserEmpty(palette, when {
                            tab == ServerBrowserTab.Favorites && currentPolicy.favorites.isEmpty() -> R.string.browser_no_favorites
                            rules != null && tab == ServerBrowserTab.All && query.isBlank() && region == null -> R.string.profile_no_server
                            else -> R.string.browser_empty
                        })
                    }
                } else {
                    items(shown, key = ServerCandidate::guid, contentType = { "profile" }) { candidate ->
                        if (canReorder) ReorderableItem(listDrag, key = candidate.guid) { dragging ->
                            rowContent(candidate, dragging, reorderableDragHandle())
                        } else rowContent(candidate, false, null)
                    }
                }

            }
        }
    }
    when (dialog) {
        "services" -> BrowserDialog(null, palette, onClose = { dialog = null }) {
            GlassServiceChecks(serviceChecks, palette, 8.dp, reducedEffects)
        }
        "filters" -> BrowserFilterDialog(currentPolicy, policy != null, palette, viewModel::updateServerBrowserPolicy,
            onRegions = { dialog = "regions" }, onClose = { dialog = null })
        "regions" -> BrowserRegionDialog(currentPolicy, policy != null, palette, locale, viewModel::updateServerBrowserPolicy) {
            dialog = "filters"
        }
    }
    networkTarget?.let { guid ->
        BrowserDialog(R.string.catalog_network, palette, onClose = { networkTarget = null }) {
            (listOf(null) + CatalogNetwork.entries).forEach { option ->
                val title = when (option) {
                    null -> R.string.profile_auto
                    CatalogNetwork.Wifi -> R.string.profile_wifi
                    CatalogNetwork.Mobile -> R.string.soft_lte
                    CatalogNetwork.Both -> R.string.catalog_both_networks
                }
                TextButton(onClick = {
                    viewModel.updateServerBrowserPolicy {
                        it.copy(networks = if (option == null) it.networks - guid else it.networks + (guid to option))
                    }
                    networkTarget = null
                }) {
                    Text(stringResource(title))
                }
            }
        }
    }
    countryTarget?.let { guid ->
        BrowserCountryDialog(locale, palette, onClose = { countryTarget = null }) { code ->
            viewModel.updateServerBrowserPolicy {
                it.copy(countries = if (code == null) it.countries - guid else it.countries + (guid to code))
            }
            countryTarget = null
        }
    }
}

@Composable
private fun BrowserEmpty(palette: GlassPalette, @StringRes label: Int) {
    Text(stringResource(label), Modifier.padding(14.dp), color = palette.secondary)
}

@Composable
private fun BrowserChip(
    label: String,
    active: Boolean,
    palette: GlassPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val fill = palette.accent.copy(alpha = if (active) 0.17f else 0f)
    Box(
        modifier.glassSurface(palette, GlassCardShape).background(fill)
            .semantics { selected = active }.clickable(role = Role.Tab, onClick = onClick)
            .heightIn(min = 40.dp).padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (active) palette.accent else palette.foreground,
            style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun GlassBrowserServerRow(
    candidate: ServerCandidate,
    row: ServerRowUiModel,
    policy: ServerBrowserPolicy,
    favorite: Boolean,
    selected: Boolean,
    dragging: Boolean,
    dragHandle: Modifier?,
    palette: GlassPalette,
    canTest: Boolean,
    onSelect: () -> Unit,
    onFavorite: () -> Unit,
    onPin: () -> Unit,
    onTest: () -> Unit,
    onCountry: () -> Unit,
    onNetwork: () -> Unit,
    onEdit: () -> Unit,
    onMore: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val pinned = row.guid in policy.pinned
    val country = candidate.country
    val flag = country?.let(::serverCountryFlag)
    val measured = when {
        candidate.delay > 0 -> stringResource(R.string.server_test_delay_value, candidate.delay)
        candidate.delay < 0 -> stringResource(R.string.browser_unavailable)
        else -> stringResource(R.string.browser_unmeasured)
    }
    val delayColor = when {
        candidate.delay < 0 -> MaterialTheme.colorScheme.error
        candidate.delay in 1..149 -> palette.connected
        candidate.delay >= 150 -> palette.foreground
        else -> palette.secondary
    }
    val excluded = candidate.region?.let(policy.excludedRegions::contains) == true ||
        country?.let(policy.excludedCountries::contains) == true
    Box {
        Row(
            Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)
                .background(palette.accent.copy(alpha = if (selected || dragging) 0.13f else 0f))
                .semantics { this.selected = selected }
                .combinedClickable(onLongClickLabel = stringResource(R.string.acc_more),
                    onLongClick = { expanded = true }, onClick = onSelect)
                .heightIn(min = if (policy.compact) 44.dp else 52.dp)
                .padding(start = 7.dp, end = 2.dp, top = 1.dp, bottom = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (flag == null) {
                Icon(painterResource(R.drawable.ic_nav_servers_24dp), null, Modifier.size(20.dp), tint = palette.accent)
            } else {
                Text(flag, style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f)) {
                val declaredFlag = row.countryFromLabel?.let(::serverCountryFlag)
                val title = declaredFlag?.let { row.remarks.trimStart().removePrefix(it).trimStart() } ?: row.remarks
                Text(title, color = palette.foreground, fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (policy.compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                val description = listOf(candidate.countryName, row.typeDescription).filter(String::isNotBlank).joinToString(" · ")
                Text(description, color = palette.secondary, style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!policy.compact && row.statistics.isNotBlank()) {
                    Text(row.statistics, color = palette.secondary, style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(measured, color = delayColor, style = MaterialTheme.typography.labelSmall)
                if (pinned) Text(stringResource(R.string.browser_pinned), color = palette.accent,
                    style = MaterialTheme.typography.labelSmall)
                if (excluded) Text(stringResource(R.string.browser_excluded), color = palette.secondary,
                    style = MaterialTheme.typography.labelSmall)
            }
            if (dragHandle != null) {
                Icon(painterResource(R.drawable.ic_menu_24dp), stringResource(R.string.browser_reorder),
                    dragHandle.size(30.dp).padding(5.dp), tint = palette.secondary)
            }
            val favoriteLabel = stringResource(if (favorite) R.string.glass_home_unfavorite else R.string.glass_home_favorite)
            IconButton(
                onClick = onFavorite,
                modifier = Modifier.size(40.dp).semantics { contentDescription = favoriteLabel },
            ) {
                Text(
                    if (favorite) "★" else "☆",
                    color = if (favorite) palette.accent else palette.secondary,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics {
                        this.selected = favorite
                    },
                )
            }
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            val options = listOf(
                (if (pinned) R.string.browser_unpin else R.string.browser_pin) to onPin,
                R.string.browser_ping_one to onTest,
                R.string.browser_country to onCountry,
                R.string.catalog_network to onNetwork,
                R.string.acc_edit to onEdit,
                R.string.acc_more to onMore,
            )
            options.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(stringResource(label)) },
                    enabled = label != R.string.browser_ping_one || canTest,
                    onClick = { expanded = false; action() })
            }
        }
    }
}

@Composable
private fun BrowserDialog(
    @StringRes title: Int?,
    palette: GlassPalette,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth()
                .glassSurface(palette, GlassCardShape)
                .padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (title != null) Text(stringResource(title), color = palette.foreground, style = MaterialTheme.typography.titleLarge)
            content()
            TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.browser_done))
            }
        }
    }
}

@Composable
private fun BrowserOption(
    @StringRes title: Int,
    checked: Boolean,
    enabled: Boolean,
    palette: GlassPalette,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(title), Modifier.weight(1f), color = palette.foreground,
            style = MaterialTheme.typography.bodyMedium)
        val description = stringResource(title)
        Switch(checked, onChange, enabled = enabled,
            modifier = Modifier.semantics { contentDescription = description })
    }
}

@Composable
private fun BrowserFilterDialog(
    policy: ServerBrowserPolicy,
    ready: Boolean,
    palette: GlassPalette,
    onChange: ((ServerBrowserPolicy) -> ServerBrowserPolicy) -> Unit,
    onRegions: () -> Unit,
    onClose: () -> Unit,
) {
    BrowserDialog(R.string.browser_filters, palette, onClose) {
        BrowserOption(R.string.browser_sort_ping, policy.sortByDelay, ready, palette) { checked ->
            onChange { it.copy(sortByDelay = checked) }
        }
        BrowserOption(R.string.browser_hide_unavailable, policy.hideUnavailable, ready, palette) { checked ->
            onChange { it.copy(hideUnavailable = checked) }
        }
        BrowserOption(R.string.glass_home_compact, policy.compact, ready, palette) { checked ->
            onChange { it.copy(compact = checked) }
        }
        TextButton(onClick = onRegions) { Text(stringResource(R.string.browser_manage_regions)) }
    }
}

@Composable
private fun BrowserRegionDialog(
    policy: ServerBrowserPolicy,
    ready: Boolean,
    palette: GlassPalette,
    locale: Locale,
    onChange: ((ServerBrowserPolicy) -> ServerBrowserPolicy) -> Unit,
    onClose: () -> Unit,
) {
    var addCountry by rememberSaveable { mutableStateOf(false) }
    BrowserDialog(R.string.browser_manage_regions, palette, onClose) {
        Text(stringResource(R.string.browser_region_hint), color = palette.secondary,
            style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            items(policy.priorities, key = { it.id }) { region ->
                Row(
                    Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(region.label()), color = palette.foreground,
                            style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(if (region in policy.excludedRegions) R.string.browser_excluded else R.string.browser_allowed),
                            color = palette.secondary, style = MaterialTheme.typography.labelSmall)
                    }
                    val name = stringResource(region.label())
                    IconButton(
                        enabled = ready && policy.priorities.firstOrNull() != region,
                        onClick = {
                            onChange {
                                val order = it.priorities.toMutableList()
                                val from = order.indexOf(region)
                                if (from > 0) order.add(from - 1, order.removeAt(from))
                                it.copy(priorities = order)
                            }
                        },
                    ) {
                        Text("↑", color = palette.accent, modifier = Modifier.semantics {
                            contentDescription = name
                        })
                    }
                    Switch(
                        checked = region !in policy.excludedRegions,
                        enabled = ready,
                        onCheckedChange = { allowed ->
                            onChange {
                                it.copy(excludedRegions = if (allowed) it.excludedRegions - region else it.excludedRegions + region)
                            }
                        },
                        modifier = Modifier.semantics { contentDescription = name },
                    )
                }
            }
            item {
                TextButton(onClick = { addCountry = true }, enabled = ready) {
                    Text(stringResource(R.string.browser_exclude_country))
                }
            }
            items(policy.excludedCountries.sorted(), key = { it }) { code ->
                val name = remember(code, locale) { Locale.Builder().setRegion(code).build().getDisplayCountry(locale) }
                Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${serverCountryFlag(code)} $name", Modifier.weight(1f), color = palette.foreground)
                    TextButton(onClick = { onChange { it.copy(excludedCountries = it.excludedCountries - code) } }) {
                        Text(stringResource(R.string.browser_allow))
                    }
                }
            }
        }
    }
    if (addCountry) BrowserCountryDialog(locale, palette, allowAuto = false, onClose = { addCountry = false }) { code ->
        if (code != null) onChange { it.copy(excludedCountries = it.excludedCountries + code) }
        addCountry = false
    }
}

@Composable
private fun BrowserCountryDialog(
    locale: Locale,
    palette: GlassPalette,
    allowAuto: Boolean = true,
    onClose: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val options by produceState(emptyList<Pair<String, String>>(), locale, query) {
        value = withContext(Dispatchers.Default) {
            val collator = java.text.Collator.getInstance(locale)
            serverCountryCodes.map { code -> code to Locale.Builder().setRegion(code).build().getDisplayCountry(locale) }
                .filter { (code, name) -> name.contains(query, ignoreCase = true) || code.equals(query, ignoreCase = true) }
                .sortedWith { first, second -> collator.compare(first.second, second.second) }
        }
    }
    BrowserDialog(R.string.browser_country, palette, onClose) {
        OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.menu_item_search)) })
        if (allowAuto) TextButton(onClick = { onSelect(null) }) { Text(stringResource(R.string.browser_country_from_flag)) }
        LazyColumn(Modifier.heightIn(max = 320.dp)) {
            items(options, key = { it.first }) { (code, name) ->
                Box(Modifier.fillMaxWidth().clickable { onSelect(code) }
                    .heightIn(min = 48.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    Text("${serverCountryFlag(code)} $name", color = palette.foreground)
                }
            }
        }
    }
}
