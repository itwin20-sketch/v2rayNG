package com.v2ray.ang.util

import android.content.Context
import android.content.Intent
import com.v2ray.ang.AppConfig
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.v2ray.ang.dto.AppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

object AppManagerUtil {
    /**
     * Load the list of network applications.
     *
     * @param context The context to use.
     * @return A list of AppInfo objects representing the network applications.
     */
    suspend fun loadNetworkAppList(context: Context): ArrayList<AppInfo> =
        withContext(Dispatchers.IO) {
            val packageManager = context.packageManager
            val installed = try {
                packageManager.getInstalledApplications(0)
            } catch (error: SecurityException) {
                LogUtil.w(AppConfig.TAG, "Installed app enumeration unavailable: ${error.javaClass.simpleName}")
                emptyList()
            }
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val launchable = try {
                packageManager.queryIntentActivities(launcher, 0).mapNotNull { it.activityInfo?.applicationInfo }
            } catch (error: SecurityException) {
                LogUtil.w(AppConfig.TAG, "Launcher package enumeration unavailable: ${error.javaClass.simpleName}")
                emptyList()
            }
            val applications = (installed + launchable).distinctBy { it.packageName }
                .filter { it.packageName != context.packageName }
            val apps = ArrayList<AppInfo>(applications.size)
            for (info in applications) {
                ensureActive()
                val label = runCatching { info.loadLabel(packageManager).toString() }.getOrElse { error ->
                    LogUtil.w(AppConfig.TAG, "Application label unavailable for ${info.packageName}: ${error.javaClass.simpleName}")
                    info.packageName
                }
                val isSystemApp = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                apps.add(AppInfo(label, info.packageName, isSystemApp, 0))
            }

            return@withContext apps
        }

    fun getLastUpdateTime(context: Context): Long =
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime

}
