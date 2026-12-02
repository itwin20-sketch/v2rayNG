package com.v2ray.ang

import android.app.Application
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import java.util.WeakHashMap
import android.content.Context
import androidx.work.Configuration
import androidx.work.WorkManager
import com.v2ray.ang.AppConfig.ANG_PACKAGE
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.RelayBackupRestore
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.mobile.compose.ThemeManager

class AngApplication : Application() {
    companion object {
        lateinit var application: AngApplication
    }

    /**
     * Attaches the base context to the application.
     * @param base The base context.
     */
    override fun attachBaseContext(base: Context?) {
        // AppCompat reads the system locale from this context on Android 12 and earlier.
        super.attachBaseContext(base)
        application = this
    }

    private val activityWindows = WeakHashMap<Activity, Unit>()

    internal fun setScreenProtection(enabled: Boolean) {
        if (MmkvManager.encodeSettings(AppConfig.PREF_RELAY_SECURE_SCREEN, enabled)) {
            activityWindows.keys.toList().forEach { applyScreenProtection(it, enabled) }
        }
    }

    internal fun refreshScreenProtection() {
        val screenshotProtection = MmkvManager.decodeSettingsBool(AppConfig.PREF_RELAY_SECURE_SCREEN, false)
        activityWindows.keys.toList().forEach { applyScreenProtection(it, screenshotProtection) }
    }

    private fun applyScreenProtection(activity: Activity, enabled: Boolean) {
        val window = activity.window ?: return
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val protect = enabled || com.v2ray.ang.ui.mobile.base.SmartLock.enabled()
        if (protect) window.addFlags(flag) else window.clearFlags(flag)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) activity.setRecentsScreenshotEnabled(!protect)
    }

    private val workManagerConfiguration: Configuration = Configuration.Builder()
        .setDefaultProcessName("${ANG_PACKAGE}:bg")
        .build()

    /**
     * Initializes the application.
     */
    override fun onCreate() {
        super.onCreate()

        RelayBackupRestore.initialize(this) {
            AppLocaleManager.initialize(this)
            // Default initialization writes to the same settings as restoration.
            SettingsManager.initApp(this)
        }
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                activityWindows[activity] = Unit
                applyScreenProtection(activity, MmkvManager.decodeSettingsBool(AppConfig.PREF_RELAY_SECURE_SCREEN, false))
            }
            override fun onActivityDestroyed(activity: Activity) { activityWindows.remove(activity) }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        })

        // Initialize WorkManager with the custom configuration
        WorkManager.initialize(this, workManagerConfiguration)

        // Initialize theme state from MMKV
        ThemeManager.refresh()
    }
}
