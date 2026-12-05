package com.v2ray.ang.ui.mobile.main.component

import com.v2ray.ang.handler.ServerDuplicateFinder
import androidx.compose.ui.platform.LocalView
import com.v2ray.ang.ui.mobile.compose.RelayRefreshIndicator
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import com.v2ray.ang.ui.mobile.compose.RelayRowSwipe
import com.v2ray.ang.ui.mobile.compose.subscriptionMarkerColor
import com.v2ray.ang.ui.mobile.compose.relayGesturesEnabled
import com.v2ray.ang.ui.mobile.compose.relayHaptic
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.progressSemantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.alpha
import java.text.DateFormat
import java.util.Date

import androidx.compose.ui.platform.LocalContext
import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.PingMethod
import com.v2ray.ang.dto.PingVerificationIssue
import com.v2ray.ang.ui.mobile.main.CatalogDiagnosticCounts
import com.v2ray.ang.ui.mobile.main.CatalogDiagnosticScope
import com.v2ray.ang.ui.mobile.main.CatalogDiagnosticProtocol
import com.v2ray.ang.ui.mobile.main.CatalogDiagnosticRow
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.ui.mobile.main.CatalogDiagnostics
import com.v2ray.ang.ui.mobile.main.CatalogDiagnosticStorage
import com.v2ray.ang.ui.mobile.main.CatalogExclusion
import com.v2ray.ang.ui.mobile.main.catalogQueryTerms
import com.v2ray.ang.util.Utils
import com.v2ray.ang.ui.mobile.main.CatalogPingStatus
import com.v2ray.ang.ui.mobile.main.canHideServer
import com.v2ray.ang.ui.mobile.main.catalogPingStatus
import com.v2ray.ang.dto.supportsTcpPing
import com.v2ray.ang.vm.ProfileLink
import com.v2ray.ang.vm.observeLink
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.v2ray.ang.handler.SubscriptionCatalogState
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.main.relayCatalogNetwork
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.compose.reorderableDragHandle
import com.v2ray.ang.ui.mobile.main.CatalogNetwork
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainUiState
import com.v2ray.ang.ui.mobile.main.ProfileMode
import com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy
import com.v2ray.ang.ui.mobile.main.ServerCandidate
import com.v2ray.ang.ui.mobile.main.ServerRegion
import com.v2ray.ang.ui.mobile.main.serverCountryCodes
import com.v2ray.ang.ui.mobile.main.serverCountryFlag
import com.v2ray.ang.vm.MainViewModel
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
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
    val favoritesOnly: Boolean,
    val networkMode: ProfileMode,
)

private data class BrowserResults(
    val key: BrowserFilterKey,
    val index: BrowserIndex,
    val policy: ServerBrowserPolicy,
    val shown: List<ServerCandidate>,
)

private data class BrowserIndex(
    val group: String? = null,
    val rows: Map<String, ServerRowUiModel> = emptyMap(),
    val candidates: List<ServerCandidate> = emptyList(),
)

private data class CatalogEntry(
    val key: String,
    val candidate: ServerCandidate,
    val headingCount: Int = 0,
)

internal fun catalogRowHeight(compact: Boolean, concise: Boolean): Int =
    if (compact) 48 else if (concise) 60 else 64

internal fun catalogRowVerticalPadding(compact: Boolean): Int = if (compact) 0 else 4

@Composable
internal fun GlassServerBrowser(
    viewModel: MainViewModel,
    uiState: MainUiState,
    policy: ServerBrowserPolicy?,
    selectedServer: ServerRowUiModel?,
    requestedGroup: String?,
    groupRequest: Int,
    loading: Boolean,
    dark: Boolean,
    onConnectionDetails: () -> Unit,
    palette: GlassPalette,
    updateViewModel: com.v2ray.ang.vm.CheckUpdateViewModel,
    onAction: (MainAction) -> Unit,
    onMore: (String, ProfileItem) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    onClear: (MainMoreMenuAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val runningGuid = uiState.runningServerGuid.takeIf { uiState.isRunning }
    var locateActive by remember(runningGuid) { mutableStateOf(false) }
    var revealedGroup by remember(runningGuid) { mutableStateOf<String?>(null) }
    var groupCountries by remember { mutableStateOf(MmkvManager.decodeSettingsBool(AppConfig.PREF_RELAY_COUNTRY_GROUPS)) }
    var collapsedCountries by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var compactDensity by remember { mutableStateOf(MmkvManager.decodeSettingsBool(AppConfig.PREF_RELAY_COMPACT_CATALOG, false)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        groupCountries = MmkvManager.decodeSettingsBool(AppConfig.PREF_RELAY_COUNTRY_GROUPS)
        compactDensity = MmkvManager.decodeSettingsBool(AppConfig.PREF_RELAY_COMPACT_CATALOG, false)
        viewModel.refreshUiSettings()
    }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var profileFilter by rememberSaveable { mutableStateOf(ProfileMode.Auto) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val closeSearch = { searchOpen = false; query = "" }
    BackHandler(enabled = searchOpen) { closeSearch() }
    var region by rememberSaveable { mutableStateOf<ServerRegion?>(null) }
    var groupId by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(groupRequest) { if (requestedGroup != null) groupId = requestedGroup }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var networkTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var countryTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var noMatch by rememberSaveable { mutableStateOf(false) }
    var catalogReady by remember { mutableStateOf(false) }
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.ENGLISH
    val pingMethod by viewModel.pingMethod.collectAsStateWithLifecycle()
    val unavailableLast by viewModel.unavailableLast.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val panel by ControlPanelSettings.state.collectAsStateWithLifecycle()
    val pause by viewModel.vpnPause.collectAsStateWithLifecycle()
    val physicalLink by remember(context) { observeLink(context) }.collectAsStateWithLifecycle(ProfileLink())
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val now by produceState(System.currentTimeMillis(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = System.currentTimeMillis()
                delay(60_000)
            }
        }
    }
    val measurementKey = PingMeasurement.key(physicalLink.network.name, pingMethod)
    val tcpKey = PingMeasurement.key(physicalLink.network.name, PingMethod.Tcp)
    val realKey = PingMeasurement.key(physicalLink.network.name, PingMethod.Real)
    val pingRows = viewModel.pingRows.collectAsStateWithLifecycle()
    val completedPings = if (uiState.isTesting) emptyMap() else pingRows.value.results
    val currentPolicy = policy ?: ServerBrowserPolicy()
    val favorites = remember(currentPolicy.favorites) { currentPolicy.favorites.toHashSet() }
    val disabledGroups = remember(uiState.groups) { uiState.groups.filterNot { it.enabled }.map { it.id }.toSet() }
    val groups = uiState.groups.filter { it.id.isNotEmpty() && it.enabled }
    var renameGuid by rememberSaveable { mutableStateOf<String?>(null) }
    var aliasesRevision by remember { mutableStateOf(0) }
    val aliasScope = rememberCoroutineScope()
    val subscriptions = groups.filter { it.id != AppConfig.DEFAULT_SUBSCRIPTION_ID }
    LaunchedEffect(uiState.groups) {
        if (groupId.isNotEmpty() && groups.none { it.id == groupId }) {
            groupId = if (groupId in disabledGroups) "" else viewModel.availableBrowserGroup(groupId)
        }
    }
    val catalogGroup = groupId
    var storedCatalog by remember(catalogGroup) { mutableStateOf<SubscriptionCatalogState?>(null) }
    var catalogRestored by remember(catalogGroup, groupCountries) { mutableStateOf(false) }
    var rememberedServer by remember(catalogGroup) { mutableStateOf<String?>(null) }
    val groupFlow = remember(catalogGroup) { viewModel.serverGroupState(catalogGroup) }
    val available by key(catalogGroup) { groupFlow.collectAsStateWithLifecycle() }
    LaunchedEffect(viewModel, catalogGroup) {
        catalogReady = false
        val state = withContext(Dispatchers.IO) { SubscriptionCatalogState.read(catalogGroup) }
        favoritesOnly = state.favorites
        profileFilter = ProfileMode.entries.firstOrNull { it.name == state.mode } ?: ProfileMode.Auto
        region = ServerRegion.entries.firstOrNull { it.id == state.region }
        rememberedServer = state.server
        storedCatalog = state
        viewModel.loadBrowserCatalog(catalogGroup)
        catalogReady = true
    }
    val index by produceState(BrowserIndex(), available.rows, currentPolicy.countries, currentPolicy.networks, locale, catalogGroup, uiState.isTesting, measurementKey, realKey, now, disabledGroups, aliasesRevision, completedPings) {
        if (uiState.isTesting && value.group == catalogGroup && value.rows.isNotEmpty()) return@produceState
        val rawRows = available.rows.filterNot { it.profile.subscriptionId in disabledGroups }
        val aliases = withContext(Dispatchers.IO) {
            rawRows.mapNotNull { row -> MmkvManager.serverAlias(row.guid)?.let { row.guid to it } }.toMap()
        }
        val rows = rawRows
        val countries = currentPolicy.countries
        value = withContext(Dispatchers.Default) {
            val displayNames = mutableMapOf<String, String>()
            val asOf = maxOf(now, System.currentTimeMillis())
            val candidates = rows.map { row ->
                val country = countries[row.guid] ?: row.countryFromLabel
                val displayName = country?.let { code ->
                    displayNames.getOrPut(code) { Locale.Builder().setRegion(code).build().getDisplayCountry(locale) }
                }.orEmpty()
                val network = relayCatalogNetwork(row.remarks, currentPolicy.networks[row.guid])
                val proxySample = row.pingMeasurements[measurementKey].takeIf { pingMethod == PingMethod.Real }
                val sample = proxySample ?: row.pingMeasurements[tcpKey].takeIf { row.profile.supportsTcpPing() }
                val attempt = completedPings[row.guid]
                val unverified = attempt?.unverified == true && attempt.measurementKey == measurementKey &&
                    attempt.measuredAt >= (sample?.measuredAt ?: 0)
                val status = catalogPingStatus(sample, asOf,
                    row.testDelayMillis.takeIf { pingMethod == PingMethod.Real && row.pingMeasurements.isEmpty() } ?: 0,
                    unverified || pingMethod == PingMethod.Tcp && !row.profile.supportsTcpPing())
                val measuredDelay = sample?.takeIf { status == CatalogPingStatus.Success || status == CatalogPingStatus.Unavailable }
                    ?.delayMillis ?: 0L
                val score = com.v2ray.ang.ui.mobile.doctor.catalogConnectionScore(row.pingMeasurements[realKey]?.history, asOf)
                ServerCandidate(row.guid, aliases[row.guid] ?: row.remarks, row.typeDescription, measuredDelay,
                    country, displayName, network, status == CatalogPingStatus.Stale, score,
                    confirmedUnavailable = status.canHideServer(if (proxySample != null) PingMethod.Real else PingMethod.Tcp))
            }
            BrowserIndex(
                catalogGroup, rows.associateBy(ServerRowUiModel::guid), candidates,
            )
        }
    }
    val filterKey = BrowserFilterKey(catalogGroup, query, region, favoritesOnly, profileFilter)
    val filtered by produceState<BrowserResults?>(null, index, currentPolicy, filterKey, unavailableLast, runningGuid) {
        if (index.group != catalogGroup) return@produceState
        val requestedIndex = index
        if (query.isNotBlank()) delay(180)
        value = withContext(Dispatchers.Default) {
            val relevant = requestedIndex.candidates.filter { it.network?.matches(profileFilter) == true }
            BrowserResults(filterKey, requestedIndex, currentPolicy,
                currentPolicy.filtered(relevant, favoritesOnly, region, query, unavailableLast, runningGuid))
        }
    }
    val currentResults = filtered?.takeIf { it.key == filterKey }
    val visibleIndex = currentResults?.index ?: index
    val filteredRows = currentResults?.shown.orEmpty()
    val shown = remember(currentResults, catalogGroup, visibleIndex, revealedGroup, runningGuid) {
        val revealed = if (currentResults != null && revealedGroup == catalogGroup && runningGuid != null &&
            filteredRows.none { it.guid == runningGuid }) visibleIndex.candidates.firstOrNull { it.guid == runningGuid } else null
        if (revealed == null) filteredRows else listOf(revealed) + filteredRows
    }
    val countryGroups = remember(shown, groupCountries) {
        if (groupCountries) shown.groupBy { it.country.orEmpty() } else emptyMap()
    }
    val entries = remember(shown, countryGroups, collapsedCountries, groupCountries) {
        if (!groupCountries) shown.map { CatalogEntry(it.guid, it) }
        else buildList {
            countryGroups.forEach { (country, rows) ->
                add(CatalogEntry("country:$country", rows.first(), rows.size))
                if (country !in collapsedCountries) rows.forEach { add(CatalogEntry(it.guid, it)) }
            }
        }
    }
    val diagnostics = remember { CatalogDiagnostics() }
    var diagnosticReport by remember { mutableStateOf("") }
    var diagnosticTraceGroup by remember { mutableStateOf<String?>(null) }
    var capturingDiagnostic by remember { mutableStateOf(false) }
    fun captureDiagnostic() {
        if (capturingDiagnostic) return
        capturingDiagnostic = true
        aliasScope.launch {
            try {
                val vmRows = available.rows.associateBy { it.guid }
                val rememberedIds = diagnostics.trackedProfiles() + vmRows.keys
                val (storage, refreshes, storedPolicy) = withContext(Dispatchers.IO) {
                    if (diagnosticTraceGroup != catalogGroup) MmkvManager.startCatalogRefreshTrace(catalogGroup)
                    Triple(MmkvManager.readCatalogStorageRows(catalogGroup, rememberedIds),
                        MmkvManager.readCatalogRefreshTrace(catalogGroup),
                        ServerBrowserPolicy.decode(MmkvManager.decodeSettingsString(AppConfig.PREF_SERVER_BROWSER)))
                }
                diagnosticTraceGroup = catalogGroup
                val stored = storage.filterValues { it.indexed }
                val candidates = visibleIndex.candidates.associateBy { it.guid }
                val shownIds = shown.mapTo(hashSetOf()) { it.guid }
                val lazyIds = entries.filter { it.headingCount == 0 }.mapTo(hashSetOf()) { it.key }
                val terms = catalogQueryTerms(query)
                val aligned = currentResults?.policy == currentPolicy && visibleIndex.group == catalogGroup
                val favoritesIds = currentPolicy.favorites.toSet()
                val reasons = (storage.keys + candidates.keys + lazyIds).associateWith { guid ->
                    val profile = storage[guid]?.profile
                    val row = vmRows[guid]
                    val candidate = candidates[guid]
                    val exclusion = when {
                        guid !in stored -> if (profile != null) CatalogExclusion.UnindexedPayloadPresent
                            else CatalogExclusion.UnindexedPayloadMissing
                        profile == null -> CatalogExclusion.NoPayload
                        guid in lazyIds -> CatalogExclusion.Visible
                        !aligned -> CatalogExclusion.FilterSnapshotPending
                        profile.subscriptionId in disabledGroups -> CatalogExclusion.GroupDisabled
                        row == null && available.isFiltered -> CatalogExclusion.ViewModelSearch
                        row == null -> CatalogExclusion.MissingViewModelRow
                        candidate == null -> CatalogExclusion.MissingBrowserRow
                        guid in shownIds && groupCountries && candidate.country.orEmpty() in collapsedCountries ->
                            CatalogExclusion.CollapsedCountry
                        guid in shownIds -> CatalogExclusion.MissingLazyRow
                        candidate.network?.matches(profileFilter) != true -> CatalogExclusion.Network
                        else -> currentPolicy.exclusion(candidate, favoritesOnly, favoritesIds, region, terms, runningGuid)
                            ?: CatalogExclusion.FilterSnapshotPending
                    }
                    val config = profile ?: row?.profile
                    val protocol = when {
                        config == null -> CatalogDiagnosticProtocol.Unknown
                        config.configType == EConfigType.HYSTERIA2 -> CatalogDiagnosticProtocol.Hysteria2
                        config.configType == EConfigType.VLESS && config.security == "reality" ->
                            if (config.network == "xhttp") CatalogDiagnosticProtocol.XhttpReality else CatalogDiagnosticProtocol.Reality
                        else -> CatalogDiagnosticProtocol.Other
                    }
                    CatalogDiagnosticRow(exclusion, protocol)
                }
                val scope = when (catalogGroup) {
                    "" -> CatalogDiagnosticScope.All
                    AppConfig.DEFAULT_SUBSCRIPTION_ID -> CatalogDiagnosticScope.Local
                    else -> CatalogDiagnosticScope.Subscription
                }
                diagnostics.capture(CatalogDiagnosticCounts(scope, stored.size, stored.values.count { it.profile != null },
                    vmRows.size, candidates.size, shown.size, lazyIds.size, uiState.isRunning, uiState.isTesting,
                    currentPolicy.hideUnavailable, favoritesOnly, query.isNotBlank(),
                    region != null, profileFilter, groupCountries, currentPolicy.sortByDelay,
                    currentPolicy.sortByReliability, unavailableLast, regionValue = region, vmSearch = available.isFiltered,
                    collapsed = if (groupCountries) collapsedCountries.size else 0, runningReveal = revealedGroup == catalogGroup,
                    storedHideUnavailable = storedPolicy.hideUnavailable, pingMode = pingMethod, manualFavorites = currentPolicy.manualFavorites),
                    reasons, pingRows.value.results, storage.entries.withIndex().associate { (position, entry) ->
                        entry.key to CatalogDiagnosticStorage(position.takeIf { entry.value.indexed }?.plus(1),
                            entry.value.payloadFingerprint, entry.value.measurements)
                    }, refreshes)
                diagnosticReport = diagnostics.report
            } finally {
                capturingDiagnostic = false
            }
        }
    }
    val listState = key(catalogGroup, groupCountries) { rememberLazyListState() }
    val visibleEntries by rememberUpdatedState(entries)
    LaunchedEffect(catalogGroup, groupCountries, catalogReady, storedCatalog, currentResults) {
        val saved = storedCatalog
        if (!catalogReady || saved == null || currentResults == null || catalogRestored) return@LaunchedEffect
        if (shown.isNotEmpty()) {
            val keys = entries.map(CatalogEntry::key)
            listState.scrollToItem(saved.position(keys), saved.offset.coerceAtLeast(0))
        }
        catalogRestored = true
    }
    LaunchedEffect(catalogGroup, groupCountries, catalogRestored) {
        if (!catalogRestored) return@LaunchedEffect
        snapshotFlow {
            val index = listState.firstVisibleItemIndex
            val snapshot = SubscriptionCatalogState(
                server = rememberedServer, mode = profileFilter.name, region = region?.id,
                favorites = favoritesOnly, firstServer = visibleEntries.getOrNull(index)?.key,
                index = index, offset = listState.firstVisibleItemScrollOffset,
            )
            val previous = storedCatalog
            when {
                query.isNotBlank() && previous != null -> snapshot.copy(
                    firstServer = previous.firstServer, index = previous.index, offset = previous.offset,
                )
                listState.isScrollInProgress -> null
                else -> snapshot
            }
        }.collect { state ->
            if (state != null && state != storedCatalog) {
                withContext(Dispatchers.IO) { SubscriptionCatalogState.save(catalogGroup, state) }
                storedCatalog = state
            }
        }
    }
    LaunchedEffect(locateActive, runningGuid, currentResults, catalogRestored, entries) {
        if (locateActive && runningGuid != null && currentResults != null && catalogRestored) {
            val country = shown.find { it.guid == runningGuid }?.country.orEmpty()
            if (groupCountries && country in collapsedCountries && shown.any { it.guid == runningGuid }) {
                collapsedCountries = collapsedCountries - country
                return@LaunchedEffect
            }
            val position = entries.indexOfFirst { it.key == runningGuid }
            locateActive = false
            if (position >= 0) listState.scrollToItem(position)
            else if (revealedGroup == null) dialog = "reveal-active"
            else noMatch = true
        }
    }
    val canReorder = revealedGroup != catalogGroup && policy != null && query.isBlank() && region == null && profileFilter == ProfileMode.Auto &&
        (if (favoritesOnly) currentPolicy.manualFavorites
        else !currentPolicy.hideUnavailable && !currentPolicy.sortByDelay && !currentPolicy.sortByReliability && !unavailableLast && catalogGroup.isNotEmpty())
    fun move(from: Any?, to: Any?) {
        if (!canReorder || from !is String || to !is String) return
        if (groupCountries) {
            val source = shown.find { it.guid == from } ?: return
            val target = shown.find { it.guid == to } ?: return
            if (source.country != target.country) return
        }
        if (favoritesOnly) {
            viewModel.updateServerBrowserPolicy { it.moveFavorite(from, to) }
        } else {
            onAction(MainAction.MoveServer(catalogGroup, from, to))
        }
    }
    val listDrag = rememberReorderableLazyListState(listState) { from, to -> move(from.key, to.key) }
    LaunchedEffect(filterKey) { noMatch = false }
    val locate = uiState.locateTarget
    LaunchedEffect(locate, currentResults, catalogReady, entries) {
        if (locate != null && catalogReady && currentResults != null) {
            val candidate = shown.find { it.guid == locate.serverGuid }
            val country = candidate?.country.orEmpty()
            if (groupCountries && candidate != null && country in collapsedCountries) {
                collapsedCountries = collapsedCountries - country
                return@LaunchedEffect
            }
            val position = entries.indexOfFirst { it.key == locate.serverGuid }
            if (position >= 0) {
                listState.scrollToItem(position)
                onAction(MainAction.LocateHandled(locate))
            } else if (favoritesOnly || region != null || profileFilter != ProfileMode.Auto || query.isNotBlank()) {
                favoritesOnly = false
                region = null
                profileFilter = ProfileMode.Auto
                closeSearch()
            } else if (catalogGroup.isNotEmpty()) {
                groupId = ""
            } else {
                onAction(MainAction.LocateHandled(locate))
            }
        }
    }
    val view = LocalView.current
    val gestures = relayGesturesEnabled()
    val refreshingGroup by viewModel.subscriptionRefreshing.collectAsStateWithLifecycle()
    val refreshTarget = subscriptions.firstOrNull { it.id == catalogGroup }?.id
    val refreshEnabled = gestures && refreshTarget != null && !loading && refreshingGroup == null
    val refreshing = gestures && refreshTarget != null && refreshingGroup == refreshTarget
    val busy = uiState.isTesting
    val canPing = filteredRows.isNotEmpty() && !busy
    val runPing: () -> Unit = {
        if (uiState.bulkPingProgress != null) onAction(MainAction.CancelTesting)
        else if (canPing) viewModel.testServerDelays(catalogGroup, filteredRows.map(ServerCandidate::guid),
            onlyTcp = pingMethod == PingMethod.Tcp, rejectIfRunning = true)
    }
    Column(
        modifier.fillMaxSize().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MainTopBar(
            palette = palette,
            isLoading = loading,
            searchOpen = searchOpen,
            query = query,
            onQueryChange = { query = it },
            onSearchClose = closeSearch,
            onSearchOpen = { searchOpen = true },
            onAction = onAction,
            showPingActions = PanelAction.Ping !in listOf(panel.sides.first, panel.sides.second),
            pingActionLabel = if (uiState.bulkPingProgress == null) R.string.relay_ping else R.string.relay_stop_ping,
            canPing = canPing || uiState.bulkPingProgress != null,
            onMoreMenuAction = { action ->
                when (action) {
                    RelayCatalogAction.Ping -> runPing()
                    RelayCatalogAction.PingMethod -> dialog = "ping-method"
                    RelayCatalogAction.Groups -> dialog = "groups"
                    RelayCatalogAction.Filters -> dialog = "filters"
                    RelayCatalogAction.AutoSelect -> {
                        val best = currentPolicy.best(shown, region).takeUnless { busy }
                        noMatch = best == null
                        best?.let { onAction(MainAction.SelectServer(it.guid)) }
                    }
                    RelayCatalogAction.Recent -> dialog = "recent"
                    RelayCatalogAction.Clean -> dialog = "clean"
                }
            },
        )
        val rowContent: @Composable (ServerCandidate, Boolean, Modifier?) -> Unit = rowContent@{ candidate, dragging, handle ->
            val row = visibleIndex.rows[candidate.guid] ?: return@rowContent
            GlassBrowserServerRow(
                candidate = candidate,
                row = row,
                policy = currentPolicy,
                favorite = row.guid in favorites,
                selected = uiState.selectedGuid == row.guid ||
                    (uiState.selectedGuid?.let(index.rows::containsKey) != true && row.guid == rememberedServer),
                connected = runningGuid == row.guid,
                compactDensity = compactDensity,
                dragging = dragging,
                dragHandle = handle,
                palette = palette,
                dark = dark,
                now = now,
                canTest = !busy,
                gestures = gestures,
                measurementKey = measurementKey,
                tcpKey = tcpKey,
                pingRows = pingRows,
                visible = remember(listState, row.guid) {
                    derivedStateOf { listState.layoutInfo.visibleItemsInfo.any { it.key == row.guid } }
                }.value,
                onSelect = {
                    if (uiState.selectedGuid != row.guid) relayHaptic(view)
                    rememberedServer = row.guid
                    onAction(MainAction.SelectServer(row.guid))
                },
                onFavorite = { viewModel.toggleFavoriteServer(row.guid) },
                onPin = { viewModel.updateServerBrowserPolicy { it.togglePin(row.guid) } },
                onTest = { viewModel.testServerDelays(catalogGroup, listOf(row.guid), onlyTcp = pingMethod == PingMethod.Tcp, rejectIfRunning = true) },
                onCountry = { countryTarget = row.guid },
                onNetwork = { networkTarget = row.guid },
                onRename = { renameGuid = row.guid },
                onEdit = { onAction(MainAction.EditServer(row.guid, row.profile)) },
                onMore = { onMore(row.guid, row.profile) },
            )
        }
        val listModifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().weight(1f).clipToBounds()
        val listPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp)
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            val activeCountry = selectedServer?.let { currentPolicy.countries[it.guid] ?: it.countryFromLabel }
            val countryName = activeCountry?.let { code ->
                remember(code, locale) { Locale.Builder().setRegion(code).build().getDisplayCountry(locale) }
            }
            val displayCountry = countryName?.takeUnless { country ->
                hasCountryInTitle(selectedServer?.remarks.orEmpty(), activeCountry, country)
            }
            RelayUpdateBanner(palette, updateViewModel)
            SoftVpnSummary(uiState, selectedServer, palette, onConnectionDetails, displayCountry,
                onLocateServer = if (runningGuid != null && selectedServer?.guid == runningGuid) {
                    { locateActive = true }
                } else null)
            Row(
                Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RelayFilter(R.drawable.ic_relay_star, R.string.browser_favorites, favoritesOnly, palette, Modifier.weight(1f)) {
                    relayHaptic(view)
                    favoritesOnly = !favoritesOnly
                }
                ProfileMode.entries.forEach { mode ->
                    val (label, icon) = when (mode) {
                        ProfileMode.Auto -> R.string.profile_auto to R.drawable.ic_catalog_auto
                        ProfileMode.Wifi -> R.string.profile_wifi to R.drawable.ic_catalog_wifi
                        ProfileMode.Mobile -> R.string.soft_lte to R.drawable.ic_catalog_lte
                    }
                    RelayFilter(icon, label, profileFilter == mode, palette, Modifier.weight(1f)) { if (profileFilter != mode) relayHaptic(view); profileFilter = mode }
                }
                RelayFilter(R.drawable.ic_relay_globe, R.string.glass_home_regions, region != null, palette, Modifier.weight(1f)) {
                    dialog = "region-picker"
                }
            }
            if (noMatch) Text(stringResource(R.string.browser_no_candidate), color = palette.secondary)
        }
        val pullState = key(catalogGroup) { rememberPullToRefreshState() }
        Box(listModifier.pullToRefresh(
            isRefreshing = refreshing,
            state = pullState,
            enabled = refreshEnabled,
            threshold = 72.dp,
            onRefresh = { refreshTarget?.let(viewModel::refreshCatalogSubscription) },
        )) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = listPadding,
                verticalArrangement = Arrangement.spacedBy(if (compactDensity) 2.dp else 4.dp),
            ) {
                if (shown.isEmpty()) {
                    item {
                        BrowserEmpty(palette, when {
                            !catalogReady || currentResults == null -> R.string.browser_loading
                            favoritesOnly && currentPolicy.favorites.isEmpty() -> R.string.browser_no_favorites
                            else -> R.string.browser_empty
                        })
                    }
                } else {
                    items(entries, key = CatalogEntry::key, contentType = { if (it.headingCount > 0) "country" else "profile" }) { entry ->
                        val candidate = entry.candidate
                        if (entry.headingCount > 0) {
                            val country = candidate.country.orEmpty()
                            val expanded = country !in collapsedCountries
                            val name = candidate.countryName.ifBlank { stringResource(R.string.relay_country_unknown) }
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    collapsedCountries = if (expanded) collapsedCountries + country else collapsedCountries - country
                                },
                            ) {
                                val flag = candidate.country?.let(::serverCountryFlag).orEmpty()
                                Text(listOf(flag, name, "· ${entry.headingCount}", if (expanded) "▾" else "▸")
                                    .filter(String::isNotBlank).joinToString(" "), color = palette.foreground)
                            }
                        } else if (canReorder) ReorderableItem(listDrag, key = candidate.guid) { dragging ->
                            rowContent(candidate, dragging, reorderableDragHandle())
                        } else rowContent(candidate, false, null)
                    }
                }
            }
            if (refreshEnabled || refreshing) {
                RelayRefreshIndicator(refreshing, { pullState.distanceFraction }, palette,
                    Modifier.align(Alignment.TopCenter))
            }
        }
        RelayCatalogDock(
            dark = dark, state = uiState, panel = panel, canPing = canPing,
            canReconnect = uiState.activeVpnSession() != null && uiState.connectionTransition == null && pause == null,
            canPause = pause != null || (uiState.activeVpnSession() != null && uiState.connectionTransition == null),
            paused = pause != null,
            subscriptionName = subscriptions.firstOrNull { it.id == catalogGroup }?.remarks?.takeIf(String::isNotBlank),
            onToggle = { relayHaptic(view); onAction(MainAction.ToggleService) },
            onSideAction = { action ->
                when (action) {
                    PanelAction.Subscription -> dialog = "subscriptions"
                    PanelAction.Ping -> runPing()
                    PanelAction.Search -> searchOpen = true
                    PanelAction.Favorites -> { relayHaptic(view); favoritesOnly = !favoritesOnly }
                    PanelAction.Recent -> dialog = "recent"
                    PanelAction.Reconnect -> uiState.activeVpnSession()?.let { reconnectVpn(context, it) }
                    PanelAction.Doctor -> onNavigate(MainDestination.Diagnostics)
                    PanelAction.Pause -> {
                        if (!com.v2ray.ang.core.LauncherManager.resumeVpn(context)) {
                            context.startActivity(android.content.Intent(context, com.v2ray.ang.ui.VpnPauseActivity::class.java))
                        }
                    }
                }
            },
            onPingMethod = { dialog = "ping-method" },
            onNavigate = { section ->
                when (section) {
                    MainSection.Subscriptions -> onNavigate(MainDestination.Subscriptions)
                    MainSection.Settings -> onNavigate(MainDestination.Settings)
                    else -> Unit
                }
            },
        )
    }
    val selectGroup: (String) -> Unit = { id ->
        if (groupId != id) relayHaptic(view)
        groupId = id
        dialog = null
    }
    when (dialog) {
        "recent", "clear-recent" -> {
            val scope = rememberCoroutineScope()
            val recent by produceState<List<ServerRowUiModel>?>(null, uiState.runningServerGuid) {
                val guids = MmkvManager.recentServers()
                value = guids.mapNotNull { viewModel.loadHomeServer(it) }
            }
            if (dialog == "recent") BrowserDialog(R.string.relay_recent_servers, palette, { dialog = null }) {
                if (recent?.isEmpty() == true) Text(stringResource(R.string.relay_recent_empty), color = palette.secondary)
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(recent.orEmpty(), key = { it.guid }) { row ->
                        DropdownMenuItem(text = { Text(row.remarks, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            onClick = { dialog = null; onAction(MainAction.SelectServer(row.guid)) })
                    }
                }
                TextButton(onClick = { dialog = "clear-recent" }, enabled = recent?.isNotEmpty() == true) {
                    Text(stringResource(R.string.relay_recent_clear))
                }
            } else BrowserDialog(R.string.relay_recent_clear, palette, { dialog = "recent" }) {
                TextButton(onClick = {
                    scope.launch {
                        MmkvManager.clearRecentServers()
                        dialog = null
                    }
                }) { Text(stringResource(android.R.string.ok)) }
                TextButton(onClick = { dialog = "recent" }) { Text(stringResource(android.R.string.cancel)) }
            }
        }
        "reveal-active" -> BrowserDialog(R.string.relay_locate_active, palette, { dialog = null }) {
            Text(stringResource(R.string.relay_locate_active_hidden), color = palette.foreground)
            TextButton(onClick = {
                if (runningGuid != null) {
                    val subscription = selectedServer?.takeIf { it.guid == runningGuid }?.profile?.subscriptionId
                    val destination = if (index.rows.containsKey(runningGuid)) catalogGroup
                        else groups.firstOrNull { it.id == subscription }?.id.orEmpty()
                    revealedGroup = destination
                    groupId = destination
                    locateActive = true
                }
                dialog = null
            }) { Text(stringResource(R.string.relay_reveal_active)) }
        }
        "subscriptions" -> RelaySubscriptionPicker(subscriptions, catalogGroup, palette, { dialog = null }, selectGroup)
        "groups" -> BrowserDialog(R.string.browser_groups, palette, { dialog = null }) {
            RelaySubscriptionChoices(groups, catalogGroup, palette, selectGroup)
        }
        "region-picker" -> BrowserDialog(R.string.glass_home_regions, palette, { dialog = null }) {
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(listOf(null) + ServerRegion.entries) { option ->
                    DropdownMenuItem(
                        text = { Text(stringResource(option?.label() ?: R.string.browser_all_regions), color = palette.foreground) },
                        onClick = { if (region != option) relayHaptic(view); region = option; dialog = null },
                    )
                }
            }
        }
        "duplicates" -> {
            val duplicates by produceState<List<List<ServerDuplicateFinder.Match>>?>(null) {
                value = withContext(Dispatchers.IO) { ServerDuplicateFinder.find() }
            }
            BrowserDialog(R.string.relay_find_duplicates, palette, { dialog = null }) {
                val matches = duplicates
                when {
                    matches == null -> Text(stringResource(R.string.browser_loading), color = palette.secondary)
                    matches.isEmpty() -> Text(stringResource(R.string.relay_no_duplicates), color = palette.secondary)
                    else -> LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(matches) { group ->
                            Column {
                                group.forEach { match ->
                                    val subscription = match.subscription ?: stringResource(R.string.relay_server_no_subscription)
                                    Text("${match.name} · $subscription", color = palette.foreground)
                                }
                            }
                        }
                    }
                }
            }
        }
        "clean" -> BrowserDialog(R.string.relay_catalog_maintenance, palette, { dialog = null }) {
            TextButton(onClick = { dialog = "duplicates" }) {
                Text(stringResource(R.string.relay_find_duplicates))
            }
            TextButton(onClick = { dialog = null; viewModel.locateBrowserSelection() }) {
                Text(stringResource(R.string.title_locate_selected_config))
            }
            TextButton(onClick = { dialog = "catalog-diagnostics" }) {
                Text(stringResource(R.string.relay_catalog_diagnostics))
            }
            listOf(MainMoreMenuAction.DeleteDuplicate, MainMoreMenuAction.DeleteInvalid, MainMoreMenuAction.DeleteAll).forEach { action ->
                TextButton(onClick = { dialog = null; onClear(action) }) { Text(stringResource(action.labelRes)) }
            }
        }
        "catalog-diagnostics" -> BrowserDialog(R.string.relay_catalog_diagnostics, palette, { dialog = null }) {
            Text(stringResource(R.string.relay_catalog_diagnostics_help), color = palette.secondary)
            TextButton(onClick = ::captureDiagnostic, enabled = !capturingDiagnostic) {
                Text(stringResource(R.string.relay_catalog_diagnostics_capture))
            }
            TextButton(onClick = { Utils.setClipboard(context, diagnosticReport); dialog = null },
                enabled = diagnosticReport.isNotEmpty() && !capturingDiagnostic) {
                Text(stringResource(R.string.relay_catalog_diagnostics_copy))
            }
        }
        "ping-method" -> BrowserDialog(R.string.relay_ping_method, palette, { dialog = null }) {
            listOf(PingMethod.Real to R.string.relay_ping_real, PingMethod.Tcp to R.string.relay_ping_tcp).forEach { (method, title) ->
                BrowserOption(if (method == PingMethod.Real) R.string.relay_ping_automatic else title, method == pingMethod, true, palette) {
                    viewModel.setPingMethod(method)
                    dialog = null
                }
            }
        }
        "filters" -> BrowserFilterDialog(currentPolicy, policy != null, palette, viewModel::updateServerBrowserPolicy,
            groupCountries = groupCountries,
            onGroupCountries = { enabled ->
                if (MmkvManager.encodeSettings(AppConfig.PREF_RELAY_COUNTRY_GROUPS, enabled)) groupCountries = enabled
            },
            onRegions = { dialog = "regions" }, onClose = { dialog = null })
        "regions" -> BrowserRegionDialog(currentPolicy, policy != null, palette, locale, viewModel::updateServerBrowserPolicy) {
            dialog = "filters"
        }
    }
    renameGuid?.let { guid ->
        val row = index.rows[guid]
        if (row != null) {
            var name by rememberSaveable(guid) {
                mutableStateOf(index.candidates.firstOrNull { it.guid == guid }?.name ?: row.remarks)
            }
            fun saveAlias(value: String?) {
                aliasScope.launch {
                    if (withContext(Dispatchers.IO) { MmkvManager.setServerAlias(guid, value) }) {
                        aliasesRevision++
                        renameGuid = null
                    }
                }
            }
            BrowserDialog(R.string.relay_rename_server, palette, { renameGuid = null }) {
                OutlinedTextField(name, { name = it.take(100) }, singleLine = true,
                    label = { Text(stringResource(R.string.relay_rename_server)) })
                TextButton(onClick = { saveAlias(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.glass_home_save)) }
                TextButton(onClick = { saveAlias(null) }) { Text(stringResource(R.string.relay_restore_server_name)) }
            }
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
private fun RelayFilter(icon: Int, label: Int, active: Boolean, palette: GlassPalette, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).glassSurface(palette, GlassCardShape)
            .background(palette.accent.copy(alpha = if (active) 0.18f else 0f))
            .selectable(selected = active, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(21.dp),
            tint = if (active) palette.accent else palette.secondary)
    }
}

@Composable
private fun RelaySubscriptionPicker(
    groups: List<com.v2ray.ang.dto.GroupMapItem>, selected: String, palette: GlassPalette,
    onClose: () -> Unit, onSelected: (String) -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0.32f) }
        Box(Modifier.fillMaxSize().navigationBarsPadding(), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.matchParentSize().clickable(onClick = onClose))
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(12.dp)
                .glassSurface(palette.copy(surfaceTop = palette.surfaceTop.copy(alpha = 0.96f)), GlassCardShape).padding(8.dp)) {
                Text(stringResource(R.string.glass_subscriptions), Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    color = palette.foreground, style = MaterialTheme.typography.titleMedium)
                RelaySubscriptionChoices(groups, selected, palette, onSelected)
            }
        }
    }
}

@Composable
private fun RelaySubscriptionChoices(
    groups: List<com.v2ray.ang.dto.GroupMapItem>, selected: String, palette: GlassPalette, onSelected: (String) -> Unit,
) {
    val entries = listOf("" to stringResource(R.string.relay_all_subscriptions)) + groups.map { it.id to it.remarks }
    LazyColumn(Modifier.heightIn(max = 320.dp)) {
        items(entries, key = { it.first }) { (id, label) ->
            DropdownMenuItem(
                text = { Text(label, color = if (id == selected) palette.accent else palette.foreground) },
                leadingIcon = groups.firstOrNull { it.id == id }?.catalogColor?.let { index ->
                    { Icon(painterResource(R.drawable.ic_subscriptions_24dp), null,
                        tint = subscriptionMarkerColor(index, com.v2ray.ang.ui.mobile.compose.LocalDarkTheme.current) ?: palette.accent) }
                },
                trailingIcon = if (id == selected) {
                    { Icon(painterResource(R.drawable.ic_action_done), null, tint = palette.accent) }
                } else null,
                modifier = Modifier.semantics { this.selected = id == selected },
                onClick = { onSelected(id) },
            )
        }
    }
}

@Composable
private fun ServerPingSpinner(color: Color) {
    val transition = rememberInfiniteTransition(label = "server ping")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1050, easing = LinearEasing)),
        label = "server ping rotation",
    )
    Canvas(Modifier.size(13.dp).progressSemantics()) {
        val stroke = 1.5.dp.toPx()
        drawArc(color, startAngle = angle - 90f, sweepAngle = 105f, useCenter = false,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(size.width - stroke, size.height - stroke),
            style = Stroke(width = stroke, cap = StrokeCap.Round))
    }
}

@Composable
private fun GlassBrowserServerRow(
    candidate: ServerCandidate,
    row: ServerRowUiModel,
    policy: ServerBrowserPolicy,
    favorite: Boolean,
    selected: Boolean,
    connected: Boolean,
    compactDensity: Boolean,
    dragging: Boolean,
    dragHandle: Modifier?,
    palette: GlassPalette,
    dark: Boolean,
    now: Long,
    canTest: Boolean,
    gestures: Boolean,
    measurementKey: String,
    tcpKey: String,
    pingRows: androidx.compose.runtime.State<com.v2ray.ang.vm.PingRows>,
    visible: Boolean,
    onSelect: () -> Unit,
    onFavorite: () -> Unit,
    onPin: () -> Unit,
    onTest: () -> Unit,
    onCountry: () -> Unit,
    onNetwork: () -> Unit,
    onRename: () -> Unit,
    onEdit: () -> Unit,
    onMore: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var pingDetails by remember { mutableStateOf(false) }
    val pinned = row.guid in policy.pinned
    val country = candidate.country
    val flag = country?.let(::serverCountryFlag)
    val rowSurface = remember(palette, selected, dragging, connected) {
        val tint = if (selected || dragging) 0.85f else 0.25f
        val base = palette.surfaceTop
        val bottom = lerp(base, palette.surfaceBottom, tint)
        Brush.verticalGradient(if (connected) listOf(lerp(base, palette.connected, 0.08f),
            lerp(bottom, palette.connected, 0.10f)) else listOf(base, bottom))
    }
    val ping = remember(row.guid, pingRows) {
        derivedStateOf {
            val state = pingRows.value
            Triple(row.guid in state.waiting, row.guid in state.active, state.results[row.guid])
        }
    }.value
    val displayKey = if (measurementKey != tcpKey && row.profile.supportsTcpPing() &&
        row.pingMeasurements[measurementKey] == null && ping.third?.measurementKey != measurementKey &&
        (row.pingMeasurements[tcpKey] != null || ping.third?.measurementKey == tcpKey)) tcpKey else measurementKey
    val tcp = displayKey == tcpKey
    val unsupported = tcp && !row.profile.supportsTcpPing()
    val previous = row.pingMeasurements[displayKey]
    val update = ping.third?.takeIf { it.measurementKey == displayKey && it.measuredAt >= (previous?.measuredAt ?: 0) }
    val sample = update?.takeIf { it.delayMillis > 0 && !it.unverified }?.let {
        PingMeasurement(it.delayMillis, it.measuredAt)
    } ?: previous
    val legacyDelay = row.testDelayMillis.takeIf { !tcp && row.pingMeasurements.isEmpty() } ?: 0
    val status = catalogPingStatus(sample, maxOf(now, update?.measuredAt ?: 0, sample?.measuredAt ?: 0),
        legacyDelay, unsupported || update?.unverified == true)
    val lastSuccess = sample?.let { it.lastValidDelay ?: it.delayMillis.takeIf { delay -> delay > 0 } }
        ?: legacyDelay.takeIf { it > 0 }
    val measured = when (status) {
        CatalogPingStatus.Success, CatalogPingStatus.Stale -> lastSuccess?.let {
            stringResource(if (tcp) R.string.relay_ping_tcp_value else R.string.server_test_delay_value, it)
        } ?: "—"
        CatalogPingStatus.Unavailable -> stringResource(R.string.relay_ping_failed_short)
        CatalogPingStatus.Unmeasured -> "—"
        CatalogPingStatus.Unverified -> "?"
    }
    val statusLabel = stringResource(when (status) {
        CatalogPingStatus.Success -> R.string.relay_ping_verified
        CatalogPingStatus.Unavailable -> R.string.relay_ping_failed
        CatalogPingStatus.Stale -> R.string.relay_ping_stale
        CatalogPingStatus.Unmeasured -> R.string.browser_unmeasured
        CatalogPingStatus.Unverified -> R.string.relay_ping_unverified
    })
    val delayColor = when (status) {
        CatalogPingStatus.Success -> if (dark) Color(0xFFA0D7A7) else Color(0xFF32613D)
        CatalogPingStatus.Unavailable -> MaterialTheme.colorScheme.error
        CatalogPingStatus.Stale -> if (dark) Color(0xFFD8C186) else Color(0xFF715923)
        else -> if (dark) palette.secondary else Color(0xFF535862)
    }
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(update?.measuredAt, ping.second) {
        if (visible && !ping.second && update != null) {
            alpha.snapTo(0f)
            alpha.animateTo(1f, tween(180))
        } else alpha.snapTo(1f)
    }
    val excluded = candidate.region?.let(policy.excludedRegions::contains) == true ||
        country?.let(policy.excludedCountries::contains) == true
    Box {
        RelayRowSwipe(gestures && !dragging, canTest, palette, onFavorite, onTest, R.drawable.ic_relay_star, R.drawable.ic_relay_ping) {
        val connectionLabel = if (connected) stringResource(R.string.relay_vpn_connected_notice) else null
        Row(
            Modifier.fillMaxWidth().clip(GlassCardShape).background(rowSurface)
                .then(if (connected) Modifier
                    .border(1.dp, palette.connected.copy(alpha = 0.65f), GlassCardShape)
                    .drawWithContent {
                        drawContent()
                        val inset = 11.dp.toPx()
                        val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) inset else size.width - inset
                        drawCircle(palette.connected, radius = 2.5.dp.toPx(), center = Offset(x, inset))
                    } else Modifier)
                .semantics {
                    this.selected = selected
                    if (connectionLabel != null) stateDescription = connectionLabel
                }
                .combinedClickable(onLongClickLabel = stringResource(R.string.acc_more),
                    onLongClick = { expanded = true }, onClick = onSelect)
                .heightIn(min = catalogRowHeight(compactDensity, policy.compact).dp)
                .padding(start = if (compactDensity) 5.dp else 7.dp, end = 2.dp,
                    top = catalogRowVerticalPadding(compactDensity).dp, bottom = catalogRowVerticalPadding(compactDensity).dp),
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
                Text(candidate.name.takeIf { it != row.remarks } ?: title, color = palette.foreground, fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (policy.compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                val includesCountry = remember(title, country, candidate.countryName) {
                    hasCountryInTitle(title, country, candidate.countryName)
                }
                val details = listOf(candidate.countryName.takeUnless { includesCountry }.orEmpty(), row.typeDescription)
                    .filter(String::isNotBlank).joinToString(" · ")
                Text(details, color = palette.secondary, style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!policy.compact && row.statistics.isNotBlank()) {
                    Text(row.statistics, color = palette.secondary, style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Box(Modifier.width(76.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.3f))
                    .heightIn(min = 40.dp).clickable { pingDetails = true }
                    .semantics { stateDescription = statusLabel },
                    contentAlignment = Alignment.CenterEnd) {
                    if (ping.second && visible) {
                        ServerPingSpinner(palette.accent)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.alpha(alpha.value)) {
                            if (status == CatalogPingStatus.Stale) {
                                Icon(painterResource(R.drawable.ic_relay_clock), null, Modifier.size(11.dp), tint = delayColor)
                            }
                            Text(measured, color = delayColor, style = MaterialTheme.typography.labelSmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (policy.sortByReliability) {
                    Text(candidate.score?.let { stringResource(R.string.relay_score_value, it) } ?: "—",
                        color = palette.secondary, style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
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
                modifier = Modifier.size(48.dp).semantics { contentDescription = favoriteLabel },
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
        }
        if (pingDetails) BrowserDialog(R.string.relay_ping_method, palette, { pingDetails = false }) {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(statusLabel, color = delayColor, style = MaterialTheme.typography.titleSmall)
                val actualNetwork = when {
                    update?.unverified == true || unsupported || sample == null -> R.string.relay_ping_unknown
                    displayKey.startsWith("Wifi:") -> R.string.profile_wifi
                    displayKey.startsWith("Mobile:") -> R.string.soft_lte
                    else -> R.string.relay_ping_unknown
                }
                val method = stringResource(if (tcp) R.string.relay_ping_tcp else R.string.relay_ping_proxy)
                val network = stringResource(actualNetwork)
                val date = sample?.measuredAt?.let { DateFormat.getDateTimeInstance().format(Date(it)) }
                    ?: stringResource(R.string.relay_ping_unknown)
                Text("$method · $network", color = palette.foreground)
                Text(stringResource(R.string.relay_ping_measured_at, date), color = palette.secondary)
                val last = lastSuccess?.let { stringResource(R.string.server_test_delay_value, it) }
                    ?: stringResource(R.string.relay_ping_unknown)
                Text(stringResource(R.string.relay_ping_last_success, last), color = palette.secondary)
                val reason = when {
                    unsupported -> stringResource(R.string.relay_ping_tcp_unsupported)
                    update?.unverified == true -> stringResource(when (update.verificationIssue) {
                        PingVerificationIssue.ProfileMissing -> R.string.relay_ping_issue_profile
                        PingVerificationIssue.NoPhysicalNetwork -> R.string.relay_ping_issue_network
                        PingVerificationIssue.ProxyRouteNotConfirmed -> R.string.relay_ping_issue_route
                        PingVerificationIssue.TcpUnsupported -> R.string.relay_ping_tcp_unsupported
                        PingVerificationIssue.TargetUnavailable -> R.string.relay_ping_issue_target
                        PingVerificationIssue.ProbeConfigUnavailable -> R.string.relay_ping_issue_config
                        PingVerificationIssue.NetworkChanged -> R.string.relay_ping_issue_changed
                        PingVerificationIssue.NoUsableResult, null -> R.string.relay_ping_route_unverified
                    })
                    else -> when (sample?.failure) {
                        com.v2ray.ang.dto.PingFailure.Dns -> "DNS"
                        com.v2ray.ang.dto.PingFailure.Tcp -> "TCP"
                        com.v2ray.ang.dto.PingFailure.Tls -> "TLS"
                        com.v2ray.ang.dto.PingFailure.Http -> "HTTP"
                        com.v2ray.ang.dto.PingFailure.Timeout -> stringResource(R.string.relay_ping_failure_timeout)
                        com.v2ray.ang.dto.PingFailure.Unverified -> stringResource(R.string.relay_ping_route_unverified)
                        null -> null
                    }
                }
                if (reason != null) Text(reason, color = palette.secondary)
                if (tcp) Text(stringResource(R.string.relay_ping_tcp_endpoint), color = palette.secondary)
            }
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }, shape = GlassCardShape,
            containerColor = palette.surfaceTop, shadowElevation = 3.dp) {
            Text(candidate.score?.let { stringResource(R.string.relay_score_value, it) }
                ?: stringResource(R.string.relay_score_insufficient),
                Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                color = palette.secondary, style = MaterialTheme.typography.labelSmall)
            val options = listOf(
                (if (pinned) R.string.browser_unpin else R.string.browser_pin) to onPin,
                R.string.browser_ping_one to onTest,
                R.string.browser_country to onCountry,
                R.string.catalog_network to onNetwork,
                R.string.relay_rename_server to onRename,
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

private fun hasCountryInTitle(title: String, country: String?, localized: String): Boolean {
    if (country == null || localized.isBlank()) return false
    val english = Locale.Builder().setRegion(country).build().getDisplayCountry(Locale.ENGLISH)
    return title.contains(localized, ignoreCase = true) ||
        (english.isNotBlank() && title.contains(english, ignoreCase = true))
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
    groupCountries: Boolean,
    onGroupCountries: (Boolean) -> Unit,
    onRegions: () -> Unit,
    onClose: () -> Unit,
) {
    BrowserDialog(R.string.browser_filters, palette, onClose) {
        BrowserOption(R.string.relay_country_groups, groupCountries, true, palette, onGroupCountries)
        BrowserOption(R.string.browser_sort_ping, policy.sortByDelay, ready, palette) { checked ->
            onChange { it.copy(sortByDelay = checked, sortByReliability = if (checked) false else it.sortByReliability) }
        }
        BrowserOption(R.string.relay_score_sort, policy.sortByReliability, ready, palette) { checked ->
            onChange { it.copy(sortByReliability = checked, sortByDelay = if (checked) false else it.sortByDelay) }
        }
        BrowserOption(R.string.browser_hide_unavailable, policy.hideUnavailable, ready, palette) { checked ->
            onChange { it.copy(hideUnavailable = checked) }
        }
        BrowserOption(R.string.relay_manual_favorites, policy.manualFavorites, ready, palette) { checked ->
            onChange { it.copy(manualFavorites = checked) }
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
