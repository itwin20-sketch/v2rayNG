package com.v2ray.ang.ui.mobile

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.v2ray.ang.ui.mobile.compose.liquidOr
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.BatteryReadiness
import com.v2ray.ang.handler.BatteryStatus
import androidx.activity.viewModels
import com.v2ray.ang.ui.mobile.base.DockedSectionActivity
import com.v2ray.ang.ui.mobile.main.component.MainSection
import com.v2ray.ang.ui.mobile.main.component.SmartConnectBatterySettings
import com.v2ray.ang.vm.ConnectionProfilesViewModel
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.util.LogUtil

internal enum class BatterySettingsTarget { Optimization, App, Saver, Notifications }

internal fun <T> openFirstBatterySetting(candidates: Iterable<T>, open: (T) -> Boolean): Boolean =
    candidates.any(open)

class BatterySettingsActivity : DockedSectionActivity() {
    override val mainSection = MainSection.Settings
    private val profiles by viewModels<ConnectionProfilesViewModel> {
        ConnectionProfilesViewModel.Factory(application, connectionViewModel, editorOnly = true)
    }

    @Composable
    override fun SectionContent() {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        var status by remember { mutableStateOf(BatteryStatus()) }
        var missingScreen by remember { mutableStateOf(false) }
        LaunchedEffect(lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                status = BatteryStatus.readDevice(context)
            }
        }
        val open: (BatterySettingsTarget) -> Unit = { missingScreen = !openSettings(context, it) }
        val palette = glassPalette(LocalDarkTheme.current)
        Scaffold(contentWindowInsets = WindowInsets(0),
            topBar = { AppTopBar(stringResource(R.string.relay_battery), onBackClick = ::finish) }) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SmartConnectBatterySettings(profiles)
                Text(stringResource(R.string.relay_battery_intro), color = palette.secondary,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
                if (missingScreen) {
                    Text(stringResource(R.string.relay_battery_missing_screen), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                }
                BatteryCard(R.string.relay_battery_optimization, status.optimization, favorable = false,
                    R.string.relay_battery_optimization_info, R.string.relay_battery_exclusions) {
                    open(BatterySettingsTarget.Optimization)
                }
                BatteryCard(R.string.relay_battery_background, status.backgroundRestricted, favorable = false,
                    R.string.relay_battery_background_info, R.string.relay_battery_app_settings) {
                    open(BatterySettingsTarget.App)
                }
                BatteryCard(R.string.relay_battery_saver, status.saver, favorable = false,
                    R.string.relay_battery_saver_info, R.string.relay_battery_open_settings) {
                    open(BatterySettingsTarget.Saver)
                }
                BatteryCard(R.string.relay_battery_notifications, status.notifications, favorable = true,
                    R.string.relay_battery_notifications_info, R.string.relay_battery_open_settings) {
                    open(BatterySettingsTarget.Notifications)
                }
                if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
                    Surface(modifier = Modifier.liquidOr(palette, Modifier), shape = GlassCardShape,
                        color = if (palette.liquidOpacity != null) Color.Transparent else palette.surfaceTop) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.relay_battery_samsung), color = palette.foreground,
                                style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.relay_battery_samsung_steps), color = palette.secondary,
                                style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { open(BatterySettingsTarget.App) }) {
                                Text(stringResource(R.string.relay_battery_app_settings))
                            }
                        }
                    }
                }
                NavigationBarsSpacer()
            }
        }
    }

    private fun openSettings(context: Context, target: BatterySettingsTarget): Boolean {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        val candidates = when (target) {
            BatterySettingsTarget.Optimization -> listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), details)
            BatterySettingsTarget.App -> listOf(details)
            BatterySettingsTarget.Saver -> listOf(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
            BatterySettingsTarget.Notifications -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                listOf(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName), details)
            } else listOf(details)
        }
        return openFirstBatterySetting(candidates) { intent ->
            try {
                context.startActivity(intent)
                true
            } catch (error: ActivityNotFoundException) {
                LogUtil.w(AppConfig.TAG, "Battery settings screen unavailable for $target", error)
                false
            } catch (error: SecurityException) {
                LogUtil.w(AppConfig.TAG, "Battery settings screen inaccessible for $target", error)
                false
            }
        }
    }
}

@Composable
private fun BatteryCard(
    title: Int, value: Boolean?, favorable: Boolean, explanation: Int, action: Int,
    onClick: () -> Unit,
) {
    val palette = glassPalette(LocalDarkTheme.current)
    val readiness = BatteryReadiness.from(value, favorable)
    val state = when (readiness) {
        BatteryReadiness.Configured -> R.string.relay_battery_configured
        BatteryReadiness.Attention -> R.string.relay_battery_attention
        BatteryReadiness.Unknown -> R.string.relay_battery_unknown
    }
    val signal = when (value) {
        true -> R.string.relay_battery_enabled
        false -> R.string.relay_battery_disabled
        null -> null
    }
    Surface(modifier = Modifier.liquidOr(palette, Modifier), shape = GlassCardShape,
                        color = if (palette.liquidOpacity != null) Color.Transparent else palette.surfaceTop) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val (icon, color) = when (readiness) {
                    BatteryReadiness.Configured -> R.drawable.ic_relay_battery to palette.connected
                    BatteryReadiness.Attention -> R.drawable.ic_about_24dp to palette.accent
                    BatteryReadiness.Unknown -> R.drawable.ic_about_24dp to palette.secondary
                }
                Icon(painterResource(icon), null, Modifier.size(18.dp), tint = color)
                Text(stringResource(title), color = palette.foreground, style = MaterialTheme.typography.titleSmall)
            }
            Text(if (signal == null) stringResource(state) else
                stringResource(R.string.relay_battery_state_detail, stringResource(state), stringResource(signal)),
                color = palette.secondary, style = MaterialTheme.typography.labelMedium)
            Text(stringResource(explanation), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onClick) { Text(stringResource(action)) }
        }
    }
}
