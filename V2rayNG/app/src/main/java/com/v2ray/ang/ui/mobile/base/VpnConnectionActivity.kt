package com.v2ray.ang.ui.mobile.base

import android.net.VpnService
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.enums.PermissionType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.mobile.main.ConnectionTransition
import com.v2ray.ang.vm.MainViewModel

abstract class VpnConnectionActivity : HelperBaseComponentActivity() {
    protected abstract val connectionViewModel: MainViewModel

    private val requestVpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) startSelectedConnection()
        }

    protected fun prepareVpnConnection() {
        val permission = if (SettingsManager.isVpnMode()) VpnService.prepare(this) else null
        if (permission == null) startSelectedConnection() else requestVpnPermission.launch(permission)
    }

    private fun startSelectedConnection() {
        if (connectionViewModel.uiState.value.selectedGuid.isNullOrEmpty()) {
            toast(R.string.title_file_chooser)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            checkAndRequestPermission(PermissionType.ACCESS_LOCAL_NETWORK) {}
        }
        connectionViewModel.beginConnectionTransition(ConnectionTransition.Connecting)
        LauncherManager.allowAutomation()
        LauncherManager.startService(this)
    }
}
