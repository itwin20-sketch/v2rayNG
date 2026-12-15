package com.v2ray.ang.handler

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.dto.offerKey
import com.v2ray.ang.dto.GitHubRelease
import com.v2ray.ang.util.JsonUtil
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

object UpdateCheckerManager {
    const val REPOSITORY = "https://github.com/itwin20-sketch/v2rayNG"
    private const val MAX_APK = 256L * 1024 * 1024
    private val relayTag = Regex("""relay-v(\d+\.\d+\.\d+(?:\.\d+)?)""")
    private val temporaryApk = Regex("""relay-[0-9]+\.apk""")
    private val sha = Regex("[0-9a-fA-F]{64}")
    private val client = OkHttpClient.Builder().followRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()

    internal fun isExpiredOtaFile(name: String, modified: Long, now: Long): Boolean =
        temporaryApk.matches(name) && modified > 0 && modified < now - 86_400_000L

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

    internal fun relayDownload(body: String, version: String, abi: String): String? =
        rawDownload(body, Regex.escape("RELAY-$version-$abi.apk"))

    private fun rawDownload(body: String, filename: String): String? =
        Regex("""https://raw\.githubusercontent\.com/itwin20-sketch/v2rayNG/[0-9a-f]{40}/$filename(?=\)|\s|$)""")
            .find(body)?.value

    private val previewTag = Regex("""relay-v(\d+\.\d+\.\d+(?:\.\d+)?)-preview-([1-9]\d{0,3})""")
    private val publishedCode = Regex("(?i)(?:versionCode|Код версии)\\s+`?(\\d{1,10})`?(?![\\d.])")

    internal fun eligibleUpgrade(version: String, code: Long?, installed: String, installedCode: Long): Boolean =
        if (code == null) newerVersion(version, installed)
        else code > installedCode && !newerVersion(installed, version)

    internal fun isTrustedTransport(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && parsed.port == 443 && parsed.username.isEmpty() && parsed.password.isEmpty() &&
            parsed.host in setOf("api.github.com", "github.com", "raw.githubusercontent.com",
                "release-assets.githubusercontent.com", "objects.githubusercontent.com")
    }

    internal fun selectRelease(
        releases: List<GitHubRelease>, installed: String, abis: List<String>, skipped: String?,
        preview: Boolean = false, installedCode: Long = Long.MAX_VALUE,
    ): CheckUpdateResult {
        val eligible = releases.mapNotNull { release ->
            if (release.draft) return@mapNotNull null
            val previewMatch = previewTag.matchEntire(release.tagName).takeIf { preview && release.prerelease }
            val version = if (release.prerelease) previewMatch?.groupValues?.get(1) else relayVersion(release.tagName)
            version ?: return@mapNotNull null
            val code = publishedCode.find(release.body.orEmpty())?.groupValues?.get(1)?.toLongOrNull()
                ?.takeIf { it in 1..Int.MAX_VALUE.toLong() }
            if (release.prerelease && code == null) return@mapNotNull null
            ReleaseCandidate(version, code, previewMatch?.groupValues?.get(2), release)
        }.sortedWith { a, b ->
            when {
                newerVersion(a.version, b.version) -> -1
                newerVersion(b.version, a.version) -> 1
                else -> compareValues(b.code, a.code)
            }
        }
        val latest = eligible.firstOrNull() ?: return CheckUpdateResult(false, error = "no_releases")
        val newer = eligible.filter { eligibleUpgrade(it.version, it.code, installed, installedCode) }
        var compatibleSkipped = false
        for ((version, code, previewNumber, release) in newer) {
            val body = release.body.orEmpty()
            for (abi in abis) {
                val filename = if (previewNumber == null) "RELAY-$version-$abi.apk" else "RELAY-$version-Preview-$previewNumber-$abi.apk"
                val expected = "$REPOSITORY/releases/download/${release.tagName}/$filename"
                val asset = release.assets.orEmpty().firstOrNull {
                    it.name == filename && it.browserDownloadUrl == expected && it.size <= MAX_APK
                }
                val url = asset?.browserDownloadUrl ?: if (previewNumber == null) relayDownload(body, version, abi)
                    else rawDownload(body, Regex.escape("RELAY-$version-Preview-$previewNumber") +
                        "(?:-[0-9a-f]{7,40})?-" + Regex.escape("$abi.apk"))
                if (url == null) continue
                val checksum = release.assets.orEmpty().firstOrNull {
                    it.name == "$filename.sha256" && it.browserDownloadUrl == "$expected.sha256"
                }?.browserDownloadUrl
                val digest = (asset?.digest?.takeIf(String::isNotBlank)?.removePrefix("sha256:")
                    ?: Regex("""(?im)^(?:\*\*)?SHA-256(?: APK)?(?:\*\*)?\s+`?([a-f0-9]{64})`?""")
                        .find(body)?.groupValues?.get(1)
                        ?.takeIf { asset == null || release.assets.orEmpty().count { it.name.endsWith(".apk") } == 1 })
                if (release.prerelease && checksum == null && (digest == null || !sha.matches(digest))) continue
                val result = CheckUpdateResult(true, version, releaseNotes(body), url, abi = abi,
                    size = asset?.size ?: -1, sha256 = digest, checksumUrl = checksum,
                    releaseTitle = release.name?.trim()?.take(120), versionCode = code)
                if (skipped != null && (skipped == result.offerKey || skipped == version && code == null)) {
                    compatibleSkipped = true
                    continue
                }
                return result
            }
        }
        return CheckUpdateResult(false, latest.version, releaseNotes = releaseNotes(latest.release.body.orEmpty()),
            error = when {
                compatibleSkipped -> "skipped"
                newer.isNotEmpty() -> "incompatible"
                else -> null
            })
    }

    private data class ReleaseCandidate(
        val version: String, val code: Long?, val preview: String?, val release: GitHubRelease,
    )

    private fun releaseNotes(body: String): String = body.lineSequence().filterNot {
        it.contains("raw.githubusercontent.com") ||
            it.trimStart().trimStart('*').startsWith("SHA-256", true)
    }.joinToString("\n").trim().take(6000)

    internal fun plainReleaseNotes(notes: String): String = notes.lineSequence().joinToString("\n") { line ->
        line.replace(Regex("""^\s*#{1,6}\s+"""), "")
            .replace(Regex("""\[([^\]]+)]\(https?://[^\s)]+\)"""), "$1")
            .replace(Regex("""\*\*([^*]+)\*\*|__([^_]+)__""")) { match ->
                match.groupValues[1].ifEmpty { match.groupValues[2] }
            }
            .replace(Regex("`([^`]+)`"), "$1")
            .replace(Regex("""^\s*[-*]\s+"""), "• ")
    }

    internal fun discoverRelease(
        installed: String, abis: List<String>, skipped: String?, manual: Boolean,
        list: () -> List<GitHubRelease>, latest: () -> GitHubRelease?,
        preview: Boolean = false, installedCode: Long = Long.MAX_VALUE,
    ): CheckUpdateResult {
        val primary = try { list() } catch (_: IOException) { null }
        if (!manual && !preview && primary != null) {
            val result = selectRelease(primary, installed, abis, skipped, preview, installedCode)
            if (result.hasUpdate) return result
        }
        val fallback = runCatching { latest() }.onFailure { if (it !is IOException) throw it }
        if (primary == null && fallback.getOrNull() == null) throw IOException("Release sources unavailable")
        val releases = primary.orEmpty() + listOfNotNull(fallback.getOrNull())
        // An explicit check can recover an offer hidden by "Skip version".
        val result = selectRelease(releases, installed, abis, skipped.takeUnless { manual }, preview, installedCode)
        if (!result.hasUpdate && (primary == null || fallback.isFailure)) {
            throw IOException("Release sources incomplete")
        }
        return result
    }

    internal fun findUpdate(context: Context, skipped: String?, manual: Boolean = false, preview: Boolean = false): CheckUpdateResult {
        if (context.packageName != "com.v2ray.ang.glass") return CheckUpdateResult(false, error = "incompatible")
        val installed = installedPackage(context)
        val result = discoverRelease(installed.versionName.orEmpty(),
            Build.SUPPORTED_ABIS.toList(), skipped, manual,
            list = {
                val json = open(AppConfig.APP_API_URL + "?per_page=100").use { readText(it, 4_000_000) }
                JsonUtil.fromJsonSafe(json, Array<GitHubRelease>::class.java)?.toList()
                    ?: throw IOException("Invalid release listing")
            },
            latest = {
                val json = open(AppConfig.APP_API_URL + "/latest").use { readText(it, 4_000_000) }
                JsonUtil.fromJsonSafe(json, GitHubRelease::class.java)
            }, preview = preview, installedCode = PackageInfoCompat.getLongVersionCode(installed))
        if (result.downloadUrl == null || result.size > 0) return result
        val size = try {
            open(result.downloadUrl, head = true).use { it.header("Content-Length")?.toLongOrNull() ?: -1 }
        } catch (_: IOException) { -1 }
        return result.copy(size = size)
    }

    internal suspend fun download(
        context: Context, update: CheckUpdateResult, trace: RelayOtaTrace, progress: (Long, Long) -> Unit,
    ): File {
        val url = requireNotNull(update.downloadUrl)
        trace.beginDownload(update.versionCode, update.size, update.sha256, url)
        val expected = update.checksumUrl?.let {
            val declared = open(it, trace = trace).use { response -> readText(response, 4096) }
                .trim().substringBefore(' ').substringBefore('\t')
            if (!sha.matches(declared) || !checksumMatches(update.sha256, declared)) throw Rejected(Failure.ChecksumMetadata)
            declared
        } ?: update.sha256
        val destination = File(context.cacheDir, "relay-ota")
        check(destination.isDirectory || destination.mkdirs())
        val now = System.currentTimeMillis()
        destination.listFiles()?.forEach { file ->
            if (file.isFile && isExpiredOtaFile(file.name, file.lastModified(), now)) file.delete()
        }
        if (update.size > 0 && destination.usableSpace < update.size) throw NoSpace()
        val candidate = File.createTempFile("relay-", ".apk", destination)
        var verified = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            var expectedSize = update.size
            var completed = false
            try {
                open(url, trace = trace).use { response ->
                    val body = response.body
                    val total = body.contentLength().takeIf { it > 0 } ?: update.size
                    expectedSize = update.size.takeIf { it > 0 } ?: total
                    if (total > MAX_APK || expectedSize > MAX_APK) throw Rejected(Failure.Size)
                    if (total > 0 && destination.usableSpace < total) throw NoSpace()
                    body.byteStream().use { input ->
                        candidate.outputStream().use { output ->
                            val bytes = ByteArray(64 * 1024)
                            var lastUpdate = android.os.SystemClock.elapsedRealtime()
                            progress(0, total)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = input.read(bytes)
                                if (count < 0) break
                                received += count
                                if (received > MAX_APK || (expectedSize > 0 && received > expectedSize)) throw Rejected(Failure.Size)
                                try {
                                    output.write(bytes, 0, count)
                                } catch (error: IOException) {
                                    if (destination.usableSpace < count) throw NoSpace()
                                    throw error
                                }
                                digest.update(bytes, 0, count)
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (now - lastUpdate >= 500) {
                                    progress(received, total)
                                    lastUpdate = now
                                }
                            }
                            if (expectedSize > 0 && received != expectedSize) throw Rejected(Failure.Size)
                            progress(received, if (total > 0) total else received)
                        }
                    }
                }
                completed = true
            } finally {
                trace.body(received, expectedSize, completed)
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            val checksumAccepted = checksumMatches(expected, actual)
            trace.checksum(actual, expected, checksumAccepted)
            if (!checksumAccepted) throw Rejected(Failure.Checksum)
            verifyArtifact(context, candidate, update, trace)
            currentCoroutineContext().ensureActive()
            verified = true
            return candidate
        } finally {
            if (!verified) candidate.delete()
        }
    }

    internal fun checksumMatches(expected: String?, actual: String): Boolean =
        expected == null || (sha.matches(expected) && expected.equals(actual, ignoreCase = true))

    private fun open(address: String, head: Boolean = false, trace: RelayOtaTrace? = null): Response {
        var url = address
        repeat(6) { hop ->
            if (!isTrustedTransport(url)) {
                trace?.http(url, null, hop, null)
                throw Rejected(Failure.Source)
            }
            val request = Request.Builder().url(url).apply { if (head) head() }.build()
            val response = try {
                client.newCall(request).execute()
            } catch (error: IOException) {
                trace?.http(url, null, hop, null)
                throw error
            }
            trace?.http(url, response.code, hop, response.header("Content-Length")?.toLongOrNull())
            if (response.isSuccessful) return response
            val location = response.use {
                if (it.isRedirect) it.header("Location")?.let(it.request.url::resolve)?.toString() else null
            }
            url = location ?: throw IOException("GitHub HTTP ${response.code}")
        }
        throw Rejected(Failure.Source)
    }

    private fun readText(response: Response, limit: Int): String {
        val source = response.body.source()
        if (source.request((limit + 1).toLong())) throw IOException("Response too large")
        return source.readUtf8()
    }

    @Suppress("DEPRECATION") // API 24–27 require the legacy signature flags.
    private fun installedPackage(context: Context) =
        context.packageManager.getPackageInfo(context.packageName, signerFlags())

    @Suppress("DEPRECATION") // This overload supports every RELAY Android version.
    internal fun verifyArtifact(context: Context, apk: File, update: CheckUpdateResult, trace: RelayOtaTrace? = null) {
        val installed = try {
            installedPackage(context)
        } catch (error: Exception) {
            trace?.exception(RelayOtaTrace.Stage.InstalledPackage, error)
            throw error
        }
        trace?.stage(RelayOtaTrace.Stage.InstalledPackage, true)
        val info = try {
            context.packageManager.getPackageArchiveInfo(apk.absolutePath, signerFlags())
        } catch (error: RuntimeException) {
            trace?.exception(RelayOtaTrace.Stage.Archive, error)
            throw error
        }
        val app = info?.applicationInfo
        trace?.stage(RelayOtaTrace.Stage.Archive, info != null && app != null)
        if (info == null || app == null) throw Rejected(Failure.Archive)
        val abi = update.abi ?: throw Rejected(Failure.Architecture)
        val packaged = try {
            ZipFile(apk).use { zip ->
                zip.entries().asSequence().mapNotNull {
                    it.name.split('/').takeIf { parts -> parts.size == 3 && parts[0] == "lib" && parts[2].endsWith(".so") }?.get(1)
                }.toSet()
            }
        } catch (error: IOException) {
            trace?.exception(RelayOtaTrace.Stage.Architecture, error)
            throw Rejected(Failure.Archive)
        }
        val compatible = abi in packaged && abi in Build.SUPPORTED_ABIS
        trace?.architecture(packaged, abi, Build.SUPPORTED_ABIS, compatible)
        val actualCode = PackageInfoCompat.getLongVersionCode(info)
        val installedCode = PackageInfoCompat.getLongVersionCode(installed)
        val installedVersion = installed.versionName.orEmpty()
        val failure = upgradeFailure(info.packageName, info.versionName, actualCode, installed.packageName,
            installedVersion, installedCode, update.latestVersion, app.minSdkVersion, Build.VERSION.SDK_INT,
            app.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0, compatible, update.versionCode)
        trace?.packages(info.packageName, installed.packageName, info.packageName == installed.packageName)
        trace?.versions(actualCode, update.versionCode, installedCode,
            matchesUpgradeVersion(info.versionName, actualCode, installedVersion, installedCode, update.latestVersion, update.versionCode))
        failure?.let { throw Rejected(it) }
        val installedSigners = signers(installed)
        val archiveSigners = signers(info)
        val signed = installedSigners.isNotEmpty() && installedSigners == archiveSigners
        trace?.signatures(archiveSigners, installedSigners, signed)
        if (!signed) throw Rejected(Failure.Signature)
    }

    private fun matchesUpgradeVersion(
        version: String?, code: Long, installedVersion: String, installedCode: Long,
        expected: String?, publishedCode: Long?,
    ): Boolean = version != null && version == expected &&
        eligibleUpgrade(version, publishedCode, installedVersion, installedCode) &&
        (publishedCode == null || code == publishedCode) && code > installedCode

    internal fun isUpgrade(
        pkg: String?, version: String?, code: Long, installedPkg: String, installedVersion: String, installedCode: Long,
        expected: String?, minSdk: Int, sdk: Int, debug: Boolean, compatibleAbi: Boolean, publishedCode: Long? = null,
    ) = upgradeFailure(pkg, version, code, installedPkg, installedVersion, installedCode,
        expected, minSdk, sdk, debug, compatibleAbi, publishedCode) == null

    internal fun upgradeFailure(
        pkg: String?, version: String?, code: Long, installedPkg: String, installedVersion: String, installedCode: Long,
        expected: String?, minSdk: Int, sdk: Int, debug: Boolean, compatibleAbi: Boolean, publishedCode: Long? = null,
    ): Failure? = when {
        pkg != installedPkg -> Failure.Package
        !matchesUpgradeVersion(version, code, installedVersion, installedCode, expected, publishedCode) -> Failure.Version
        minSdk > sdk -> Failure.AndroidVersion
        debug -> Failure.Debug
        !compatibleAbi -> Failure.Architecture
        else -> null
    }

    @Suppress("DEPRECATION") // GET_SIGNATURES is required on API 24–27.
    private fun signerFlags() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION") // The legacy signature field is used only on API 24–27.
    private fun signers(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) {
        info.signingInfo?.apkContentsSigners.orEmpty().toSet()
    } else info.signatures.orEmpty().toSet()

    internal class NoSpace : IOException()
    internal enum class Failure {
        Source, Size, ChecksumMetadata, Checksum, Archive, Architecture, Signature, Package, Version, AndroidVersion, Debug,
    }

    internal class Rejected(val reason: Failure) : IOException(reason.name)
}
