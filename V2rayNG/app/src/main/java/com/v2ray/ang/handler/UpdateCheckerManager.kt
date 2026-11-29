package com.v2ray.ang.handler

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.dto.GitHubRelease
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

object UpdateCheckerManager {
    private val relayTag = Regex("""relay-v(\d+\.\d+\.\d+)""")

    internal fun relayVersion(tag: String): String? = relayTag.matchEntire(tag)?.groupValues?.get(1)

    internal fun newerVersion(candidate: String, installed: String): Boolean {
        val left = candidate.split('.').map { it.toIntOrNull() ?: return false }
        val right = installed.split('.').map { it.toIntOrNull() ?: return false }
        for (index in 0 until maxOf(left.size, right.size)) {
            val a = left.getOrElse(index) { 0 }
            val b = right.getOrElse(index) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    internal fun relayDownload(body: String, version: String, abi: String): String? {
        val filename = Regex.escape("RELAY-$version-$abi.apk")
        return Regex("""https://raw\.githubusercontent\.com/itwin20-sketch/v2rayNG/[0-9a-f]{40}/$filename(?=\)|\s|$)""")
            .find(body)?.value
    }

    suspend fun checkForUpdate(context: Context, includePreRelease: Boolean): CheckUpdateResult =
        withContext(Dispatchers.IO) {
            // The repository also publishes upstream builds. Inspect only the RELAY tag namespace.
            val url = AppConfig.APP_API_URL + "?per_page=100"
            val response = HttpUtil.getUrlContent(UrlContentRequest(url = url, timeout = 5000))
                ?: HttpUtil.getUrlContent(proxied(url, 5000))
                ?: error("RELAY release listing unavailable")
            val releases = JsonUtil.fromJsonSafe(response, Array<GitHubRelease>::class.java)
                ?: error("Invalid RELAY release listing")
            val eligible = releases.mapNotNull { release ->
                val version = relayVersion(release.tagName)
                if (version == null || release.draft || (!includePreRelease && release.prerelease)) null
                else version to release
            }
            if (eligible.isEmpty()) return@withContext CheckUpdateResult(false, error = "no_releases")
            val installed = installedPackage(context)
            val latest = eligible.reduce { best, item ->
                if (newerVersion(item.first, best.first)) item else best
            }
            val (version, release) = latest
            if (!newerVersion(version, installed.versionName.orEmpty())) return@withContext CheckUpdateResult(false)

            val apk = Build.SUPPORTED_ABIS.firstNotNullOfOrNull { abi ->
                relayDownload(release.body.orEmpty(), version, abi)?.let { abi to it }
            } ?: error("No compatible RELAY APK")
            verifyArtifact(context, installed, version, apk.first, apk.second)
            CheckUpdateResult(true, version, release.body, apk.second, isPreRelease = release.prerelease)
        }

    private fun proxied(url: String, timeout: Int) = UrlContentRequest(
        url = url, timeout = timeout, httpPort = SettingsManager.getHttpPort(),
        proxyUsername = SettingsManager.getSocksUsername(), proxyPassword = SettingsManager.getSocksPassword(),
    )

    @Suppress("DEPRECATION") // API 24–27 use GET_SIGNATURES; newer versions expose SigningInfo.
    private fun installedPackage(context: Context) =
        context.packageManager.getPackageInfo(context.packageName, signerFlags())

    @Suppress("DEPRECATION") // API 24–27 use the legacy flags overload.
    private fun verifyArtifact(context: Context, installed: PackageInfo, version: String, abi: String, url: String) {
        val candidate = File.createTempFile("relay-update-", ".apk", context.cacheDir)
        try {
            check(HttpUtil.downloadToFile(UrlContentRequest(url = url, timeout = 15000), candidate) ||
                HttpUtil.downloadToFile(proxied(url, 15000), candidate)) { "Cannot download RELAY APK" }
            val info = context.packageManager.getPackageArchiveInfo(candidate.absolutePath, signerFlags())
                ?: error("Cannot read RELAY APK")
            check(info.packageName == installed.packageName && info.versionName == version &&
                PackageInfoCompat.getLongVersionCode(info) > PackageInfoCompat.getLongVersionCode(installed)) {
                "RELAY package or version mismatch"
            }
            val currentSigners = signers(installed)
            check(currentSigners.isNotEmpty() && signers(info) == currentSigners) { "RELAY signing mismatch" }
            ZipFile(candidate).use { apk ->
                check(apk.entries().asSequence().any { it.name.startsWith("lib/$abi/") && it.name.endsWith(".so") }) {
                    "RELAY APK architecture mismatch"
                }
            }
        } finally {
            candidate.delete()
        }
    }

    @Suppress("DEPRECATION") // GET_SIGNATURES is mandatory for API 24–27.
    private fun signerFlags() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION") // The legacy signature field is used only on API 24–27.
    private fun signers(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) {
        info.signingInfo?.apkContentsSigners.orEmpty().toSet()
    } else {
        info.signatures.orEmpty().toSet()
    }
}
