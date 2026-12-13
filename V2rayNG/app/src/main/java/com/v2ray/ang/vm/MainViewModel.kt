package com.v2ray.ang.vm

import java.util.UUID
import com.v2ray.ang.dto.DoctorServiceRequest
import com.v2ray.ang.dto.DoctorProbe
import com.v2ray.ang.dto.DoctorRequest
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.VpnSession
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.LocateTarget
import com.v2ray.ang.dto.ProxyTrafficSample
import com.v2ray.ang.dto.RealPingResult
import com.v2ray.ang.dto.SubscriptionUpdateResult
import com.v2ray.ang.dto.TestServiceMessage
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServerAffiliationInfo
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.extension.delay
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.matchesPattern
import com.v2ray.ang.extension.serializable
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.subscriptionDisplayName
import com.v2ray.ang.handler.AppNotificationManager
import com.v2ray.ang.handler.AppNotificationType
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SubscriptionUpdater
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.ui.mobile.main.ConnectionTransition
import com.v2ray.ang.ui.mobile.main.HomeTraffic
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.SmartProbe
import com.v2ray.ang.ui.mobile.main.MainServiceEvent
import com.v2ray.ang.ui.mobile.main.MainStatus
import com.v2ray.ang.ui.mobile.main.MainTestRequests
import com.v2ray.ang.ui.mobile.main.MainUiState
import com.v2ray.ang.ui.mobile.main.ServerBrowserPolicy
import com.v2ray.ang.ui.mobile.main.component.ServerGroupUiState
import com.v2ray.ang.ui.mobile.main.component.ServerRowUiModel
import com.v2ray.ang.ui.mobile.main.component.buildServerRowUiModel
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.PatternSyntaxException

internal fun locateProfileGroupId(subscriptionId: String, groups: List<GroupMapItem>): String? {
    // A blank ID in an imported profile means Default; a blank UI group ID means All.
    val groupId = subscriptionId.ifEmpty { AppConfig.DEFAULT_SUBSCRIPTION_ID }
    return groupId.takeIf { id -> groups.any { it.id == id } }
}

class MainViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle,
    private val dockOnly: Boolean = false,
) : BaseViewModel(application) {

    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
    private val preloadDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    // Probe results are finite and must remain lossless until the ViewModel coalesces them.
    private var doctorReply: Pair<String, CompletableDeferred<DoctorProbe?>>? = null
    private var smartHealthReply: Pair<String, CompletableDeferred<SmartProbe?>>? = null
    private var bulkHadMeasurement = false
    private var lastConnectionCheckFeedback: String? = null
    private val _pingRows = MutableStateFlow(PingRows())
    internal val pingRows = _pingRows.asStateFlow()
    private val mainServiceEventChannel = Channel<MainServiceEvent>(Channel.UNLIMITED)
    private val _vpnPause = MutableStateFlow(com.v2ray.ang.service.VpnPause.current())
    internal val vpnPause = _vpnPause.asStateFlow()
    private val _vpnStopDeadline = MutableStateFlow<Long?>(null)
    internal val vpnStopDeadline = _vpnStopDeadline.asStateFlow()
    private val _vpnResumes = MutableStateFlow(0)
    internal val vpnResumes = _vpnResumes.asStateFlow()

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val safeIntent = intent ?: return
            val requestId = safeIntent.getStringExtra(MessageHelper.EXTRA_REQUEST_ID).orEmpty()
            val event = when (safeIntent.getIntExtra("key", 0)) {
                AppConfig.MSG_SMART_CONNECT_STATE -> {
                    val update = androidx.core.content.IntentCompat.getSerializableExtra(
                        safeIntent, "content", SmartStatusUpdate::class.java,
                    )
                    val phase = update?.phase
                    SmartConnectStatus.set(com.v2ray.ang.ui.mobile.main.SmartPhase.entries.firstOrNull { it.name == phase }, update)
                    SmartJournal.refresh()
                    null
                }

                AppConfig.MSG_VPN_PAUSE_CHANGED -> {
                    _vpnPause.value = com.v2ray.ang.service.VpnPause.current()
                    if (safeIntent.getBooleanExtra("content", false)) _vpnResumes.update { it + 1 }
                    null
                }
                AppConfig.MSG_VPN_STOP_TIMER_STATE -> {
                    _vpnStopDeadline.value = safeIntent.getLongExtra("content", 0L).takeIf { it > 0L }
                    null
                }
                AppConfig.MSG_STATE_RUNNING -> MainServiceEvent.StateRunning(safeIntent.serializable<VpnSession>("content"))
                AppConfig.MSG_STATE_NOT_RUNNING -> MainServiceEvent.StateNotRunning
                AppConfig.MSG_STATE_START_SUCCESS -> MainServiceEvent.StateStartSuccess(safeIntent.serializable<VpnSession>("content"))
                AppConfig.MSG_STATE_START_FAILURE -> MainServiceEvent.StateStartFailure(
                    safeIntent.getStringExtra("content")
                )

                AppConfig.MSG_STATE_STOP_SUCCESS -> MainServiceEvent.StateStopSuccess
                AppConfig.MSG_PROFILE_MANUAL_STOP -> MainServiceEvent.ProfileManualStop
                AppConfig.MSG_DOCTOR_RESULT ->
                    safeIntent.serializable<DoctorProbe>("content")?.let { MainServiceEvent.Doctor(requestId, it) }
                AppConfig.MSG_SMART_HEALTH_RESULT ->
                    MainServiceEvent.SmartHealth(requestId, when (safeIntent.getStringExtra("content")) {
                        "ok" -> SmartProbe.Healthy
                        "dns" -> SmartProbe.Dns
                        "server" -> SmartProbe.Server
                        "request" -> SmartProbe.Request
                        else -> null
                    })
                AppConfig.MSG_PROXY_TRAFFIC_SAMPLE -> safeIntent
                    .serializable<ProxyTrafficSample>("content")
                    ?.let { MainServiceEvent.ProxyTraffic(it) }

                AppConfig.MSG_MEASURE_DELAY_RESULT -> safeIntent
                    .serializable<ConnectionTestResult>("content")
                    ?.let { MainServiceEvent.MeasureDelayResult(it, requestId) }

                AppConfig.MSG_MEASURE_DELAY_CANCEL -> MainServiceEvent.MeasureDelayCancelled(requestId)

                AppConfig.MSG_MEASURE_CONFIG_ROW -> safeIntent
                    .serializable<com.v2ray.ang.dto.RealPingEvent.Row>("content")
                    ?.let { MainServiceEvent.MeasureConfigRow(it, requestId) }
                AppConfig.MSG_MEASURE_CONFIG_SUCCESS -> safeIntent
                    .serializable<RealPingResult>("content")
                    ?.let { MainServiceEvent.MeasureConfigSuccess(it, requestId) }

                AppConfig.MSG_MEASURE_CONFIG_NOTIFY -> MainServiceEvent.MeasureConfigNotify(
                    safeIntent.getStringExtra("content").orEmpty(), requestId
                )

                AppConfig.MSG_MEASURE_CONFIG_FINISH -> MainServiceEvent.MeasureConfigFinish(
                    requestId
                )

                AppConfig.MSG_MEASURE_CONFIG_CANCEL -> MainServiceEvent.MeasureConfigCancelled(requestId)

                else -> null
            }
            event?.let { mainServiceEventChannel.trySend(it) }
        }
    }

    private fun registerServiceReceiver() {
        runCatching {
            ContextCompat.registerReceiver(
                app,
                serviceReceiver,
                IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY),
                Utils.receiverFlags()
            )
            MessageHelper.sendMsg2Service(app, AppConfig.MSG_REGISTER_CLIENT, "")
        }.onFailure {
            LogUtil.e(AppConfig.TAG, "Failed to register main service receiver", it)
        }
    }

    private fun unregisterServiceReceiver() {
        runCatching {
            MessageHelper.sendMsg2Service(app, AppConfig.MSG_UNREGISTER_CLIENT, "")
        }.onFailure {
            LogUtil.e(AppConfig.TAG, "Failed to unregister service client", it)
        }
        runCatching {
            app.unregisterReceiver(serviceReceiver)
        }.onFailure {
            LogUtil.e(AppConfig.TAG, "Failed to unregister main service receiver", it)
        }
        mainServiceEventChannel.close()
    }

    // ---------- UI state ----------
    private val homePreferenceMutex = Mutex()
    private val _serverBrowserPolicy = MutableStateFlow<ServerBrowserPolicy?>(null)
    internal val serverBrowserPolicy = _serverBrowserPolicy.asStateFlow()

    private val _homeTraffic = MutableStateFlow<HomeTraffic?>(null)
    internal val homeTraffic = _homeTraffic.asStateFlow()

    private val _uiState = MutableStateFlow(
        MainUiState(
            selectedGroupId = getSelectedSubscriptionId(),
            selectedGuid = getSelectServer(),
            speedEnabled = MmkvManager.decodeSettingsBool(AppConfig.PREF_SPEED_ENABLED),
            confirmRemove = getConfirmRemove(),
            doubleColumnDisplay = getDoubleColumnDisplay(),
            searchQuery = savedStateHandle[SEARCH_QUERY_KEY] ?: ""
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    // ---------- Keyword filtering ----------
    private var filterJob: Job? = null

    // ---------- Groups & cache ----------
    private val cacheMutex = Mutex()
    private val groupDataCache = mutableMapOf<String, List<ServersCache>>()
    private val groupUiFlows = ConcurrentHashMap<String, MutableStateFlow<ServerGroupUiState>>()
    private val groupServerFlows = ConcurrentHashMap<String, StateFlow<List<ServersCache>>>()
    private val groupLoadMutexes = ConcurrentHashMap<String, Mutex>()
    private val serverOrderPersistenceJobs = mutableMapOf<String, Job>()

    private var setupGroupJob: Job? = null
    private var preloadJob: Job? = null
    private var selectedGroupLoadJob: Job? = null
    private var reloadJob: Job? = null

    private val testRequests = MainTestRequests()
    private var bulkTestJob: Job? = null
    private var connectionTransitionTimeout: Job? = null

    private val initialPageReady = CompletableDeferred<Unit>()

    internal suspend fun awaitInitialProfilePage() = initialPageReady.await()

    // ---------- Service events ----------
    init {
        if (!dockOnly) viewModelScope.launch(ioDispatcher) {
            homePreferenceMutex.withLock {
                _serverBrowserPolicy.value = ServerBrowserPolicy.decode(
                    MmkvManager.decodeSettingsString(AppConfig.PREF_SERVER_BROWSER),
                    MmkvManager.decodeSettingsStringSet(AppConfig.PREF_FAVORITE_SERVERS).orEmpty(),
                )
            }
        }
        registerServiceReceiver()
        collectServiceEvents()
        if (!dockOnly) setupGroupTab()
    }

    private fun collectServiceEvents() {
        viewModelScope.launch {
            mainServiceEventChannel.receiveAsFlow().collect { event ->
                handleServiceEvent(event)
            }
        }
    }

    private suspend fun handleServiceEvent(event: MainServiceEvent) {
        when (event) {
            is MainServiceEvent.StateRunning -> updateRunningState(true, clearTestingText = false, session = event.session)
            MainServiceEvent.StateNotRunning -> updateRunningState(false, clearTestingText = false)
            is MainServiceEvent.StateStartSuccess -> {
                if (!dockOnly) {
                    val text = if (SettingsManager.isVpnMode() && !SettingsManager.isRootMode())
                        R.string.relay_vpn_tunnel_running else R.string.toast_services_success
                    toastSuccess(text)
                }
                if (event.session == null) readRunningProfile()
                updateRunningState(true, session = event.session)
            }

            is MainServiceEvent.StateStartFailure -> {
                if (!dockOnly) AppNotificationManager.show(
                    event.message?.takeUnless(String::isBlank) ?: getString(R.string.toast_services_failure),
                    AppNotificationType.ERROR, haptic = true,
                )
                readRunningProfile()
                updateRunningState(false, failed = true)
            }

            MainServiceEvent.StateStopSuccess -> updateRunningState(false)
            is MainServiceEvent.Doctor -> {
                doctorReply?.takeIf { it.first == event.id }?.second?.complete(event.probe)
            }
            is MainServiceEvent.SmartHealth -> {
                smartHealthReply?.takeIf { it.first == event.id }?.second?.complete(event.probe)
            }
            MainServiceEvent.ProfileManualStop -> {
                connectionTransitionTimeout?.cancel()
                _uiState.update { it.copy(profileManualStop = it.profileManualStop + 1, connectionTransition = null) }
            }
            is MainServiceEvent.ProxyTraffic -> {
                if (!uiState.value.isRunning || !uiState.value.speedEnabled) return
                val sample = event.sample
                _homeTraffic.update { previous ->
                    val history = previous?.takeIf { it.sample.sessionId == sample.sessionId }?.recentRates.orEmpty()
                    val rate = sample.downloadBytesPerSecond + sample.uploadBytesPerSecond
                    HomeTraffic(sample, history.takeLast(15) + rate)
                }
            }

            is MainServiceEvent.MeasureDelayResult -> {
                if (!uiState.value.isRunning || !testRequests.acceptCurrentResult(event.requestId)) return
                if (event.result.delayMillis >= 0 && lastConnectionCheckFeedback != event.requestId) {
                    lastConnectionCheckFeedback = event.requestId
                    showCheckCompleted()
                }
                _uiState.update {
                    it.copy(
                        isTesting = testRequests.isTesting,
                        status = MainStatus.ConnectionTest(event.result),
                        connectionTest = event.result,
                    )
                }
            }

            is MainServiceEvent.MeasureConfigRow -> if (event.requestId == testRequests.bulk?.id) {
                _pingRows.update { it.move(event.row.guid, event.row.active) }
            }
            is MainServiceEvent.MeasureConfigSuccess -> if (event.requestId == testRequests.bulk?.id) {
                if (event.result.delayMillis > 0) bulkHadMeasurement = true
                _pingRows.update { it.copy(results = it.results + (event.result.guid to event.result)) }
            }

            is MainServiceEvent.MeasureConfigNotify -> {
                if (event.requestId == testRequests.bulk?.id) {
                    _uiState.update { it.copy(status = MainStatus.TestProgress(event.progress), bulkPingProgress = event.progress) }
                }
            }

            is MainServiceEvent.MeasureConfigFinish -> onTestsFinished(event.requestId)

            is MainServiceEvent.MeasureDelayCancelled -> {
                if (testRequests.completeCurrent(event.requestId)) resetTestStatus()
            }

            is MainServiceEvent.MeasureConfigCancelled -> {
                if (testRequests.completeBulk(event.requestId) != null) {
                    resetTestStatus()
                }
            }
        }
    }

    internal fun formatStatus(status: MainStatus): String = when (status) {
        MainStatus.Disconnected -> getString(R.string.connection_not_connected)
        MainStatus.Connected -> getString(R.string.connection_connected)
        MainStatus.Testing -> getString(R.string.connection_test_testing)
        is MainStatus.TestProgress -> getString(
            R.string.connection_running_task_left,
            status.progress
        )

        is MainStatus.ConnectionTest -> formatConnectionTestResult(status.result)
    }

    private fun formatConnectionTestResult(result: ConnectionTestResult): String {
        val status = if (result.delayMillis >= 0) {
            val delay = getString(R.string.server_test_delay_value, result.delayMillis)
            getString(R.string.connection_test_available, delay)
        } else {
            val detail = result.errorMessage.ifBlank {
                getString(R.string.connection_test_empty_message)
            }
            getString(R.string.connection_test_error, detail)
        }

        if (result.delayMillis < 0 || (result.country == null && result.ipAddress == null)) {
            return status
        }

        val unknown = getString(R.string.value_unknown)
        return "$status\n(${result.country ?: unknown}) ${result.ipAddress ?: unknown}"
    }

    // ---------- Public state accessors ----------
    fun serversForGroup(groupId: String): StateFlow<List<ServersCache>> =
        groupServerFlows.computeIfAbsent(groupId) {
            val groupState = mutableServerGroupState(groupId)
            groupState
                .map { it.servers }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
                    initialValue = groupState.value.servers,
                )
        }

    internal suspend fun loadHomeServer(guid: String): ServerRowUiModel? = withContext(ioDispatcher) {
        decodeServerConfig(guid)?.let { profile -> buildServersCache(listOf(guid to profile)).single() }?.let { server ->
            buildServerRowUiModel(server, subscriptionRemarks = "")
        }
    }

    internal suspend fun loadDockServer(guid: String): ServerRowUiModel? = withContext(ioDispatcher) {
        val row = loadHomeServer(guid) ?: return@withContext null
        val policy = ServerBrowserPolicy.decode(MmkvManager.decodeSettingsString(AppConfig.PREF_SERVER_BROWSER))
        row.copy(countryFromLabel = policy.countries[guid] ?: row.countryFromLabel)
    }

    internal fun toggleFavoriteServer(guid: String) =
        updateServerBrowserPolicy { it.toggleFavorite(guid) }

    internal fun updateServerBrowserPolicy(change: (ServerBrowserPolicy) -> ServerBrowserPolicy) {
        viewModelScope.launch {
            val saved = withContext(ioDispatcher) {
                homePreferenceMutex.withLock {
                    val current = _serverBrowserPolicy.value ?: return@withLock false
                    val updated = change(current)
                    if (updated == current) return@withLock true
                    val persisted = MmkvManager.encodeSettings(AppConfig.PREF_SERVER_BROWSER, updated.encode())
                    if (persisted) _serverBrowserPolicy.value = updated
                    persisted
                }
            }
            if (!saved) {
                LogUtil.w(AppConfig.TAG, "Failed to update server browser preferences")
                toastError(R.string.glass_home_save_error)
            }
        }
    }

    @Volatile
    private var relayCatalogGroup: String? = null

    internal suspend fun availableBrowserGroup(groupId: String): String = withContext(ioDispatcher) {
        groupId.takeIf { it.isNotEmpty() && MmkvManager.decodeSubscription(it) != null }.orEmpty()
    }

    internal suspend fun loadBrowserCatalog(groupId: String = "") = withContext(ioDispatcher) {
        try {
            relayCatalogGroup = groupId
            setSelectedSubscriptionId(groupId)
            _uiState.update { it.copy(selectedGroupId = groupId) }
            updateGroupUi(groupId, loadGroup(groupId))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to load server browser catalog", error)
            toastError(R.string.toast_failure)
        }
    }

    internal fun serverGroupState(groupId: String): StateFlow<ServerGroupUiState> =
        mutableServerGroupState(groupId).asStateFlow()

    private fun mutableServerGroupState(groupId: String): MutableStateFlow<ServerGroupUiState> =
        groupUiFlows.computeIfAbsent(groupId) { MutableStateFlow(ServerGroupUiState()) }

    private fun currentServers(): List<ServersCache> =
        mutableServerGroupState(uiState.value.selectedGroupId).value.servers

    // ---------- Action handler ----------
    fun onAction(action: MainAction) {
        when (action) {
            MainAction.Initialize -> initialize()
            MainAction.RefreshGroups -> setupGroupTab(forceRefresh = true)
            MainAction.TestAllServers -> testAllRealPing(true)
            MainAction.TestRealAllServers -> testAllRealPing()
            MainAction.CancelTesting -> cancelAllPing()
            MainAction.RemoveAllServers -> removeAllServerAsync()
            MainAction.RemoveDuplicateServers -> removeDuplicateServerAsync()
            MainAction.RemoveInvalidServers -> removeInvalidServerAsync()
            MainAction.SortByTestResults -> sortByTestResultsAsync()
            MainAction.UpdateSubscriptions -> importConfigViaSub(uiState.value.selectedGroupId)
            is MainAction.UpdateGroupSubscription -> importConfigViaSub(action.groupId)
            MainAction.ExportAll -> exportAllAsync()
            is MainAction.SelectGroup -> subscriptionIdChanged(action.groupId)
            is MainAction.SelectServer -> updateSelectedGuid(action.guid)
            is MainAction.RemoveServer -> removeServerAndRefresh(action.guid)
            is MainAction.Search -> filterConfig(action.query)
            is MainAction.ImportBatchConfig -> importBatchConfig(action.configText)
            MainAction.ImportClipboard -> importClipboardAsync()
            is MainAction.ShareClipboard -> {
                AngConfigManager.share2Clipboard(app, action.guid)
            }

            is MainAction.ShareFullContent -> shareFullContentAsync(action.guid)
            is MainAction.LocateHandled -> consumeLocateTarget(action.target)
            is MainAction.MoveServer -> moveServer(action)
            is MainAction.ShareQRCode -> {
                val bitmap = share2QRCode(action.guid)
                _uiState.update { it.copy(shareQRCodeBitmap = bitmap) }
            }

            MainAction.DismissQRCodeDialog -> {
                _uiState.update { it.copy(shareQRCodeBitmap = null) }
            }

            MainAction.Exit,
            MainAction.ToggleService,
            MainAction.TestCurrentServer,
            MainAction.ImportQRcode,
            MainAction.ImportConfigLocal,
            is MainAction.ImportManually,
            MainAction.RestartService,
            MainAction.LocateSelectedServer,
            is MainAction.EditServer -> {
                // Handled by Activity via its onAction lambda
            }
        }
    }

    // ---------- Initialization ----------
    fun initialize() {
        viewModelScope.launch(preloadDispatcher) {
            try {
                initialPageReady.await()
                delay(32)
                initAssets()
                syncSubscriptions()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Main background initialization failed", error)
            }
        }
    }

    private val _pingMethod = MutableStateFlow(com.v2ray.ang.dto.PingMethod.Real)
    internal val pingMethod = _pingMethod.asStateFlow()
    private val _unavailableLast = MutableStateFlow(true)
    internal val unavailableLast = _unavailableLast.asStateFlow()

    internal fun setPingMethod(method: com.v2ray.ang.dto.PingMethod) {
        viewModelScope.launch(ioDispatcher) {
            if (MmkvManager.encodeSettings(AppConfig.PREF_PING_METHOD, method.name)) _pingMethod.value = method
        }
    }

    fun refreshUiSettings() {
        viewModelScope.launch(ioDispatcher) {
            _pingMethod.value = SettingsManager.getPingMethod()
            _unavailableLast.value = MmkvManager.decodeSettingsBool(AppConfig.PREF_PING_UNAVAILABLE_LAST, true)
            homePreferenceMutex.withLock {
                val encoded = MmkvManager.decodeSettingsString(AppConfig.PREF_SERVER_BROWSER)
                if (encoded != null) _serverBrowserPolicy.value = ServerBrowserPolicy.decode(
                    encoded, MmkvManager.decodeSettingsStringSet(AppConfig.PREF_FAVORITE_SERVERS).orEmpty(),
                )
            }
        }
        val speedEnabled = MmkvManager.decodeSettingsBool(AppConfig.PREF_SPEED_ENABLED)
        if (!speedEnabled) _homeTraffic.value = null
        _uiState.update {
            it.copy(
                confirmRemove = getConfirmRemove(),
                doubleColumnDisplay = getDoubleColumnDisplay(),
                speedEnabled = speedEnabled,
            )
        }
    }

    // ---------- Group & server loading ----------
    private suspend fun buildServersCache(
        profiles: List<Pair<String, ProfileItem>>,
        preloadRows: MutableMap<String, ServersCache>? = null,
    ): List<ServersCache> = profiles.map { (guid, profile) ->
        currentCoroutineContext().ensureActive()
        val affiliation = decodeAffiliationInfo(guid)
        val delayMillis = affiliation?.testDelayMillis ?: 0L
        val measurements = affiliation?.pingMeasurements.orEmpty()
        val cached = preloadRows?.get(guid)
        if (cached != null && cached.profile == profile &&
            cached.testDelayMillis == delayMillis && cached.pingMeasurements == measurements
        ) {
            cached
        } else {
            ServersCache(guid, profile, delayMillis, measurements).also { preloadRows?.put(guid, it) }
        }
    }

    private suspend fun loadGroup(
        groupId: String,
        forceRefresh: Boolean = false,
        preloadRows: MutableMap<String, ServersCache>? = null,
    ): List<ServersCache> {
        val loadMutex = groupLoadMutexes.computeIfAbsent(groupId) { Mutex() }
        return loadMutex.withLock group@{
            if (!forceRefresh) {
                cacheMutex.withLock { groupDataCache[groupId] }?.let { return@group it }
            }
            val servers = buildServersCache(MmkvManager.readCatalogProfiles(groupId), preloadRows)
            currentCoroutineContext().ensureActive()
            cacheMutex.withLock { groupDataCache[groupId] = servers }
            servers
        }
    }

    private fun applyKeywordFilter(servers: List<ServersCache>, keyword: String): List<ServersCache> {
        if (keyword.isEmpty()) return servers
        val regex = try {
            Regex(keyword, RegexOption.IGNORE_CASE)
        } catch (_: PatternSyntaxException) {
            return servers
        }
        return servers.filter { cache ->
            val profile = cache.profile
            profile.remarks.matchesPattern(regex, keyword) ||
                    profile.description.orEmpty().matchesPattern(regex, keyword) ||
                    profile.server.orEmpty().matchesPattern(regex, keyword) ||
                    profile.configType.name.matchesPattern(regex, keyword)
        }
    }

    private fun updateGroupUi(groupId: String, servers: List<ServersCache>) {
        val keyword = uiState.value.searchQuery.trim()
        val filteredServers = applyKeywordFilter(servers, keyword)
        mutableServerGroupState(groupId).value = ServerGroupUiState(
            servers = filteredServers,
            rows = buildServerRows(groupId, filteredServers),
            isFiltered = keyword.isNotEmpty()
        )
    }

    private fun buildServerRows(groupId: String, servers: List<ServersCache>): List<ServerRowUiModel> {
        val subscriptionRemarks = if (groupId.isEmpty()) {
            servers.asSequence()
                .map { it.profile.subscriptionId }
                .filter { it.isNotEmpty() }
                .distinct()
                .associateWith { subscriptionId ->
                    decodeSubscription(subscriptionId)?.remarks.orEmpty()
                }
        } else {
            emptyMap()
        }
        return servers.map { server ->
            buildServerRowUiModel(
                server = server,
                subscriptionRemarks = subscriptionRemarks[server.profile.subscriptionId].orEmpty()
            )
        }
    }

    private fun resolveSelectedGroup(groups: List<GroupMapItem>): String {
        val current = uiState.value.selectedGroupId
        val resolved = when {
            groups.isEmpty() -> ""
            relayCatalogGroup == "" -> ""
            groups.any { it.id == current } -> current
            else -> groups.first().id
        }
        if (resolved != current) {
            setSelectedSubscriptionId(resolved)
        }
        return resolved
    }

    private fun radialPreloadOrder(groups: List<GroupMapItem>, selectedIndex: Int): List<String> {
        if (groups.isEmpty()) return emptyList()
        val result = ArrayList<String>((groups.size - 1).coerceAtLeast(0))
        for (distance in 1 until groups.size) {
            val right = selectedIndex + distance
            val left = selectedIndex - distance
            if (right in groups.indices) result += groups[right].id
            if (left in groups.indices) result += groups[left].id
        }
        return result
    }

    fun setupGroupTab(forceRefresh: Boolean = false): Job {
        setupGroupJob?.cancel()
        preloadJob?.cancel()
        selectedGroupLoadJob?.cancel()

        return viewModelScope.launch(ioDispatcher) {
            try {
                if (forceRefresh) {
                    cacheMutex.withLock { groupDataCache.clear() }
                }
                val groups = getSubscriptions().map {
                    GroupMapItem(
                        id = it.guid,
                        remarks = subscriptionDisplayName(it.subscription) ?: getString(R.string.soft_subscription),
                        subscriptionTitle = it.subscription.usageInfo?.title,
                        enabled = it.subscription.enabled,
                        catalogColor = it.subscription.catalogColor,
                    )
                }
                val selectedGroup = resolveSelectedGroup(groups)
                val validIds = groups.mapTo(hashSetOf("")) { it.id }
                groupUiFlows.keys.removeAll { it !in validIds }
                groupServerFlows.keys.removeAll { it !in validIds }
                groupLoadMutexes.keys.removeAll { it !in validIds }

                val selectedGuid = getSelectServer()
                _uiState.update { state ->
                    state.copy(
                        groups = groups,
                        selectedGroupId = selectedGroup,
                        selectedGuid = selectedGuid,
                        connectionTest = if (selectedGuid == state.selectedGuid) state.connectionTest else null,
                    )
                }
                groups.forEach { mutableServerGroupState(it.id) }

                if (groups.isEmpty()) {
                    if (groupUiFlows.containsKey("")) updateGroupUi("", loadGroup("", forceRefresh))
                    return@launch
                }

                val preloadRows = mutableMapOf<String, ServersCache>()
                val selectedServers = loadGroup(selectedGroup, forceRefresh, preloadRows)
                selectedServers.forEach { preloadRows[it.guid] = it }
                updateGroupUi(selectedGroup, selectedServers)
                if (selectedGroup.isNotEmpty() && groupUiFlows.containsKey("") && groups.none { it.id.isEmpty() }) {
                    updateGroupUi("", loadGroup("", forceRefresh, preloadRows))
                }

                if (!initialPageReady.isCompleted) {
                    initialPageReady.complete(Unit)
                }

                val selectedIndex =
                    groups.indexOfFirst { it.id == selectedGroup }.coerceAtLeast(0)
                val preloadOrder = radialPreloadOrder(groups, selectedIndex)
                preloadJob = viewModelScope.launch(preloadDispatcher) {
                    preloadOrder.forEach { groupId ->
                        ensureActive()
                        delay(32)
                        val servers = loadGroup(groupId, forceRefresh, preloadRows)
                        updateGroupUi(groupId, servers)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to set up group tabs", error)
            } finally {
                if (!initialPageReady.isCompleted) {
                    initialPageReady.complete(Unit)
                }
            }
        }.also { setupGroupJob = it }
    }

    // ---------- Business actions (coroutine-based) ----------
    private fun importClipboardAsync() {
        try {
            val text = Utils.getClipboard(app)
            importBatchConfig(text)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to import config from clipboard", e)
            toastError(R.string.toast_failure)
        }
    }

    private fun shareFullContentAsync(guid: String) {
        launchLoading {
            val result = withContext(ioDispatcher) {
                AngConfigManager.shareFullContent2Clipboard(app, guid)
            }
            if (result == 0) toastSuccess(R.string.toast_success)
            else toastError(R.string.toast_failure)
        }
    }

    private fun importBatchConfig(configText: String) {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val (count, countSub) = importBatchConfigFromText(
                        configText, uiState.value.selectedGroupId, true
                    )
                    when {
                        count > 0 -> {
                            toast(getString(R.string.title_import_config_count, count))
                            setupGroupTab(forceRefresh = true)
                        }

                        countSub > 0 -> setupGroupTab(forceRefresh = true)
                        else -> toastError(R.string.toast_failure)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Failed to import batch config", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private val _subscriptionRefreshing = MutableStateFlow<String?>(null)
    internal val subscriptionRefreshing = _subscriptionRefreshing.asStateFlow()

    internal fun refreshCatalogSubscription(subId: String) {
        if (subId.isNotBlank() && subId != AppConfig.DEFAULT_SUBSCRIPTION_ID) importConfigViaSub(subId)
    }

    private fun importConfigViaSub(subId: String) {
        if (isLoading.value || !_subscriptionRefreshing.compareAndSet(null, subId)) return
        launchLoading {
            try {
                withContext(ioDispatcher) {
                    try {
                        val result = if (subId.isEmpty()) {
                            updateConfigViaSubAll()
                        } else {
                            val item = decodeSubscription(subId) ?: return@withContext
                            updateConfigViaSub(SubscriptionCache(subId, item))
                        }
                        when {
                            result.unsupportedClientCount > 0 && result.unsupportedClientCount == result.failureCount && result.successCount == 0 ->
                                toastError(R.string.subscription_unsupported_client)

                            result.successCount + result.failureCount + result.skipCount == 0 ->
                                toast(R.string.title_update_subscription_no_subscription)

                            result.successCount > 0 && result.failureCount + result.skipCount == 0 ->
                                toast(
                                    getQuantityString(
                                        R.plurals.title_update_config_count,
                                        result.configCount,
                                        result.configCount,
                                    )
                                )

                            else ->
                                toast(getString(R.string.title_update_subscription_result, result.configCount, result.successCount, result.failureCount, result.skipCount))
                        }
                        if (result.configCount > 0) {
                            if (subId.isNotBlank()) com.v2ray.ang.handler.SubscriptionUpdater.scheduleTests(app, listOf(subId))
                            setupGroupTab(forceRefresh = true)
                            refreshSelectedGuid()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        LogUtil.e(AppConfig.TAG, "Subscription update failed", e)
                        toastError(R.string.toast_failure)
                    }
                }
            } finally {
                _subscriptionRefreshing.value = null
            }
        }
    }

    private fun exportAllAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val groupId = uiState.value.selectedGroupId
                    val list = if (groupId.isEmpty() && uiState.value.searchQuery.isEmpty()) {
                        getServerGuidList("")
                    } else {
                        currentServers().map { it.guid }
                    }
                    val ret = shareNonCustomConfigsToClipboard(list)
                    if (ret > 0) {
                        toast(getString(R.string.title_export_config_count, ret))
                    } else {
                        toastError(R.string.toast_failure)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Export failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeAllServerAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val count =
                        if (uiState.value.selectedGroupId.isEmpty() && uiState.value.searchQuery.isEmpty()) {
                            removeAllServer()
                        } else {
                            val guids = currentServers().map { it.guid }
                            guids.forEach { removeServer(it) }
                            guids.size
                        }
                    viewModelScope.launch(ioDispatcher) {
                        cacheMutex.withLock { groupDataCache.clear() }
                    }
                    setupGroupTab(forceRefresh = true)
                    toast(getString(R.string.title_del_config_count, count))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete all failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeDuplicateServerAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val seen = HashSet<ProfileItem>()
                    val duplicates = ArrayList<String>()
                    currentServers().forEach { server ->
                        val profile = server.profile
                        if (!profile.configType.isComplexType()) {
                            val identity = profile.duplicateIdentity()
                            if (!seen.add(identity)) duplicates += server.guid
                        }
                    }
                    duplicates.forEach { removeServer(it) }
                    setupGroupTab(forceRefresh = true)
                    toast(getString(R.string.title_del_duplicate_config_count, duplicates.size))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete duplicate failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeInvalidServerAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val count = removeInvalidServerInternal()
                    viewModelScope.launch(ioDispatcher) {
                        cacheMutex.withLock { groupDataCache.clear() }
                        setupGroupTab(forceRefresh = true)
                    }
                    toast(getString(R.string.title_del_config_count, count))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete invalid failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeInvalidServerInternal(): Int {
        val visibleServersOnly =
            uiState.value.selectedGroupId.isNotEmpty() || uiState.value.searchQuery.isNotBlank()
        return if (visibleServersOnly) {
            currentServers().sumOf { server ->
                removeInvalidServer(server.guid)
            }
        } else {
            removeInvalidServersInGroup("")
        }
    }

    private fun sortByTestResultsAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    sortByTestResultsInternal()
                    cacheMutex.withLock { groupDataCache.clear() }
                    setupGroupTab(forceRefresh = true)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Sort by test results failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun sortByTestResultsInternal() {
        val subs = if (uiState.value.selectedGroupId.isEmpty()) {
            getSubsList()
        } else {
            listOf(uiState.value.selectedGroupId)
        }
        subs.forEach { sortByTestResultsForSub(it) }
    }

    fun subscriptionIdChanged(id: String) {
        if (id.isNotEmpty() && _uiState.value.groups.none { it.id == id }) return
        mutableServerGroupState(id)
        if (uiState.value.selectedGroupId != id) {
            setSelectedSubscriptionId(id)
            _uiState.update { it.copy(selectedGroupId = id) }
        }
        selectedGroupLoadJob?.cancel()
        selectedGroupLoadJob = viewModelScope.launch(ioDispatcher) {
            try {
                updateGroupUi(id, loadGroup(id))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to load selected group: $id", error)
            }
        }
    }

    fun reloadAllGroups(groupIds: List<String>) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch(preloadDispatcher) {
            val selected = uiState.value.selectedGroupId
            val order = buildList {
                if (selected in groupIds) add(selected)
                addAll(groupIds.filter { it != selected })
            }
            order.forEachIndexed { index, groupId ->
                ensureActive()
                if (index > 0) delay(32)
                updateGroupUi(groupId, loadGroup(groupId, forceRefresh = true))
            }
        }
    }

    fun filterConfig(keyword: String) {
        if (keyword == uiState.value.searchQuery) return
        savedStateHandle[SEARCH_QUERY_KEY] = keyword
        _uiState.update { it.copy(searchQuery = keyword) }
        filterJob?.cancel()
        filterJob = viewModelScope.launch(defaultDispatcher) {
            delay(300)
            val snapshot = cacheMutex.withLock { groupDataCache.toMap() }
            ensureActive()
            snapshot.forEach { (groupId, servers) ->
                ensureActive()
                updateGroupUi(groupId, servers)
            }
        }
    }

    private fun invalidateSelectedServerTest() {
        if (testRequests.invalidateCurrent() && testRequests.bulk == null) resetTestStatus()
    }

    fun updateSelectedGuid(guid: String) {
        setSelectServer(guid)
        if (guid != uiState.value.selectedGuid) invalidateSelectedServerTest()
        _uiState.update { state ->
            state.copy(
                selectedGuid = guid,
                connectionTest = if (guid == state.selectedGuid) state.connectionTest else null,
            )
        }
    }

    fun refreshSelectedGuid() {
        val guid = getSelectServer()
        if (guid != uiState.value.selectedGuid) invalidateSelectedServerTest()
        _uiState.update { state ->
            state.copy(
                selectedGuid = guid,
                connectionTest = if (guid == state.selectedGuid) state.connectionTest else null,
            )
        }
    }

    fun removeServerAndRefresh(guid: String) {
        if (guid == uiState.value.selectedGuid) {
            toast(R.string.toast_action_not_allowed)
            return
        }
        viewModelScope.launch(ioDispatcher) {
            removeServer(guid)
            cacheMutex.withLock { groupDataCache.clear() }
            setupGroupTab(forceRefresh = true).join()
        }
    }

    private fun moveServer(action: MainAction.MoveServer) {
        val groupId = action.groupId
        val groupFlow = groupUiFlows[groupId] ?: return
        val current = groupFlow.value
        if (!current.canReorder(groupId, uiState.value.searchQuery)) return
        groupFlow.value = current.moveServer(action.fromGuid, action.toGuid) ?: return
        // Keep immediate D-pad feedback, but apply queued moves by GUID to the stored index.
        val previousPersistenceJob = serverOrderPersistenceJobs[groupId]
        serverOrderPersistenceJobs[groupId] = viewModelScope.launch {
            previousPersistenceJob?.join()
            val saved = withContext(ioDispatcher) {
                try {
                    val order = moveServerInGroup(groupId, action.fromGuid, action.toGuid)
                    cacheMutex.withLock {
                        val cached = groupDataCache.remove(groupId)?.associateBy { it.guid }
                        if (order != null && cached != null && order.size == cached.size && order.all(cached::containsKey)) {
                            groupDataCache[groupId] = order.map(cached::getValue)
                        }
                    }
                    order != null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    LogUtil.e(AppConfig.TAG, "Failed to save profile order for group: $groupId", error)
                    false
                }
            }
            if (serverOrderPersistenceJobs[groupId] == coroutineContext[Job]) {
                serverOrderPersistenceJobs.remove(groupId)
                if (!saved) setupGroupTab(forceRefresh = true)
            }
        }
    }

    // ---------- Testing ----------
    fun cancelAllPing() {
        bulkTestJob?.cancel()
        bulkTestJob = null
        val bulk = testRequests.bulk
        testRequests.cancelBulk()
        testRequests.invalidateCurrent()
        resetTestStatus()
        cancelAllPingService()
        if (bulk != null) reloadMeasuredGroups(bulk.groupId)
    }

    private fun resetTestStatus() {
        if (testRequests.bulk == null) _pingRows.update { it.copy(waiting = emptySet(), active = emptySet()) }
        _uiState.update {
            it.copy(
                isTesting = testRequests.isTesting,
                bulkPingProgress = it.bulkPingProgress.takeIf { testRequests.bulk != null },
                status = if (testRequests.isTesting) MainStatus.Testing
                else if (it.isRunning) MainStatus.Connected else MainStatus.Disconnected
            )
        }
    }

    fun testAllRealPing(onlyTcp: Boolean = false) {
        val groupId = uiState.value.selectedGroupId
        val serverGuids = currentServers().map { it.guid }
        if (serverGuids.isEmpty()) {
            cancelAllPing()
            return
        }
        testServerDelays(groupId, serverGuids, onlyTcp, limitToGuids = uiState.value.searchQuery.isNotEmpty())
    }

    internal fun testServerDelays(
        groupId: String,
        serverGuids: List<String>,
        onlyTcp: Boolean = false,
        limitToGuids: Boolean = true,
        rejectIfRunning: Boolean = false,
    ) {
        if (serverGuids.isEmpty() || (rejectIfRunning && testRequests.isTesting)) return
        if (testRequests.isTesting) cancelAllPing()
        val request = testRequests.beginBulk(groupId)
        val targets = serverGuids.distinct()
        bulkHadMeasurement = false
        _pingRows.update { it.copy(waiting = targets.toSet(), active = emptySet(), results = emptyMap()) }
        val message = TestServiceMessage(
            key = AppConfig.MSG_MEASURE_CONFIG_START,
            subscriptionId = groupId,
            serverGuids = if (limitToGuids) targets else emptyList(),
            onlyTcp = onlyTcp
        )
        _uiState.update {
            it.copy(
                isTesting = true,
                bulkPingProgress = "0/${targets.size}",
                status = MainStatus.Testing
            )
        }
        bulkTestJob = viewModelScope.launch {
            sendMsg2TestService(message, request.id)
        }
    }

    fun testCurrentServerRealPing() {
        if (!uiState.value.isRunning) return
        val requestId = testRequests.beginCurrent()
        _uiState.update { it.copy(isTesting = true, status = MainStatus.Testing, connectionTest = null) }
        testCurrentServerRealPingService(requestId)
    }

    private fun onTestsFinished(requestId: String) {
        val request = testRequests.completeBulk(requestId) ?: return
        if (bulkHadMeasurement) showCheckCompleted()
        resetTestStatus()
        reloadMeasuredGroups(request.groupId)
    }

    private fun showCheckCompleted() {
        AppNotificationManager.show(getString(R.string.relay_check_completed), AppNotificationType.SUCCESS, haptic = true)
    }

    private fun reloadMeasuredGroups(measuredGroup: String) {
        viewModelScope.launch(preloadDispatcher) {
            val groups = measuredCatalogRefreshGroups(measuredGroup, groupUiFlows.keys)
            for (group in groups) {
                ensureActive()
                updateGroupUi(group, loadGroup(group, forceRefresh = true))
            }
        }
    }

    internal fun locateBrowserSelection() {
        val guid = uiState.value.selectedGuid ?: return
        _uiState.update { it.copy(locateTarget = LocateTarget("", guid)) }
    }

    fun triggerLocateSelectedServer() {
        viewModelScope.launch(ioDispatcher) {
            val selected = getSelectServer() ?: return@launch
            val profile = decodeServerConfig(selected) ?: return@launch
            val groupId = locateProfileGroupId(profile.subscriptionId, uiState.value.groups) ?: return@launch
            updateGroupUi(groupId, loadGroup(groupId))
            if (_uiState.value.selectedGroupId != groupId) {
                setSelectedSubscriptionId(groupId)
            }
            val target = LocateTarget(groupId, selected)
            _uiState.update {
                it.copy(selectedGroupId = groupId, locateTarget = target)
            }
        }
    }

    private fun consumeLocateTarget(target: LocateTarget) {
        _uiState.update { state ->
            if (state.locateTarget == target) state.copy(locateTarget = null) else state
        }
    }

    // ---------- Running state ----------
    private suspend fun readRunningProfile() {
        val guid = withContext(ioDispatcher) { getSelectServer() }
        if (guid != uiState.value.selectedGuid) invalidateSelectedServerTest()
        _uiState.update {
            if (it.selectedGuid == guid) it else it.copy(selectedGuid = guid, connectionTest = null)
        }
    }

    internal suspend fun doctorProbe(mode: DoctorRequest, serviceRequest: DoctorServiceRequest? = null): DoctorProbe? {
        if (doctorReply != null) return null
        val request = UUID.randomUUID().toString() to CompletableDeferred<DoctorProbe?>()
        doctorReply = request
        return try {
            MessageHelper.sendMsg2ServiceForResult(app, AppConfig.MSG_DOCTOR_PROBE, serviceRequest?.encode() ?: mode.name, request.first,
                AppConfig.BROADCAST_ACTION_DOCTOR) { accepted ->
                if (!accepted) request.second.complete(null)
            }
            withTimeoutOrNull(when (mode) {
                DoctorRequest.Deep, DoctorRequest.Services -> 85_000L
                DoctorRequest.Latency -> 50_000L
                DoctorRequest.Quick, DoctorRequest.Monitor -> 26_000L
            }) { request.second.await() }
        } finally {
            if (!request.second.isCompleted) MessageHelper.cancelDoctor(app, request.first)
            if (doctorReply === request) doctorReply = null
        }
    }

    internal suspend fun smartHealth(): SmartProbe? {
        val request = java.util.UUID.randomUUID().toString() to CompletableDeferred<SmartProbe?>()
        smartHealthReply = request
        return try {
            MessageHelper.sendMsg2Service(app, AppConfig.MSG_SMART_HEALTH, request.first)
            withTimeoutOrNull(28_000) { request.second.await() }
        } finally {
            if (smartHealthReply === request) smartHealthReply = null
        }
    }

    internal suspend fun selectConfiguredServer(guid: String): Boolean {
        val stored = withContext(ioDispatcher) {
            setSelectServer(guid)
            getSelectServer()
        }
        if (stored != guid) return false
        if (_uiState.value.selectedGuid != guid) invalidateSelectedServerTest()
        _uiState.update { it.copy(selectedGuid = guid, connectionTest = null) }
        return true
    }

    internal fun beginConnectionTransition(transition: ConnectionTransition) {
        connectionTransitionTimeout?.cancel()
        _uiState.update { it.copy(connectionTransition = transition, connectionError = false) }
        connectionTransitionTimeout = viewModelScope.launch {
            delay(30_000)
            _uiState.update { it.copy(connectionTransition = null, connectionError = !it.isRunning) }
        }
    }

    private fun updateRunningState(
        running: Boolean,
        clearTestingText: Boolean = true,
        session: VpnSession? = null,
        failed: Boolean = false,
    ) {
        if (failed || session != null) connectionTransitionTimeout?.cancel()
        val previous = _uiState.value
        if (!running || (session != null && previous.connectedAtElapsedMillis != session.startedAtElapsedMillis)) {
            _homeTraffic.value = null
        }
        if (!running) _vpnStopDeadline.value = null
        if (!running || clearTestingText) testRequests.invalidateCurrent()
        _uiState.update { state ->
            val sameSession = session == null || (session.serverGuid == state.runningServerGuid &&
                session.startedAtElapsedMillis == state.connectedAtElapsedMillis)
            state.copy(
                isRunning = running,
                selectedGuid = session?.serverGuid ?: state.selectedGuid,
                runningServerGuid = if (running) session?.serverGuid ?: state.runningServerGuid else null,
                connectedAtElapsedMillis = if (running) session?.startedAtElapsedMillis ?: state.connectedAtElapsedMillis else null,
                connectionTest = state.connectionTest.takeIf { running && sameSession },
                connectionError = failed || (!clearTestingText && !running && state.connectionError),
                connectionTransition = if (failed || session != null) null else state.connectionTransition,
                isTesting = testRequests.isTesting,
                status = if (!clearTestingText && state.isRunning == running) state.status
                else if (running) MainStatus.Connected else MainStatus.Disconnected
            )
        }
    }

    override fun onCleared() {
        setupGroupJob?.cancel()
        preloadJob?.cancel()
        selectedGroupLoadJob?.cancel()
        reloadJob?.cancel()
        filterJob?.cancel()
        if (!dockOnly) cancelAllPing()
        unregisterServiceReceiver()
        super.onCleared()
    }

    // ---------- Encapsulated Storage Helpers ----------
    private fun getSelectedSubscriptionId(): String =
        MmkvManager.decodeSettingsString(AppConfig.CACHE_SUBSCRIPTION_ID, "").orEmpty()

    private fun setSelectedSubscriptionId(id: String) {
        MmkvManager.encodeSettings(AppConfig.CACHE_SUBSCRIPTION_ID, id)
    }

    private fun getSelectServer(): String? =
        MmkvManager.getSelectServer()

    private fun setSelectServer(guid: String) {
        MmkvManager.setSelectServer(guid)
    }

    private fun getConfirmRemove(): Boolean =
        MmkvManager.decodeSettingsBool(AppConfig.PREF_CONFIRM_REMOVE, false)

    private fun getDoubleColumnDisplay(): Boolean =
        MmkvManager.decodeSettingsBool(AppConfig.PREF_DOUBLE_COLUMN_DISPLAY, false)

    private fun decodeServerConfig(guid: String): ProfileItem? =
        MmkvManager.decodeServerConfig(guid)

    private fun decodeAffiliationInfo(guid: String): ServerAffiliationInfo? =
        MmkvManager.decodeServerAffiliationInfo(guid)

    private fun decodeSubscription(id: String) =
        MmkvManager.decodeSubscription(id)

    private fun removeServer(guid: String) =
        MmkvManager.removeServer(guid)

    private fun removeAllServer(): Int =
        MmkvManager.removeAllServer()

    private fun removeInvalidServer(guid: String): Int =
        MmkvManager.removeInvalidServer(guid)

    private fun moveServerInGroup(groupId: String, fromGuid: String, toGuid: String) =
        MmkvManager.moveServerInGroup(groupId, fromGuid, toGuid)

    private fun getSubsList(): List<String> =
        MmkvManager.decodeSubsList()

    private fun initAssets() {
        SettingsManager.initAssets(app, app.assets)
    }

    private fun syncSubscriptions() {
        SubscriptionUpdater.sync(app)
    }

    private fun getSubscriptions(): List<SubscriptionCache> {
        val result = mutableListOf<SubscriptionCache>()
        if (MmkvManager.decodeSettingsBool(AppConfig.PREF_GROUP_ALL_DISPLAY)) {
            result += SubscriptionCache(
                guid = "",
                subscription = SubscriptionItem().apply {
                    remarks = getString(R.string.filter_config_all)
                }
            )
        }
        result += MmkvManager.decodeSubscriptions()
        return result
    }

    private fun getServerGuidList(groupId: String): List<String> =
        if (groupId.isEmpty()) {
            MmkvManager.decodeAllServerList()
        } else {
            MmkvManager.decodeServerList(groupId)
        }

    private fun removeInvalidServersInGroup(groupId: String): Int =
        if (groupId.isEmpty()) {
            MmkvManager.removeInvalidServer("")
        } else {
            getServerGuidList(groupId).sumOf { MmkvManager.removeInvalidServer(it) }
        }

    private fun sortByTestResultsForSub(subId: String) {
        AngConfigManager.sortByTestResultsForSub(subId)
    }

    private fun importBatchConfigFromText(
        server: String?,
        subscriptionId: String,
        updateUI: Boolean
    ): Pair<Int, Int> = AngConfigManager.importBatchConfig(server, subscriptionId, updateUI)

    private fun updateConfigViaSubAll(): SubscriptionUpdateResult =
        AngConfigManager.updateConfigViaSubAll()

    private fun updateConfigViaSub(subscriptionCache: SubscriptionCache): SubscriptionUpdateResult =
        AngConfigManager.updateConfigViaSub(subscriptionCache)

    private fun shareNonCustomConfigsToClipboard(guids: List<String>): Int =
        AngConfigManager.shareNonCustomConfigsToClipboard(app, guids)

    private fun share2QRCode(guid: String): Bitmap? =
        AngConfigManager.share2QRCode(guid)

    private fun sendMsg2TestService(msg: TestServiceMessage, requestId: String? = null) {
        MessageHelper.sendMsg2TestService(app, msg, requestId)
    }

    private fun cancelAllPingService() {
        sendMsg2TestService(
            TestServiceMessage(key = AppConfig.MSG_MEASURE_CONFIG_CANCEL)
        )
    }

    private fun testCurrentServerRealPingService(requestId: String) {
        MessageHelper.sendMsg2ServiceForResult(app, AppConfig.MSG_MEASURE_DELAY, requestId) { handled ->
            if (!handled) {
                viewModelScope.launch {
                    if (testRequests.completeCurrent(requestId)) resetTestStatus()
                }
            }
        }
    }

    // ---------- Factory ----------
    class Factory(
        private val application: Application,
        private val dockOnly: Boolean = false,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                return MainViewModel(application, extras.createSavedStateHandle(), dockOnly) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }

    private companion object {
        const val SEARCH_QUERY_KEY = "main_search_query"
    }
}

internal fun measuredCatalogRefreshGroups(group: String, loadedGroups: Set<String>): List<String> =
    if (group.isEmpty()) loadedGroups.toList()
    else listOf(group) + listOf("").filter(loadedGroups::contains)
