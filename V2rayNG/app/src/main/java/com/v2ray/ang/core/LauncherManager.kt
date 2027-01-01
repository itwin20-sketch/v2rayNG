package com.v2ray.ang.core

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.root.RootManager
import com.v2ray.ang.service.CoreProxyOnlyService
import com.v2ray.ang.service.CoreRootService
import com.v2ray.ang.service.CoreVpnService
import com.v2ray.ang.service.VpnPause
import com.v2ray.ang.service.VpnPauseState
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import java.util.UUID

object LauncherManager {
    internal const val MULTIHOP_GUID_EXTRA = "relay_multihop_guid"

    internal fun startMultihop(context: Context, guid: String): Boolean {
        if (!SettingsManager.isVpnMode() || SettingsManager.isRootMode() || VpnPause.current() != null ||
            VpnService.prepare(context) != null || MmkvManager.decodeServerConfig(guid)?.strictChainGuids == null
        ) return false
        return runCatching { startContextService(context, multihopGuid = guid); true }.getOrElse {
            LogUtil.w(AppConfig.TAG, "Unable to start manual Multihop VPN", it)
            false
        }
    }

    internal fun stopMultihop(context: Context, session: com.v2ray.ang.dto.VpnSession) {
        MessageHelper.sendMsg2Service(context, AppConfig.MSG_MULTIHOP_STOP, session)
    }

    internal const val PROFILE_AUTO_TOKEN_EXTRA = "relay_profile_auto_token"
    internal const val PROFILE_STOP_TOKEN_EXTRA = "profile_stop_token"

    internal fun manualStopToken(): String =
        MmkvManager.decodeSettingsString(AppConfig.PREF_VPN_STOP_TOKEN).orEmpty()

    internal fun automationHeld() = MmkvManager.decodeSettingsBool(AppConfig.PREF_VPN_AUTOMATION_HELD, false)

    internal fun allowAutomation() {
        MmkvManager.encodeSettings(AppConfig.PREF_VPN_AUTOMATION_HELD, false)
    }

    internal fun recordManualStop() {
        MmkvManager.encodeSettings(AppConfig.PREF_VPN_AUTOMATION_HELD, true)
        if (!MmkvManager.encodeSettings(AppConfig.PREF_VPN_STOP_TOKEN, UUID.randomUUID().toString())) {
            LogUtil.w(AppConfig.TAG, "Failed to record manual VPN stop")
        }
    }

    fun startServiceFromToggle(context: Context): Boolean {
        if (resumeVpn(context)) return true
        if (MmkvManager.getSelectServer().isNullOrEmpty()) {
            context.toast(R.string.app_tile_first_use)
            return false
        }
        try {
            startContextService(context)
            allowAutomation()
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "LauncherManager: ${e.message}", e)
            context.toast(e.message ?: e.javaClass.simpleName)
            return false
        }
        return true
    }

    fun startService(context: Context, guid: String? = null) = startService(context, guid, null)

    internal fun startService(context: Context, guid: String?, stopToken: String?) {
        if (VpnPause.current() != null && SettingsManager.isVpnMode() && !SettingsManager.isRootMode()) return
        if (stopToken != null && (manualStopToken() != stopToken ||
                SettingsManager.isRootMode() || !SettingsManager.isVpnMode())
        ) return
        LogUtil.i(AppConfig.TAG, "LauncherManager: startService from ${context::class.java.simpleName}")

        if (guid != null) {
            MmkvManager.setSelectServer(guid)
        }

        try {
            startContextService(context, stopToken)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "LauncherManager: ${e.message}", e)
            context.toast(e.message ?: e.javaClass.simpleName)
        }
    }

    internal fun startProfileAutomatically(context: Context, token: String) {
        if (automationHeld() || token != manualStopToken() || VpnPause.current() != null ||
            !SettingsManager.isVpnMode() || SettingsManager.isRootMode()
        ) return
        try {
            startContextService(context, autoToken = token)
        } catch (exception: Exception) {
            LogUtil.w(AppConfig.TAG, "VPN profile automatic start failed", exception)
        }
    }

    fun stopService(context: Context) {
        recordManualStop()
        VpnPause.cancel(context)
        MessageHelper.sendMsg2Service(context, AppConfig.MSG_STATE_STOP, "")
    }

    fun resumeVpn(context: Context): Boolean {
        val state = VpnPause.current() ?: return false
        VpnPause.requestResume(context, state.token)
        return true
    }

    internal fun startPausedVpn(context: Context, state: VpnPauseState): Boolean {
        if (VpnPause.current()?.token != state.token || !SettingsManager.isVpnMode() || SettingsManager.isRootMode() ||
            VpnService.prepare(context) != null
        ) return false
        return try {
            startContextService(context, pause = state)
            true
        } catch (error: Exception) {
            LogUtil.w(AppConfig.TAG, "VPN pause resume could not start the service (${error.javaClass.simpleName})")
            false
        }
    }

    internal fun reconnectActiveVpn(context: Context, session: com.v2ray.ang.dto.VpnSession, onResult: (Boolean) -> Unit) {
        MessageHelper.sendMsg2ServiceForResult(context, AppConfig.MSG_VPN_RECONNECT_ACTIVE, session, onResult = onResult)
    }

    internal fun setVpnStopTimer(context: Context, minutes: Int, onResult: (Boolean) -> Unit) {
        MessageHelper.sendMsg2ServiceForResult(context, AppConfig.MSG_VPN_STOP_TIMER, minutes, onResult = onResult)
    }

    /** Restarts the active daemon without starting a stopped service. */
    fun restartService(context: Context) {
        MessageHelper.sendMsg2Service(context, AppConfig.MSG_STATE_RESTART, "")
    }

    /** Restarts the active daemon, or delegates to the caller's permission-aware start flow. */
    fun restartServiceOrStart(context: Context, startIfStopped: () -> Unit) {
        MessageHelper.sendMsg2ServiceForResult(context, AppConfig.MSG_STATE_RESTART, "") { handled ->
            if (!handled) startIfStopped()
        }
    }

    @Throws(Exception::class)
    private fun startContextService(context: Context, stopToken: String? = null, pause: VpnPauseState? = null, autoToken: String? = null,
        multihopGuid: String? = null,
    ) {
        // Note: isRunning check is removed here to avoid loading Native libraries in the UI process.
        // The check is performed in CoreServiceManager when the service starts in the daemon process.

        val guid = multihopGuid ?: pause?.server ?: MmkvManager.getSelectServer()
            ?: run {
                LogUtil.e(AppConfig.TAG, "LauncherManager: No server selected")
                error(context.getString(R.string.app_tile_first_use))
            }

        val config = MmkvManager.decodeServerConfig(guid)
            ?: run {
                LogUtil.e(AppConfig.TAG, "LauncherManager: Failed to decode server config")
                error(context.getString(R.string.toast_config_file_invalid))
            }

        if (!config.configType.isComplexType()
            && !Utils.isValidUrl(config.server)
            && !Utils.isPureIpAddress(config.server.orEmpty())
        ) {
            LogUtil.e(AppConfig.TAG, "LauncherManager: Invalid server configuration")
            error(context.getString(R.string.toast_config_file_invalid))
        }

        SettingsManager.refreshRuntimeSocksPort()

        if (config.insecure == true && config.pinnedCA256.isNullOrEmpty()) {
            context.toastError(R.string.toast_allow_insecure_deprecated)
            Utils.setClipboard(context, context.getString(R.string.toast_allow_insecure_deprecated))
        }

        if (MmkvManager.decodeSettingsBool(AppConfig.PREF_PROXY_SHARING)) {
            context.toast(R.string.toast_warning_pref_proxysharing_short)
        } else {
            context.toast(R.string.toast_services_start)
        }

        val isRootMode = SettingsManager.isRootMode()
        if (isRootMode && !RootManager.isRootAvailable()) {
            LogUtil.e(AppConfig.TAG, "LauncherManager: root mode requires root but none available")
            error(context.getString(R.string.toast_root_required))
        }

        if (stopToken != null && (isRootMode || !SettingsManager.isVpnMode())) return
        val intent = if (isRootMode) {
            LogUtil.i(AppConfig.TAG, "LauncherManager: Starting Root service")
            Intent(context.applicationContext, CoreRootService::class.java)
        } else if (SettingsManager.isVpnMode()) {
            LogUtil.i(AppConfig.TAG, "LauncherManager: Starting VPN service")
            Intent(context.applicationContext, CoreVpnService::class.java)
        } else {
            LogUtil.i(AppConfig.TAG, "LauncherManager: Starting Proxy service")
            Intent(context.applicationContext, CoreProxyOnlyService::class.java)
        }

        if (stopToken != null) intent.putExtra(PROFILE_STOP_TOKEN_EXTRA, stopToken)
        if (autoToken != null) intent.putExtra(PROFILE_AUTO_TOKEN_EXTRA, autoToken)
        if (pause != null) intent.putExtra(VpnPause.EXTRA_TOKEN, pause.token)
        if (multihopGuid != null) intent.putExtra(MULTIHOP_GUID_EXTRA, multihopGuid)

        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (e: SecurityException) {
            LogUtil.e(AppConfig.TAG, "LauncherManager: Missing permission to start foreground service", e)
            throw IllegalStateException(e.message ?: e.javaClass.simpleName, e)
        } catch (e: RuntimeException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e.javaClass.name == "android.app.ForegroundServiceStartNotAllowedException"
            ) {
                LogUtil.e(AppConfig.TAG, "LauncherManager: Foreground service start not allowed", e)
                throw IllegalStateException(e.message ?: e.javaClass.simpleName, e)
            }
            throw e
        }
    }
}
