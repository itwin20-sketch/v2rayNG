package com.v2ray.ang.core

import com.v2ray.ang.service.SmartProbeCheck
import com.v2ray.ang.vm.SmartProbeDiagnostic
import com.v2ray.ang.vm.SmartProbeStage
import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import androidx.core.content.ContextCompat
import android.os.SystemClock
import com.v2ray.ang.AppConfig
import com.v2ray.ang.contracts.IDialerService
import com.v2ray.ang.contracts.ServiceControl
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.VpnSession
import com.v2ray.ang.dto.OutboundTrafficStat
import com.v2ray.ang.dto.DoctorServiceRequest
import com.v2ray.ang.dto.DoctorProbe
import com.v2ray.ang.dto.DoctorRequest
import com.v2ray.ang.dto.DoctorSample
import com.v2ray.ang.dto.ProbeFailure
import com.v2ray.ang.handler.ServiceAvailability
import com.v2ray.ang.handler.ServiceCatalog
import com.v2ray.ang.handler.ServiceCheckResult
import com.v2ray.ang.handler.ServiceCheckTransport
import com.v2ray.ang.handler.ServiceIssue
import com.v2ray.ang.handler.ServiceLayoutStorage
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.BrowserDialerMode
import com.v2ray.ang.extension.delay
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.handler.BatteryVpnStatus
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.NotificationManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.service.DialerNativeService
import com.v2ray.ang.service.DialerWebviewService
import com.v2ray.ang.service.AndroidSmartConnectPlatform
import com.v2ray.ang.service.NetworkMonitor
import com.v2ray.ang.service.PhysicalNetworkEvent
import com.v2ray.ang.service.SmartConnectEngine
import com.v2ray.ang.service.SmartSwitchResult
import com.v2ray.ang.service.VpnProtection
import com.v2ray.ang.service.smartSwitchBlock
import com.v2ray.ang.ui.mobile.main.ConnectionProfilesStorage
import com.v2ray.ang.ui.mobile.main.ProfileNetwork
import com.v2ray.ang.ui.mobile.main.SmartProbe
import com.v2ray.ang.vm.ProfileLink
import com.v2ray.ang.vm.readWifiName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import com.v2ray.ang.service.VpnStopTimer
import com.v2ray.ang.service.VpnPause
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import com.v2ray.ang.service.measureFailoverReserves
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.Credentials
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.ProcessFinder
import java.lang.ref.SoftReference
import java.lang.ref.WeakReference
import java.net.InetSocketAddress

object CoreServiceManager {

    private val coreController: CoreController = CoreNativeManager.newCoreController(CoreCallback())
    private val mMsgReceive = ReceiveMessageHandler()
    private var currentConfig: ProfileItem? = null
    private var currentProfileGuid: String? = null
    @Volatile private var runningSession: VpnSession? = null
    private var processFinder: XrayProcessFinder? = null
    private var browserDialer: IDialerService? = null
    @Volatile
    private var networkMonitor: NetworkMonitor? = null
    private data class SmartSession(
        val engine: SmartConnectEngine,
        val link: MutableStateFlow<ProfileLink> = MutableStateFlow(ProfileLink()),
        val settings: MutableStateFlow<Int> = MutableStateFlow(0),
        val physicalEvents: Channel<PhysicalNetworkEvent> = Channel(60, BufferOverflow.DROP_OLDEST),
    )
    @Volatile
    private var smartSession: SmartSession? = null
    private var smartEngineJob: Job? = null
    @Volatile private var preserveManualSelection = false
    private val smartEngineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val coreTransition = CoreTransition()
    private val shutdownScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile
    private var coreStopJob: Job? = null

    fun pendingCoreStop(): Job? = coreStopJob?.takeIf { it.isActive }
    private val connectionTestScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var connectionTestJob: Job? = null
    private val smartHealthScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var smartRouteVerified = false
    @Volatile private var smartHttpsTransport: ServiceCheckTransport? = null
    @Volatile private var smartRouteFailure: com.v2ray.ang.vm.SmartJournalFailure? = null
    private var smartHealthJob: Job? = null
    private var doctorJob: Job? = null
    private var doctorRequestId: String? = null
    private val doctorReceiver = DoctorReceiver()
    @Volatile
    private var doctorOwner: WeakReference<Service>? = null
    private val healthLock = Mutex()
    @Volatile
    private var cachedHealth: Pair<Long, DoctorSample>? = null
    @Volatile
    private var doctorTransport: ServiceCheckTransport? = null
    private var doctorProfileGuid: String? = null
    private val restartScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var restartJob: Job? = null
    private var reconnectJob: Job? = null
    private var restoreLease: Pair<Service, java.io.Closeable>? = null

    internal fun acquireRestoreLease(service: Service): Boolean {
        restoreLease?.let { return it.first === service }
        val completion = java.util.concurrent.CompletableFuture<java.io.Closeable?>()
        restartScope.launch(Dispatchers.IO) {
            try {
                val lease = com.v2ray.ang.handler.RelayBackupRestore.enterCore(service)
                if (!completion.complete(lease)) lease?.close()
            } catch (error: Exception) {
                completion.completeExceptionally(error)
            }
        }
        // Keep the foreground start ordered: no configuration or tunnel may be opened
        // before obtaining the restore lease. Abandon a late lease off the main thread.
        val lease = try {
            completion.get(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (error: Exception) {
            if (!completion.complete(null) && !completion.isCompletedExceptionally) {
                restartScope.launch(Dispatchers.IO) { completion.getNow(null)?.close() }
            }
            LogUtil.w(AppConfig.TAG, "${service.javaClass.simpleName}: restore lease unavailable", error)
            return false
        } ?: return false
        restoreLease = service to lease
        return true
    }

    internal fun ownsRestoreLease(service: Service): Boolean = restoreLease?.first === service

    internal fun releaseUnusedRestoreLease(service: Service) {
        if (pendingCoreStop() != null) return
        restoreLease?.takeIf { it.first === service }?.let {
            restoreLease = null
            it.second.close()
        }
    }

    @Volatile
    private var isReloading = false

    /** Tun descriptor the core was started with, null in the proxy only and root run modes. */
    @Volatile
    private var currentVpnInterface: ParcelFileDescriptor? = null

    var serviceControl: SoftReference<ServiceControl>? = null
        set(value) {
            field = value
            val service = value?.get()?.getService()
            CoreNativeManager.initCoreEnv(service)
            if (service != null && processFinder == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                processFinder = XrayProcessFinder(service)
                coreController.registerProcessFinder(processFinder)
            }
        }

    /**
     * Checks if the V2Ray service is running.
     * @return True if the service is running, false otherwise.
     */
    fun isRunning() = coreController.isRunning

    fun isRunningOrReloading() = isReloading || isRunning() ||
        (smartSession != null && currentVpnInterface != null && pendingCoreStop() == null)

    private fun hasVpnLockdown(service: Service): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && service is VpnService && service.isLockdownEnabled

    /**
     * Gets the name of the currently running server.
     * @return The name of the running server.
     */
    fun getRunningServerName() = currentConfig?.remarks.orEmpty()

    /**
     * Refer to the official documentation for [registerReceiver](https://developer.android.com/reference/androidx/core/content/ContextCompat#registerReceiver(android.content.Context,android.content.BroadcastReceiver,android.content.IntentFilter,int):
     * `registerReceiver(Context, BroadcastReceiver, IntentFilter, int)`.
     * Starts the V2Ray core service.
     */
    fun startCoreLoop(vpnInterface: ParcelFileDescriptor?, multihopGuid: String? = null): Boolean {
        if (isRunning() || pendingCoreStop() != null) {
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: Core is running or still shutting down")
            return false
        }

        val service = getService()
        if (service == null) {
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Service is null")
            return false
        }

        try {
            doStartCoreLoop(service, vpnInterface, multihopGuid)
            return true
        } catch (e: Exception) {
            if (multihopGuid != null) MultihopDiagnostics.store(MultihopDiagnostics.read() + "\nCore initialization raised an exception")
            val message = e.message?.takeUnless { it.isBlank() } ?: e.javaClass.simpleName
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: $message", e)
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, message)
            NotificationManager.cancelNotification()
            return false
        }
    }

    @Throws(Exception::class)
    private fun doStartCoreLoop(service: Service, vpnInterface: ParcelFileDescriptor?, multihopGuid: String?) {
        val mFilter = IntentFilter(AppConfig.BROADCAST_ACTION_SERVICE)
        mFilter.addAction(Intent.ACTION_SCREEN_ON)
        mFilter.addAction(Intent.ACTION_SCREEN_OFF)
        mFilter.addAction(Intent.ACTION_USER_PRESENT)
        ContextCompat.registerReceiver(service, mMsgReceive, mFilter, Utils.receiverFlags())

        currentVpnInterface = vpnInterface
        if (service is VpnService && doctorOwner?.get() !== service) {
            ContextCompat.registerReceiver(service, doctorReceiver, IntentFilter(AppConfig.BROADCAST_ACTION_DOCTOR),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            doctorOwner = WeakReference(service)
        }
        launchCore(service, vpnInterface, target = multihopGuid)
        startNetworkMonitor(service)
    }

    @Throws(Exception::class)
    private fun launchCore(service: Service, vpnInterface: ParcelFileDescriptor?, isReload: Boolean = false,
        target: String? = null,
        canStart: () -> Boolean = { true },
    ): Boolean {
        val guid = target ?: MmkvManager.getSelectServer() ?: error("No server selected")
        val config = MmkvManager.decodeServerConfig(guid) ?: error("Failed to decode server config")

        multihopProbe = null
        val strict = config.strictChainGuids != null
        if (strict) MultihopDiagnostics.store("Multihop · Xray configuration generation started")
        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Starting core loop for profile $guid")
        val result = CoreConfigManager.getV2rayConfig(service, guid)
        if (target != null && result.status) check(result.guid == target) { "Unexpected Smart Connect configuration identity" }
        if (!result.status) {
            if (strict) MultihopDiagnostics.store("Multihop · Xray configuration generation failed")
            error(result.errorMessage.ifBlank { "Failed to get V2Ray config" })
        }

        if (target == null) currentConfig = config
        var tunFd = vpnInterface?.fd ?: 0
        val dialerMode = BrowserDialerMode.from(config.browserDialerMode)
        val dialerAddr = if (dialerMode != null) {
            "127.0.0.1:${Utils.findRandomFreePort()}"
        } else {
            ""
        }
        if (SettingsManager.isUsingHevTun()) {
            tunFd = 0
        }

        if (target == null) NotificationManager.showNotification(currentConfig)
        if (dialerAddr.isNotNullEmpty()) {
            CoreNativeManager.reconcileBrowserDialer(dialerAddr)
        }
        cachedHealth = null
        smartRouteVerified = service !is VpnService && canProbeSmartRoute(result.content)
        smartHttpsTransport = null
        smartRouteFailure = null
        var launchConfig = result.content
        if (service is VpnService && Utils.isXray()) {
            val port = runCatching { Utils.findRandomFreePort() }.getOrNull()
            val supported = config.configType != com.v2ray.ang.enums.EConfigType.CUSTOM
            val user = java.util.UUID.randomUUID().toString()
            val password = java.util.UUID.randomUUID().toString()
            val diagnosticConfig = port?.takeIf { supported }?.let {
                addSmartHealthIngress(result.content, it, user, password)
            }
            if (diagnosticConfig != null && port != null) {
                launchConfig = diagnosticConfig
                smartHttpsTransport = ServiceCheckTransport(port, Credentials.basic(user, password))
            } else {
                smartRouteFailure = com.v2ray.ang.vm.SmartJournalFailure.ProbeRoute
            }
        }
        doctorTransport = if (service is VpnService) createDoctorTransport(result.content) else null
        doctorProfileGuid = guid.takeIf { service is VpnService }
        if (!canStart()) return false
        if (strict) {
            val route = MultihopDiagnostics.inspect(launchConfig)
            if (route != null) {
                fun install(entry: Boolean): ServiceCheckTransport? {
                    val port = runCatching { Utils.findRandomFreePort() }.getOrNull() ?: return null
                    val user = java.util.UUID.randomUUID().toString()
                    val secret = java.util.UUID.randomUUID().toString()
                    launchConfig = MultihopDiagnostics.withProbe(launchConfig, route, entry, port, user, secret) ?: return null
                    return ServiceCheckTransport(port, Credentials.basic(user, secret))
                }
                multihopProbe = MultihopProbe(route, install(true), install(false))
            }
            MultihopDiagnostics.store((route?.summary ?: "Multihop · route inspection unavailable") + "\nXray start requested")
        }
        coreController.startLoop(launchConfig, tunFd)

        if (!isRunning()) {
            if (strict) MultihopDiagnostics.store(MultihopDiagnostics.read() + "\nXray did not start")
            error("Core failed to start")
        }

        if (!canStart()) {
            coreController.stopLoop()
            return false
        }
        currentProfileGuid = guid
        if (target != null) {
            currentConfig = config
            NotificationManager.showNotification(config)
        }
        if (browserDialer != null) {
            browserDialer!!.stop()
            browserDialer = null
        }
        when (dialerMode) {
            BrowserDialerMode.OKHTTP -> {
                browserDialer = DialerNativeService()
                browserDialer!!.start(service, dialerAddr)
            }

            BrowserDialerMode.WEBVIEW -> {
                browserDialer = DialerWebviewService()
                browserDialer!!.start(service, dialerAddr)
            }

            else -> {}
        }

        if (strict) MultihopDiagnostics.store(MultihopDiagnostics.read() + "\nXray running; outbound connectivity untested")
        if (!isReload) publishNewSession(service, guid)
        NotificationManager.onConnected()
        NotificationManager.startSpeedNotification()
        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core started successfully")
        return true
    }

    private fun publishNewSession(service: Service, guid: String) {
        val session = VpnSession(guid, SystemClock.elapsedRealtime())
        runningSession = session
        if (service is VpnService) MmkvManager.recordRecentServer(guid)
        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_SUCCESS, session)
    }

    /**
     * Stops the daemon core. Completion and the disconnected event both follow native shutdown.
     * Invoked on Main so service callbacks and the announcement cannot race another start.
     */
    fun stopCoreLoop(
        beforeStop: () -> Unit = {},
        afterStop: () -> Unit = {},
    ): Job? {
        pendingCoreStop()?.let { return it }
        val service = getService() ?: return null
        val profile = currentProfileGuid
        reconnectJob?.cancel()
        if (service is VpnService) VpnStopTimer.cancel(service)
        NotificationManager.stopSpeedNotification()
        smartHealthScope.coroutineContext.cancelChildren()
        connectionTestScope.coroutineContext.cancelChildren()
        smartSession = null
        smartEngineJob?.cancel()
        smartEngineJob = null
        networkMonitor?.unregister()
        networkMonitor = null

        // Run the entire transition off Main. Waiting for the mutex also drains any reload
        // that already passed the monitor ownership check.
        return shutdownScope.launch(start = CoroutineStart.LAZY) {
            val error = withContext(Dispatchers.IO) {
                coreTransition.stop {
                    try {
                        beforeStop()
                    } catch (e: Exception) {
                        LogUtil.e(AppConfig.TAG, "${service.javaClass.simpleName}: failed to release tunnel resources, profile=$profile", e)
                    }
                    try {
                        coreController.stopLoop()
                        CoreNativeManager.reconcileBrowserDialer("")
                        null
                    } catch (e: Exception) {
                        e
                    }
                }
            }
            currentVpnInterface = null
            runningSession = null
            smartRouteVerified = false
            smartHttpsTransport = null
            smartRouteFailure = null
            doctorTransport = null
            doctorProfileGuid = null
            smartHealthScope.coroutineContext.cancelChildren()
            connectionTestScope.coroutineContext.cancelChildren()
            cancelSmartHealth(service)

            browserDialer?.stop()
            browserDialer = null

            try {
                service.unregisterReceiver(mMsgReceive)
            } catch (e: IllegalArgumentException) {
                LogUtil.w(AppConfig.TAG, "Core receiver already absent during shutdown", e)
            }
            NotificationManager.cancelNotification()
            try {
                afterStop()
            } finally {
                restoreLease?.takeIf { it.first === service }?.let {
                    restoreLease = null
                    it.second.close()
                }
            }
            if (error == null) {
                MessageHelper.sendMsg2UI(service, AppConfig.MSG_SMART_CONNECT_STATE, "")
                MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_STOP_SUCCESS, "")
            } else {
                LogUtil.e(AppConfig.TAG, "${service.javaClass.simpleName}: core shutdown failed, profile=$profile", error)
                throw CancellationException("Core shutdown failed", error)
            }
        }.also { job ->
            coreStopJob = job
            job.start()
        }
    }

    /**
     * Subscribes to upstream network changes for whichever run mode is active.
     * All three services share this manager, so the tunnel recovers from a handover in proxy only
     * and root mode as well, not just behind the VPN interface.
     */
    private fun startNetworkMonitor(service: Service) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        if (networkMonitor != null) return

        val connectivity = service.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        lateinit var monitor: NetworkMonitor
        val session = if (service is VpnService) SmartSession(
            SmartConnectEngine(
                platform = AndroidSmartConnectPlatform(service) { runningSession },
                preserveInitialServer = preserveManualSelection,
                currentServer = { currentProfileGuid },
                running = ::isRunning,
                protection = { readVpnProtection(service) },
                plainHandover = { link, current ->
                    reloadCore(monitor, allowStoppedVpnCore = true) {
                        current() && monitor.matchesUpstream(link.physicalNetwork, link.upstreamRevision)
                    }
                },
                switch = { guid, link, requireLockdown, expectedMode, current ->
                    switchProfile(service, monitor, guid, link, requireLockdown, expectedMode, current)
                },
                confirmWifiFailure = { link -> monitor.confirmWifiFailure(link.physicalNetwork, link.upstreamRevision) },
                confirmWifiHealth = { link -> monitor.confirmWifiHealth(link.physicalNetwork, link.upstreamRevision) },
                healthUnavailable = { smartRouteFailure },
                handoverHealth = { measureHandoverHealth() },
                health = { fresh -> sampleHealth(fresh = fresh, allowFixed = true)?.toSmartProbe() },
                probeReserves = { guids, link, current ->
                    smartHealthScope.measureFailoverReserves(service, guids, link, current)
                },
            ),
        ) else null
        smartSession = session
        if (session != null) preserveManualSelection = false
        monitor = NetworkMonitor(
            connectivity = connectivity,
            onUnderlyingNetworksChanged = { networks ->
                if (networkMonitor === monitor) serviceControl?.get()?.setUnderlyingNetworks(networks)
            },
            onHandover = { reloadCore(monitor) },
            onPhysicalEvent = { event ->
                if (session != null && smartSession === session) {
                    val ssid = if (event.current == ProfileNetwork.Wifi) {
                        event.selectedCapabilities?.let { readWifiName(service, it) }
                    } else null
                    session.physicalEvents.trySend(event.copy(selectedCapabilities = null, selectedSsid = ssid))
                }
            },
            physicalLink = session?.let { owner ->
                { network, capabilities ->
                    if (smartSession === owner) {
                        val type = when {
                            capabilities == null || network == null -> ProfileNetwork.Offline
                            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> ProfileNetwork.Wifi
                            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ProfileNetwork.Mobile
                            else -> ProfileNetwork.Other
                        }
                        owner.link.value = ProfileLink(type, network?.networkHandle ?: -1L,
                            if (type == ProfileNetwork.Wifi) capabilities?.let { readWifiName(service, it) } else null,
                            capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true, network, monitor.revision,
                            wifiSuspect = monitor.wifiNeedsHealthCheck())
                    }
                }
            },
        )
        networkMonitor = monitor
        if (session != null) {
            smartEngineJob = smartEngineScope.launch {
                launch {
                    for (event in session.physicalEvents) session.engine.recordNetwork(event)
                }
                combine(session.link, session.settings) { link, revision -> link to revision }
                    .collectLatest { (link, revision) ->
                        delay(1_000L)
                        if (currentConfig?.strictChainGuids != null) return@collectLatest
                        session.engine.evaluate(link) {
                            smartSession === session && networkMonitor === monitor && pendingCoreStop() == null &&
                                session.link.value.sameUpstream(link) && session.settings.value == revision &&
                                link.upstreamRevision == monitor.revision
                        }
                    }
            }
        }
        monitor.register()
    }

    private fun readVpnProtection(service: VpnService): VpnProtection {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return VpnProtection(null, null)
        return try {
            VpnProtection(service.isAlwaysOn, service.isLockdownEnabled)
        } catch (error: RuntimeException) {
            LogUtil.w(AppConfig.TAG, "SmartHandover could not read Android VPN protection", error)
            VpnProtection(null, null)
        }
    }

    private suspend fun switchProfile(
        service: VpnService, monitor: NetworkMonitor, guid: String, link: ProfileLink, requireLockdown: Boolean,
        expectedMode: com.v2ray.ang.ui.mobile.main.ProfileMode, current: () -> Boolean,
    ): SmartSwitchResult {
        val token = LauncherManager.manualStopToken()
        fun blocked(): com.v2ray.ang.vm.SmartJournalFailure? {
            val saved = ConnectionProfilesStorage.decode(
                MmkvManager.decodeSettingsString(AppConfig.PREF_CONNECTION_PROFILES)
            )
            return smartSwitchBlock(
                held = LauncherManager.automationHeld() || LauncherManager.manualStopToken() != token,
                paused = VpnPause.current() != null,
                requireLockdown = requireLockdown,
                protection = readVpnProtection(service),
                current = current() && networkMonitor === monitor &&
                    monitor.matchesUpstream(link.physicalNetwork, link.upstreamRevision),
                stopping = pendingCoreStop() != null,
                hasTunnel = currentVpnInterface != null,
                restarting = restartJob?.isActive == true,
                savedProtectionMode = saved.requireLockdown,
                expectedMode = expectedMode,
                savedMode = saved.mode,
            )
        }
        return healthLock.withLock {
            try {
                coreTransition.handover(
                    blocked = ::blocked,
                    tunnel = { currentVpnInterface },
                    stopOldCore = {
                        isReloading = true
                        smartHealthScope.coroutineContext.cancelChildren()
                        connectionTestScope.coroutineContext.cancelChildren()
                        doctorTransport = null
                        doctorProfileGuid = null
                        if (isRunning()) coreController.stopLoop()
                    },
                    launch = { tun, canStart -> launchCore(service, tun, isReload = true, target = guid, canStart = canStart) },
                    commit = {
                        MmkvManager.setSelectServer(guid)
                        publishNewSession(service, guid)
                        LogUtil.i(AppConfig.TAG, "SmartHandover commit rev=${link.upstreamRevision} transport=${link.network} targetLoaded=${currentProfileGuid == guid}")
                    },
                    finish = { isReloading = false },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.w(AppConfig.TAG, "SmartHandover launch-failed rev=${link.upstreamRevision} transport=${link.network} error=${error.javaClass.simpleName}")
                SmartSwitchResult.Failed
            }
        }
    }

    /**
     * Restarts the core in place after the upstream network changed: the service, the notification
     * and the VPN interface all stay up, so nothing of this is visible.
     *
     * The config is rebuilt on purpose, outbound server domains are resolved while building it and
     * an address resolved on a network that is gone can be unusable on the new one.
     *
     * @return True if the core is running again.
     */
    private suspend fun reloadCore(
        monitor: NetworkMonitor?,
        allowStoppedVpnCore: Boolean = false,
        newSession: Boolean = false,
        current: () -> Boolean = { true },
    ): Boolean = coreTransition.reload(
        isCurrent = { current() && networkMonitor === monitor && pendingCoreStop() == null &&
            (isRunning() || (allowStoppedVpnCore && currentVpnInterface != null && currentProfileGuid != null)) },
    ) {
        val service = getService() ?: return@reload false

        try {
            val tunFd = currentVpnInterface

            isReloading = true
            smartHealthScope.coroutineContext.cancelChildren()
            doctorTransport = null
            doctorProfileGuid = null
            connectionTestScope.coroutineContext.cancelChildren()
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core reload start...")

            // The catalog selection can change independently of the daemon's live profile.
            val activeGuid = if (service is VpnService) currentProfileGuid ?: return@reload false else null
            if (activeGuid != null) LogUtil.i(AppConfig.TAG, "SmartHandover reload-active-profile storedSelectionMatches=${MmkvManager.getSelectServer() == activeGuid}")
            fun canStart() = current() && networkMonitor === monitor && pendingCoreStop() == null
            coreController.stopLoop()
            if (!launchCore(service, tunFd, isReload = true, target = activeGuid, canStart = ::canStart)) return@reload false

            if (newSession && activeGuid != null) publishNewSession(service, activeGuid)
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core reload finished")
            true
        } catch (e: Exception) {
            val message = e.message?.takeUnless { it.isBlank() } ?: e.javaClass.simpleName
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to reload core: $message", e)
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, message)
            false
        } finally {
            isReloading = false
        }
    }

    /**
     * Queries and resets all outbound traffic counters in one core call.
     * Go side format: tag,direction,value;tag,direction,value;
     */
    fun queryAllOutboundTrafficStats(): List<OutboundTrafficStat> {
        // The stats manager is gone once the core stops, querying it then reaches into freed state.
        if (!isRunning()) return emptyList()

        val payload = coreController.queryAllOutboundTrafficStats()

        val result = ArrayList<OutboundTrafficStat>()

        payload.split(';').forEach { entry ->
            if (entry.isBlank()) return@forEach

            val parts = entry.split(',', limit = 3)
            if (parts.size != 3) return@forEach

            val value = parts[2].toLongOrNull() ?: return@forEach

            result.add(
                OutboundTrafficStat(
                    tag = parts[0],
                    direction = parts[1],
                    value = value,
                )
            )
        }
//        LogUtil.d(AppConfig.TAG, "Queried outbound traffic stats: $result")
        return result
    }

    private fun DoctorSample.toSmartProbe(): SmartProbe = when {
        latency != null -> SmartProbe.Healthy
        failure == ProbeFailure.Dns -> SmartProbe.Dns
        failure == ProbeFailure.Unreachable -> SmartProbe.Server
        else -> SmartProbe.Request
    }

    private suspend fun measureHandoverHealth(): SmartProbeCheck {
        var stage: SmartProbeStage? = null
        var started: Long? = null
        val sample = sampleHealth(fresh = true, allowFixed = true,
            onStage = { stage = it }, onRequestStart = { started = SystemClock.elapsedRealtime() })
        val outcome = stage ?: when (sample?.stage) {
            com.v2ray.ang.dto.DoctorStage.Dns -> SmartProbeStage.Dns
            com.v2ray.ang.dto.DoctorStage.Tcp -> SmartProbeStage.Tcp
            com.v2ray.ang.dto.DoctorStage.Tls -> SmartProbeStage.Tls
            com.v2ray.ang.dto.DoctorStage.Https -> SmartProbeStage.Http
            com.v2ray.ang.dto.DoctorStage.Timeout -> SmartProbeStage.Timeout
            null -> if (sample?.latency != null) SmartProbeStage.Available else SmartProbeStage.Transport
        }
        val elapsed = started?.let { SystemClock.elapsedRealtime() - it }
        return SmartProbeCheck(sample?.toSmartProbe(), SmartProbeDiagnostic(outcome, elapsed))
    }

    // Both consumers use the same active native probe, with a short cache to avoid overlapping tests.
    private suspend fun sampleHealth(
        fresh: Boolean, allowFixed: Boolean = false, onStage: (SmartProbeStage) -> Unit = {},
        onRequestStart: () -> Unit = {},
    ): DoctorSample? = healthLock.withLock {
        if (!isRunning() || isReloading) {
            onStage(SmartProbeStage.CoreNotReady)
            return@withLock null
        }
        val session = runningSession
        val fixed = smartHttpsTransport.takeIf { allowFixed }
        if (session == null || session.serverGuid != currentProfileGuid) return@withLock null
        if (!smartRouteVerified && fixed == null) {
            onStage(SmartProbeStage.RouteNotProven)
            return@withLock null
        }
        val now = SystemClock.elapsedRealtime()
        val recent = cachedHealth
        if (!fresh && recent != null && recent.second.latency != null && now - recent.first <= 15_000) return@withLock recent.second
        onRequestStart()
        val measured = if (fixed != null) fixed.checkSmartHttps(onStage) ?: return@withLock null else try {
            val latency = coreController.measureDelay(AppConfig.DELAY_TEST_URL)
            DoctorSample(System.currentTimeMillis(), latency.takeIf { it >= 0 },
                ProbeFailure.Other.takeIf { latency < 0 })
        } catch (error: Exception) {
            val text = error.message.orEmpty().lowercase(java.util.Locale.ROOT)
            val failure = when {
                "no such host" in text || "dns" in text -> ProbeFailure.Dns
                "connection refused" in text || "no route to host" in text -> ProbeFailure.Unreachable
                "tls" in text || "x509" in text -> ProbeFailure.Tls
                "timeout" in text || "deadline exceeded" in text -> ProbeFailure.Timeout
                else -> ProbeFailure.Other
            }
            val stage = when (com.v2ray.ang.dto.proxyFailure(text)) {
                com.v2ray.ang.dto.PingFailure.Dns -> com.v2ray.ang.dto.DoctorStage.Dns
                com.v2ray.ang.dto.PingFailure.Tcp -> com.v2ray.ang.dto.DoctorStage.Tcp
                com.v2ray.ang.dto.PingFailure.Tls -> com.v2ray.ang.dto.DoctorStage.Tls
                com.v2ray.ang.dto.PingFailure.Http -> com.v2ray.ang.dto.DoctorStage.Https
                com.v2ray.ang.dto.PingFailure.Timeout -> com.v2ray.ang.dto.DoctorStage.Timeout
                com.v2ray.ang.dto.PingFailure.Unverified -> null
            }
            DoctorSample(System.currentTimeMillis(), failure = failure, stage = stage)
        }
        kotlin.coroutines.coroutineContext.ensureActive()
        if (runningSession !== session || currentProfileGuid != session.serverGuid || !isRunning() || isReloading) return@withLock null
        cachedHealth = SystemClock.elapsedRealtime() to measured
        measured
    }

    private fun checkSmartHealth(service: Service, requestId: String) {
        if (service !is VpnService || requestId.isBlank() || smartHealthJob?.isActive == true) return
        smartHealthJob = smartHealthScope.launch {
            if (isReloading) return@launch
            val sample = sampleHealth(fresh = false, allowFixed = true)
            val result = when {
                !isRunning() -> "server"
                sample == null -> "unknown"
                sample.latency != null -> "ok"
                sample.failure == ProbeFailure.Dns -> "dns"
                sample.failure == ProbeFailure.Unreachable -> "server"
                else -> "request"
            }
            ensureActive()
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_SMART_HEALTH_RESULT, result, requestId)
        }
    }

    private data class MultihopProbe(
        val route: MultihopDiagnostics.Route,
        val entry: ServiceCheckTransport?,
        val chain: ServiceCheckTransport?,
    )

    private var multihopProbe: MultihopProbe? = null
    private var multihopJob: kotlinx.coroutines.Job? = null

    private fun runMultihopDiagnostics(): Boolean {
        val session = runningSession ?: return false
        if (!isRunning() || isReloading || currentConfig?.strictChainGuids == null || multihopJob?.isActive == true) return false
        val probe = multihopProbe ?: return false
        MultihopDiagnostics.store(probe.route.summary + "\nManual diagnostics in progress")
        multihopJob = smartHealthScope.launch {
            val report = buildString {
                appendLine("Multihop diagnostic · ${java.util.Date()}")
                appendLine(probe.route.summary)
                appendLine("TUN descriptor: ${currentVpnInterface?.fileDescriptor?.valid() == true}")
                appendLine("Smart Connect: suspended for this strict Multihop session")
                suspend fun result(transport: ServiceCheckTransport?): String {
                    if (transport == null) return "loopback unavailable"
                    var stage: SmartProbeStage? = null
                    val sample = transport.checkSmartHttps { stage = it }
                    return sample?.latency?.let { "HTTPS OK ($it ms)" }
                        ?: "HTTPS unconfirmed (${stage?.name ?: sample?.stage?.name ?: "unknown"})"
                }
                appendLine("Entry-only diagnostic: ${result(probe.entry)}")
                appendLine("Full chain (entry + exit): ${result(probe.chain)}")
                val egress = probe.chain?.egress()
                appendLine("Full-chain public IPv4: ${egress?.ipv4 ?: "unavailable"}")
                appendLine("Full-chain public IPv6: ${egress?.ipv6 ?: "unavailable"}")
                appendLine("Full-chain diagnostic DNS (DoH lookup): ${if (egress?.dns == true) "answered" else "unconfirmed"}")
                appendLine("Diagnostic DoH is separate from Android client DNS.")
                appendLine("A failed chain probe cannot distinguish the exit from the entry-to-exit link.")
            }
            ensureActive()
            if (runningSession === session && !isReloading && isRunning() && multihopProbe === probe) {
                MultihopDiagnostics.store(report)
            }
        }
        return true
    }

    private fun createDoctorTransport(config: String): ServiceCheckTransport? {
        val port = SettingsManager.getHttpPort()
        val custom = currentConfig?.configType == com.v2ray.ang.enums.EConfigType.CUSTOM
        if (!Utils.isXray() || !canUseDiagnosticProxy(config, port, custom)) return null
        val username = SettingsManager.getSocksUsername()
        val password = SettingsManager.getSocksPassword()
        return ServiceCheckTransport(port, if (username != null && password != null) Credentials.basic(username, password) else null)
    }

    private fun checkDoctor(
        service: Service,
        mode: DoctorRequest,
        id: String,
        serviceRequest: DoctorServiceRequest?,
    ): Boolean {
        if (service !is VpnService || id.length != 36 || doctorJob?.isActive == true || isReloading) return false
        if (mode == DoctorRequest.Services && (serviceRequest == null || serviceRequest.guid != doctorProfileGuid)) return false
        doctorRequestId = id
        doctorJob = smartHealthScope.launch {
            val descriptor = currentVpnInterface
            val running = isRunning()
            val tun = descriptor?.fileDescriptor?.valid() == true
            val transport = doctorTransport
            val custom = currentConfig?.configType == com.v2ray.ang.enums.EConfigType.CUSTOM
            val snapshot = DoctorProbe(System.currentTimeMillis(), running, tun,
                hasVpnLockdown(service).takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q }, smartRouteVerified && !custom,
                transportAvailable = running && tun && transport != null, customConfiguration = custom)
            if (!running || !tun) {
                MessageHelper.sendMsg2UI(service, AppConfig.MSG_DOCTOR_RESULT, snapshot, id)
                return@launch
            }
            val result = coroutineScope {
                val extra = async { if (mode == DoctorRequest.Quick || mode == DoctorRequest.Deep) transport?.egress() else null }
                val services = async {
                    if (transport == null) return@async emptyMap()
                    val targets = when (mode) {
                        DoctorRequest.Deep -> ServiceCatalog.defaults
                        DoctorRequest.Services -> {
                            val ids = serviceRequest?.ids.orEmpty()
                            if (ids.isEmpty()) return@async emptyMap()
                            val layout = ServiceLayoutStorage.decode(MmkvManager.decodeSettingsString(AppConfig.PREF_SERVICE_LAYOUT))
                            layout.all.filter { it.id in ids }
                        }
                        else -> return@async emptyMap()
                    }
                    val workers = Semaphore(3)
                    targets.map { entry ->
                        async {
                            entry.id to workers.withPermit {
                                try {
                                    transport.check(entry)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    LogUtil.w(AppConfig.TAG, "Doctor service check ${entry.id}: ${error.javaClass.simpleName}")
                                    ServiceCheckResult(ServiceAvailability.Unavailable, System.currentTimeMillis(),
                                        issue = ServiceIssue.Transport)
                                }
                            }
                        }
                    }.awaitAll().toMap()
                }
                val samples = if (mode == DoctorRequest.Services || custom) emptyList() else {
                    List(if (mode == DoctorRequest.Deep || mode == DoctorRequest.Latency) 3 else 1) { index ->
                        sampleHealth(fresh = index > 0)
                    }.filterNotNull()
                }
                snapshot.copy(samples = samples, egress = extra.await(), services = services.await())
            }
            ensureActive()
            if (descriptor === currentVpnInterface && !isReloading && isRunning()) {
                MessageHelper.sendMsg2UI(service, AppConfig.MSG_DOCTOR_RESULT, result, id)
            }
        }
        return true
    }

    internal fun cancelSmartHealth(service: Service) {
        if (getService() === service) smartHealthScope.coroutineContext.cancelChildren()
        if (doctorOwner?.get() === service) {
            doctorOwner = null
            doctorRequestId = null
            try {
                service.unregisterReceiver(doctorReceiver)
            } catch (error: IllegalArgumentException) {
                LogUtil.w(AppConfig.TAG, "VPN diagnostics receiver cleanup", error)
            }
        }
    }

    private class DoctorReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val service = doctorOwner?.get() ?: return
            val message = intent ?: return
            when (message.getIntExtra("key", 0)) {
                MultihopDiagnostics.COMMAND -> {
                    if (isOrderedBroadcast && runMultihopDiagnostics()) resultCode = Activity.RESULT_OK
                }
                AppConfig.MSG_DOCTOR_PROBE -> {
                    val payload = message.getStringExtra("content")
                    val services = DoctorServiceRequest.decode(payload)
                    val mode = if (services != null) DoctorRequest.Services else DoctorRequest.entries.firstOrNull { it.name == payload }
                    val id = message.getStringExtra(MessageHelper.EXTRA_REQUEST_ID).orEmpty()
                    if (isOrderedBroadcast && mode != null && checkDoctor(service, mode, id, services)) resultCode = Activity.RESULT_OK
                }
                AppConfig.MSG_DOCTOR_CANCEL -> {
                    if (doctorRequestId == message.getStringExtra("content")) doctorJob?.cancel()
                }
            }
        }
    }

    /**
     * Measures the connection delay for the current V2Ray configuration.
     * Tests with primary URL first, then falls back to alternative URL if needed.
     * Also fetches remote IP information if the delay test was successful.
     */
    private fun measureV2rayDelay(requestId: String, fromNotification: Boolean = false) {
        val service = getService() ?: return
        val config = currentConfig
        if (!isRunning() || isReloading || pendingCoreStop() != null) {
            if (!fromNotification) MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
            return
        }
        if (fromNotification && connectionTestJob?.isActive == true) return
        if (fromNotification) NotificationManager.onPingStarted()

        connectionTestScope.coroutineContext.cancelChildren()
        connectionTestJob = connectionTestScope.launch {
            var time = -1L
            var errorStr = ""

            try {
                time = healthLock.withLock { coreController.measureDelay(SettingsManager.getDelayTestUrl()) }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to measure delay", e)
                errorStr = e.message?.substringAfter("\":").orEmpty()
            }
            if (time == -1L) {
                ensureActive()
                try {
                    time = healthLock.withLock { coreController.measureDelay(SettingsManager.getDelayTestUrl(true)) }
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to measure delay", e)
                    errorStr = e.message?.substringAfter("\":").orEmpty()
                }
            }

            ensureActive()
            val initialResult = ConnectionTestResult(
                delayMillis = time,
                routeVerified = smartRouteVerified,
                errorMessage = errorStr,
                country = null,
                ipAddress = null,
            )
            withContext(Dispatchers.Main.immediate) {
                if (isRunning() && !isReloading && currentConfig === config) {
                    NotificationManager.recordConnectionTest(initialResult)
                    if (fromNotification) NotificationManager.onPingFinished(time)
                    else MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_RESULT, initialResult, requestId)
                } else {
                    if (!fromNotification) MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
                    return@withContext
                }
            }

            if (time >= 0 && !fromNotification) {
                val endpoint = SpeedtestManager.getRemoteIPInfo()
                if (endpoint != null && (endpoint.country != null || endpoint.ipAddress != null)) {
                    ensureActive()
                    val fullResult = initialResult.copy(
                        country = endpoint.country,
                        ipAddress = endpoint.ipAddress,
                    )
                    withContext(Dispatchers.Main.immediate) {
                        if (isRunning() && !isReloading && currentConfig === config) {
                            NotificationManager.recordConnectionTest(fullResult)
                            MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_RESULT, fullResult, requestId)
                        }
                    }
                }
            }
        }.also { probe ->
            probe.invokeOnCompletion { cause ->
                if (fromNotification && cause != null && currentConfig === config) {
                    NotificationManager.onPingFinished(-1L)
                } else if (!fromNotification && cause is CancellationException) {
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
                }
            }
        }
    }

    /**
     * Gets the current service instance.
     * @return The current service instance, or null if not available.
     */
    private fun getService(): Service? {
        return serviceControl?.get()?.getService()
    }

    /**
     * Core callback handler implementation for handling V2Ray core events.
     * Handles startup, shutdown, socket protection, and status emission.
     */
    private class CoreCallback : CoreCallbackHandler {
        /**
         * Called when V2Ray core starts up.
         * @return 0 for success, any other value for failure.
         */
        override fun startup(): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback startup")
            return 0
        }

        /**
         * Called when V2Ray core shuts down.
         * @return 0 for success, any other value for failure.
         */
        override fun shutdown(): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback shutdown")
            return 0
        }

        /**
         * Called when V2Ray core emits status information.
         * @param l Status code.
         * @param s Status message.
         * @return Always returns 0.
         */
        override fun onEmitStatus(l: Long, s: String?): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback onEmitStatus $s")
            return 0
        }
    }

    /**
     * Process finder implementation for Xray core.
     * Uses ConnectivityManager to find the owning UID of a connection based on network parameters.
     */
    private class XrayProcessFinder(context: Context) : ProcessFinder {
        private val cm: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)

        override fun findProcessByConnection(network: String, srcIP: String, srcPort: Long, destIP: String, destPort: Long): Long {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return -1L
            if (cm == null) return -1L
            val proto = when (network) {
                "tcp" -> OsConstants.IPPROTO_TCP
                "udp" -> OsConstants.IPPROTO_UDP
                else -> return -1L
            }

            if (destIP.isBlank() || destPort == 0L) {
                LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to :$destPort, (no dest)")
                return -1L
            }

            return try {
                val uid = cm.getConnectionOwnerUid(
                    proto,
                    InetSocketAddress(srcIP, srcPort.toInt()),
                    InetSocketAddress(destIP, destPort.toInt())
                ).toLong()
                LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to $destIP:$destPort, uid=$uid")
                //LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to $destIP:$destPort, uid=$uid,${PackageUidResolver.uidToPackageName(uid.toString())}")

                uid
            } catch (_: Exception) {
                -1L
            }
        }
    }

    /**
     * Broadcast receiver for handling messages sent to the service.
     * Handles registration, service control, and screen events.
     */
    private class ReceiveMessageHandler : BroadcastReceiver() {
        /**
         * Handles received broadcast messages.
         * Processes service control messages and screen state changes.
         * @param ctx The context in which the receiver is running.
         * @param intent The intent being received.
         */
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val serviceControl = serviceControl?.get() ?: return
            when (intent?.getIntExtra("key", 0)) {
                AppConfig.MSG_REGISTER_CLIENT -> {
                    smartSession?.engine?.replayStatus()
                    if (serviceControl.getService() is VpnService) VpnStopTimer.publish(serviceControl.getService())
                    if (isRunning() || (smartSession != null && currentVpnInterface != null && pendingCoreStop() == null)) {
                        val content = runningSession ?: ""
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_RUNNING, content)
                    } else {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_NOT_RUNNING, "")
                    }
                }

                AppConfig.MSG_UNREGISTER_CLIENT -> {
                    // nothing to do
                }

                AppConfig.MSG_STATE_START -> {
                    // nothing to do
                }

                AppConfig.MSG_MULTIHOP_STOP -> {
                    val service = serviceControl.getService() as? VpnService ?: return
                    val requested = androidx.core.content.IntentCompat.getSerializableExtra(intent, "content", VpnSession::class.java)
                    if (requested?.permitsMultihopStop(
                            runningSession, currentProfileGuid, currentConfig?.strictChainGuids != null,
                        ) != true
                    ) return
                    restartJob?.cancel()
                    VpnPause.cancel(service)
                    serviceControl.stopService()
                }

                AppConfig.MSG_STATE_STOP -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Stop service")
                    LauncherManager.recordManualStop()
                    restartJob?.cancel()
                    val service = serviceControl.getService()
                    if (service is VpnService) VpnPause.cancel(service)
                    if (service is VpnService) MessageHelper.sendMsg2UI(service, AppConfig.MSG_PROFILE_MANUAL_STOP, "")
                    serviceControl.stopService()
                }

                AppConfig.MSG_VPN_RECONNECT_ACTIVE -> {
                    val service = serviceControl.getService() as? VpnService ?: return
                    val requested = androidx.core.content.IntentCompat.getSerializableExtra(intent, "content", VpnSession::class.java)
                    val token = LauncherManager.manualStopToken()
                    val monitor = networkMonitor
                    fun current() = requested?.permitsReconnect(
                        runningSession, currentProfileGuid, LauncherManager.manualStopToken() == token,
                    ) == true && getService() === service &&
                        currentVpnInterface != null && VpnPause.current() == null && pendingCoreStop() == null
                    if (!isOrderedBroadcast || !current() || !isRunning() || isReloading ||
                        reconnectJob?.isActive == true || restartJob?.isActive == true
                    ) return
                    reconnectJob = restartScope.launch {
                        val restarted = healthLock.withLock {
                            reloadCore(monitor, newSession = true) { current() && restartJob?.isActive != true }
                        }
                        if (!restarted) withContext(Dispatchers.Main.immediate) {
                            if (current() && !isRunning() && restartJob?.isActive != true) serviceControl.stopService()
                        }
                    }
                    resultCode = Activity.RESULT_OK
                }

                AppConfig.MSG_VPN_STOP_TIMER -> {
                    val service = serviceControl.getService() as? VpnService ?: return
                    if (!isOrderedBroadcast) return
                    val minutes = intent.getIntExtra("content", -1)
                    if (minutes == 0) {
                        VpnStopTimer.cancel(service)
                        resultCode = Activity.RESULT_OK
                    } else if (currentVpnInterface != null && isRunningOrReloading() &&
                        pendingCoreStop() == null && VpnPause.current() == null && VpnStopTimer.schedule(service, minutes)
                    ) resultCode = Activity.RESULT_OK
                }

                AppConfig.MSG_VPN_PAUSE -> {
                    val service = serviceControl.getService() as? VpnService ?: return
                    val guid = runningSession?.serverGuid ?: return
                    if (currentVpnInterface == null || pendingCoreStop() != null) return
                    if (VpnPause.begin(service, guid, intent.getIntExtra("content", -1))) {
                        LauncherManager.recordManualStop()
                        restartJob?.cancel()
                        MessageHelper.sendMsg2UI(service, AppConfig.MSG_PROFILE_MANUAL_STOP, "")
                        serviceControl.stopService()
                    }
                }

                AppConfig.MSG_VPN_NOTIFICATION_PING -> {
                    if (serviceControl.getService() is VpnService) measureV2rayDelay("", fromNotification = true)
                }

                AppConfig.MSG_BATTERY_VPN_STATUS -> {
                    val vpn = serviceControl.getService() as? VpnService ?: return
                    if (isOrderedBroadcast && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        currentVpnInterface != null && pendingCoreStop() == null && isRunning()
                    ) {
                        try {
                            resultCode = BatteryVpnStatus.encode(vpn.isAlwaysOn, vpn.isLockdownEnabled)
                        } catch (error: RuntimeException) {
                            LogUtil.w(AppConfig.TAG, "VPN battery status read failed", error)
                        }
                    }
                }

                AppConfig.MSG_PROFILE_WIFI_PERMISSION_CHANGED -> {
                    networkMonitor?.refreshWifiIdentity()
                }

                AppConfig.MSG_PROFILE_SETTINGS_CHANGED -> {
                    val session = smartSession ?: return
                    val requested = intent.getStringExtra("content").orEmpty().split('|', limit = 2)
                    val expectedProtection = requested.first().toBooleanStrictOrNull()
                    val expectedMode = com.v2ray.ang.ui.mobile.main.ProfileMode.entries
                        .firstOrNull { it.name == requested.getOrNull(1) }
                    if (!isOrderedBroadcast || expectedProtection == null) {
                        session.settings.update { it + 1 }
                    } else {
                        val owner = smartEngineJob ?: return
                        val pending = goAsync()
                        smartEngineScope.launch(owner) {
                            if (session.engine.settingsSaved(expectedProtection, session.link.value, expectedMode) {
                                    if (smartSession !== session || pendingCoreStop() != null) false
                                    else {
                                        session.settings.update { it + 1 }
                                        true
                                    }
                                }) pending.resultCode = Activity.RESULT_OK
                        }.invokeOnCompletion { pending.finish() }
                    }
                }

                AppConfig.MSG_PROFILE_PROTECTION -> {
                    if (isOrderedBroadcast && currentVpnInterface != null && hasVpnLockdown(serviceControl.getService())) {
                        resultCode = Activity.RESULT_OK
                    }
                }

                AppConfig.MSG_STATE_RESTART, AppConfig.MSG_PROFILE_RESTART -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Restart service")
                    val profileSwitch = intent.getIntExtra("key", 0) == AppConfig.MSG_PROFILE_RESTART
                    val service = serviceControl.getService()
                    if (service is VpnService && VpnPause.current() != null) return
                    val target = if (profileSwitch) intent.getStringExtra("content") else null
                    val stopToken = if (profileSwitch) intent.getStringExtra(MessageHelper.EXTRA_REQUEST_ID) else null
                    if (profileSwitch && (LauncherManager.automationHeld() || !isOrderedBroadcast || target.isNullOrBlank() || currentVpnInterface == null ||
                            stopToken == null || LauncherManager.manualStopToken() != stopToken || !hasVpnLockdown(service))
                    ) return
                    if (!profileSwitch && isOrderedBroadcast) resultCode = Activity.RESULT_OK
                    if (restartJob?.isActive == true) return

                    val restartToken = LauncherManager.manualStopToken()
                    val pendingResult = goAsync()
                    restartJob = restartScope.launch {
                        try {
                            if (target != null) {
                                if (MmkvManager.readCatalogIndex("", listOf(target))[target] == null ||
                                    currentVpnInterface == null ||
                                    !hasVpnLockdown(service)
                                ) return@launch
                                pendingResult.resultCode = Activity.RESULT_OK
                            }
                            ensureActive()
                            if (stopToken != null && LauncherManager.manualStopToken() != stopToken) return@launch
                            val shutdown = withContext(Dispatchers.Main.immediate) {
                                serviceControl.stopService()
                                pendingCoreStop()
                            }
                            if (shutdown != null) {
                                shutdown.join()
                                if (shutdown.isCancelled) return@launch
                            } else if (service !is VpnService) {
                                // Proxy and root stop the core from onDestroy.
                                delay(500L)
                                pendingCoreStop()?.join()
                            }
                            withContext(Dispatchers.Main.immediate) {
                                if (LauncherManager.manualStopToken() == restartToken &&
                                    (!profileSwitch || !LauncherManager.automationHeld()) &&
                                    (target == null || hasVpnLockdown(service))
                                ) {
                                    preserveManualSelection = !profileSwitch && service is VpnService
                                    LauncherManager.startService(service, target, stopToken)
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            LogUtil.e(AppConfig.TAG, "Failed to restart VPN for connection profile", error)
                        }
                    }.also { job -> job.invokeOnCompletion { pendingResult.finish() } }
                }

                AppConfig.MSG_SMART_HEALTH -> {
                    if (pendingCoreStop() == null) {
                        checkSmartHealth(serviceControl.getService(), intent.getStringExtra("content").orEmpty())
                    }
                }

                AppConfig.MSG_MEASURE_DELAY -> {
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_OK
                    measureV2rayDelay(intent.getStringExtra("content").orEmpty())
                }
            }

            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen off")
                    NotificationManager.stopSpeedNotification()
                }

                Intent.ACTION_SCREEN_ON -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen on")
                    NotificationManager.startSpeedNotification()
                }
            }
        }
    }
}
