package com.v2ray.ang.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Network
import android.net.ProxyInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.StrictMode
import com.v2ray.ang.AppConfig
import com.v2ray.ang.AppConfig.LOOPBACK
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.contracts.ServiceControl
import com.v2ray.ang.contracts.Tun2SocksControl
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.core.MultihopDiagnostics
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.NotificationManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.root.RootLanSharing
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.lang.ref.SoftReference
import java.util.concurrent.atomic.AtomicBoolean

@SuppressLint("VpnServicePolicy")
class CoreVpnService : VpnService(), ServiceControl {
    private var mInterface: ParcelFileDescriptor? = null
    @Volatile
    private var isRunning = false
    private var tun2SocksService: Tun2SocksControl? = null
    private val isStartingLock = AtomicBoolean(false)
    private val lifecycleScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var deferredStart: Job? = null
    private var lastStartId = 0
    private var shuttingDown = false

    internal fun isStartingConnection(): Boolean = isStartingLock.get() && !shuttingDown && !CoreServiceManager.isRunning()

    override fun onCreate() {
        super.onCreate()
        LogUtil.i(AppConfig.TAG, "StartCore-VPN: Service created")
        val policy = StrictMode.ThreadPolicy.Builder().permitAll().build()
        StrictMode.setThreadPolicy(policy)
        CoreServiceManager.serviceControl = SoftReference(this)
    }

    override fun onRevoke() {
        LogUtil.w(AppConfig.TAG, "StartCore-VPN: Permission revoked")
        VpnPause.cancel(this)
        stopAllService()
    }

//    override fun onLowMemory() {
//        stopV2Ray()
//        super.onLowMemory()
//    }

    override fun onDestroy() {
        lifecycleScope.cancel()
        if (mInterface != null) stopAllService() else CoreServiceManager.releaseUnusedRestoreLease(this)
        super.onDestroy()
        LogUtil.i(AppConfig.TAG, "StartCore-VPN: Service destroyed")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NotificationManager.ensureForeground()
        val resumeToken = intent?.getStringExtra(VpnPause.EXTRA_TOKEN)
        val multihopGuid = intent?.getStringExtra(LauncherManager.MULTIHOP_GUID_EXTRA)
        val pause = VpnPause.current()
        if (!VpnPauseState.permitsStart(pause, resumeToken)) {
            if (mInterface == null && deferredStart?.isActive != true) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        lastStartId = startId
        CoreServiceManager.pendingCoreStop()?.let { shutdown ->
            val startToken = LauncherManager.manualStopToken()
            deferredStart?.cancel()
            deferredStart = lifecycleScope.launch {
                shutdown.join()
                if (!shutdown.isCancelled && LauncherManager.manualStopToken() == startToken) {
                    onStartCommand(intent, flags, startId)
                } else {
                    resumeToken?.let { VpnPause.startFailed(this@CoreVpnService, it) }
                    stopSelfResult(startId)
                }
            }
            return START_NOT_STICKY
        }
        val autoToken = intent?.getStringExtra(LauncherManager.PROFILE_AUTO_TOKEN_EXTRA)
        if (autoToken != null && (LauncherManager.automationHeld() || autoToken != LauncherManager.manualStopToken())) {
            if (mInterface == null) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val stopToken = intent?.getStringExtra(LauncherManager.PROFILE_STOP_TOKEN_EXTRA)
        if (stopToken != null && (LauncherManager.manualStopToken() != stopToken ||
                Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !isLockdownEnabled)
        ) {
            if (mInterface == null) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (isRunning && CoreServiceManager.isRunningOrReloading()) {
            return if (CoreServiceManager.isRunning()) START_STICKY else START_NOT_STICKY
        }
        // Always-on VPN restarts from OS deliver intent.action == SERVICE_INTERFACE or null intent.
        // Reset any stuck start lock left by a killed process to allow setupVpnService() to run.
        val isSystemVpnStart = intent == null || intent.action == SERVICE_INTERFACE
        if (isSystemVpnStart) {
            unlockStart()
        }
        if (!CoreServiceManager.acquireRestoreLease(this)) {
            resumeToken?.let { VpnPause.startFailed(this, it) }
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (!tryLockStart()) {
            LogUtil.w(AppConfig.TAG, "StartCore-VPN: Start already in progress")
            return START_NOT_STICKY
        }
        if (multihopGuid != null && MmkvManager.decodeServerConfig(multihopGuid)?.strictChainGuids == null) {
            unlockStart()
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val resumeStopToken = resumeToken?.let { LauncherManager.manualStopToken() }
        if (pause != null) MmkvManager.setSelectServer(pause.server)
        MessageHelper.sendMsg2UI(this, AppConfig.MSG_VPN_CONNECTING, "")
        LogUtil.i(AppConfig.TAG, "StartCore-VPN: Service command received, systemVpnStart=$isSystemVpnStart")
        val strictChain = (multihopGuid ?: MmkvManager.getSelectServer())?.let(MmkvManager::decodeServerConfig)
            ?.strictChainGuids != null
        if (strictChain) MultihopDiagnostics.store("Multihop · establishing Android VPN interface")
        if (!setupVpnService(strictChain)) {
            if (strictChain) MultihopDiagnostics.store("Multihop · Android VPN interface setup failed")
            unlockStart()
            resumeToken?.let { VpnPause.startFailed(this, it) }
            MessageHelper.sendMsg2UI(this, AppConfig.MSG_STATE_START_FAILURE, "")
            // Stop service if setup fails to avoid infinite restart loops (START_STICKY)
            if (!shuttingDown) stopSelf()
            return START_NOT_STICKY
        }
        startSelectedVpn(multihopGuid)
        if (resumeToken != null) {
            if (!shuttingDown && CoreServiceManager.isRunning() &&
                VpnPause.current()?.token == resumeToken && LauncherManager.manualStopToken() == resumeStopToken
            ) {
                LauncherManager.allowAutomation()
                VpnPause.cancel(this, resumed = true)
            }
            else {
                if (CoreServiceManager.isRunning() &&
                    (VpnPause.current()?.token != resumeToken || LauncherManager.manualStopToken() != resumeStopToken)
                ) stopAllService()
                VpnPause.startFailed(this, resumeToken)
            }
        }
        return if (multihopGuid == null && !shuttingDown && CoreServiceManager.isRunning()) START_STICKY else START_NOT_STICKY
    }

    override fun getService(): Service {
        return this
    }

    override fun startService() = startSelectedVpn(null)

    private fun startSelectedVpn(multihopGuid: String?) {
        val descriptor = mInterface
        if (descriptor == null) {
            LogUtil.e(AppConfig.TAG, "StartCore-VPN: Interface not initialized")
            return
        }
        if (!CoreServiceManager.startCoreLoop(descriptor, multihopGuid)) {
            LogUtil.e(AppConfig.TAG, "StartCore-VPN: Failed to start core loop")
            stopAllService()
            return
        }

        // Start LAN sharing if enabled in settings
        RootLanSharing.startClientSharing(this)
    }

    override fun stopService() {
        stopAllService()
    }

    override fun vpnProtect(socket: Int): Boolean {
        return protect(socket)
    }

    override fun setUnderlyingNetworks(networks: Array<Network>?): Boolean {
        return super<VpnService>.setUnderlyingNetworks(networks)
    }

    override fun attachBaseContext(newBase: Context?) {
        val context = newBase?.let(AppLocaleManager::localizedContext)
        super.attachBaseContext(context)
    }

    /**
     * Sets up the VPN service.
     * Prepares the VPN and configures it if preparation is successful.
     */
    private fun setupVpnService(strictChain: Boolean): Boolean {
        val prepare = prepare(this)
        if (prepare != null) {
            LogUtil.e(AppConfig.TAG, "StartCore-VPN: Permission not granted")
            return false
        }

        if (configureVpnService(strictChain) != true) {
            LogUtil.e(AppConfig.TAG, "StartCore-VPN: Configuration failed")
            return false
        }

        runTun2socks()
        return true
    }

    /**
     * Configures the VPN service.
     * @return True if the VPN service was configured successfully, false otherwise.
     */
    private fun configureVpnService(strictChain: Boolean): Boolean {
        val builder = Builder()

        // Configure network settings (addresses, routing and DNS)
        configureNetworkSettings(builder, strictChain)

        // Configure app-specific settings (session name and per-app proxy)
        configurePerAppProxy(builder)

        // Close the old interface since the parameters have been changed
        try {
            mInterface?.close()
            mInterface = null
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "Failed to close old interface", e)
        }

        // Configure platform-specific features
        configurePlatformFeatures(builder)

        // Create a new interface using the builder and save the parameters
        try {
            mInterface = builder.establish()!!
            isRunning = true
            return true
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to establish VPN interface", e)
            stopAllService()
        }
        return false
    }

    /**
     * Configures the basic network settings for the VPN.
     * This includes IP addresses, routing rules, and DNS servers.
     *
     * @param builder The VPN Builder to configure
     */
    private fun configureNetworkSettings(builder: Builder, strictChain: Boolean) {
        val vpnConfig = SettingsManager.getCurrentVpnInterfaceAddressConfig()
        val bypassLan = !strictChain && SettingsManager.routingRulesetsBypassLan()

        // Configure IPv4 settings
        builder.setMtu(SettingsManager.getVpnMtu())
        builder.addAddress(vpnConfig.ipv4Client, 30)

        // Configure routing rules
        if (bypassLan) {
            AppConfig.ROUTED_IP_LIST.forEach {
                val addr = it.split('/')
                builder.addRoute(addr[0], addr[1].toInt())
            }
        } else {
            builder.addRoute("0.0.0.0", 0)
        }

        // Configure IPv6 if enabled
        if (MmkvManager.decodeSettingsBool(AppConfig.PREF_IPV6_ENABLED) == true) {
            builder.addAddress(vpnConfig.ipv6Client, 126)
            if (bypassLan) {
                builder.addRoute("2000::", 3) // Currently only 1/8 of total IPv6 is in use
                builder.addRoute("fc00::", 18) // Xray-core default FakeIPv6 Pool
            } else {
                builder.addRoute("::", 0)
            }
        }

        // Configure DNS servers
        //if (MmkvManager.decodeSettingsBool(AppConfig.PREF_LOCAL_DNS_ENABLED) == true) {
        //  builder.addDnsServer(PRIVATE_VLAN4_ROUTER)
        //} else {
        (if (strictChain) listOf(AppConfig.DNS_VPN) else SettingsManager.getVpnDnsServers()).forEach {
            if (Utils.isPureIpAddress(it)) {
                builder.addDnsServer(it)
            }
        }

        //builder.setSession(V2RayServiceManager.getRunningServerName())
    }

    /**
     * Configures platform-specific VPN features for different Android versions.
     *
     * @param builder The VPN Builder to configure
     */
    private fun configurePlatformFeatures(builder: Builder) {
        // Android Q (API 29) and above: Configure metering and HTTP proxy
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
            if (MmkvManager.decodeSettingsBool(AppConfig.PREF_APPEND_HTTP_PROXY)) {
                builder.setHttpProxy(ProxyInfo.buildDirectProxy(LOOPBACK, SettingsManager.getHttpPort()))
            }
        }
    }

    /**
     * Configures per-app proxy rules for the VPN builder.
     *
     * - If per-app proxy is not enabled, disallow the VPN service's own package.
     * - If no apps are selected, disallow the VPN service's own package.
     * - If bypass mode is enabled, disallow all selected apps (including self).
     * - If proxy mode is enabled, only allow the selected apps (excluding self).
     *
     * @param builder The VPN Builder to configure.
     */
    private fun configurePerAppProxy(builder: Builder) {
        val selfPackageName = BuildConfig.APPLICATION_ID

        // If per-app proxy is not enabled, disallow the VPN service's own package and return
        if (MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY) == false) {
            builder.addDisallowedApplication(selfPackageName)
            return
        }

        // If no apps are selected, disallow the VPN service's own package and return
        val apps = MmkvManager.decodeSettingsStringSet(AppConfig.PREF_PER_APP_PROXY_SET)
        if (apps.isNullOrEmpty()) {
            builder.addDisallowedApplication(selfPackageName)
            return
        }

        val bypassApps = MmkvManager.decodeSettingsBool(AppConfig.PREF_BYPASS_APPS)
        // Handle the VPN service's own package according to the mode
        if (bypassApps) apps.add(selfPackageName) else apps.remove(selfPackageName)

        apps.forEach {
            try {
                if (bypassApps) {
                    // In bypass mode, disallow the selected apps
                    builder.addDisallowedApplication(it)
                } else {
                    // In proxy mode, only allow the selected apps
                    builder.addAllowedApplication(it)
                }
            } catch (e: PackageManager.NameNotFoundException) {
                LogUtil.e(AppConfig.TAG, "StartCore-VPN: Failed to configure app", e)
            }
        }
    }

    /**
     * Runs the tun2socks process.
     * Starts the tun2socks process with the appropriate parameters.
     */
    private fun runTun2socks() {
        val descriptor = mInterface ?: return
        if (SettingsManager.isUsingHevTun()) {
            tun2SocksService = TProxyService(
                context = applicationContext,
                vpnInterface = descriptor,
                isRunningProvider = { isRunning },
                restartCallback = { if (isRunning) runTun2socks() }
            )
        } else {
            tun2SocksService = null
        }

        tun2SocksService?.startTun2Socks()
    }

    private fun stopAllService() {
        deferredStart?.cancel()
        if (shuttingDown) return
        shuttingDown = true
        isRunning = false
        val startToStop = lastStartId
        val tunnel = tun2SocksService
        tun2SocksService = null
        val descriptor = mInterface
        mInterface = null

        CoreServiceManager.stopCoreLoop(
            beforeStop = {
                try {
                    tunnel?.stopTun2Socks()
                } finally {
                    RootLanSharing.stopClientSharing(this)
                }
            },
            afterStop = {
                try {
                    descriptor?.close()
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-VPN: Failed to close interface during shutdown", e)
                } finally {
                    stopSelfResult(startToStop)
                    unlockStart()
                    // A newer start can reuse this service once the core and old tunnel are gone.
                    if (lastStartId != startToStop) shuttingDown = false
                }
            },
        )
    }

    fun tryLockStart(): Boolean {
        LogUtil.w(AppConfig.TAG, "StartCore-VPN: tryLockStart: ${isStartingLock.get()}")
        return isStartingLock.compareAndSet(false, true)
    }

    fun unlockStart() {
        isStartingLock.set(false)
        LogUtil.w(AppConfig.TAG, "StartCore-VPN: unlockStart")
    }
}
