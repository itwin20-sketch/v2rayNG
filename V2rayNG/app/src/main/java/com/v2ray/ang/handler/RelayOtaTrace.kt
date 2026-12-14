package com.v2ray.ang.handler

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.AtomicFile
import android.content.pm.Signature
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.util.LogUtil
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest

/** Last attempted download, kept privately and exported only at the user's request. */
internal class RelayOtaTrace private constructor(private val file: AtomicFile) {
    private val lines = mutableListOf<String>()

    enum class Stage {
        Download, InstalledPackage, Archive, Architecture, Signature, InstallerPermission, InstallerVerification, InstallerLaunch, InstallerSettings,
    }

    private fun record(line: String) = synchronized(lock) {
        if (active !== this || lines.size >= 96) return@synchronized
        lines.add(line)
        try {
            val stream = file.startWrite()
            try {
                stream.write(lines.joinToString("\n", postfix = "\n").toByteArray(Charsets.UTF_8))
                file.finishWrite(stream)
            } catch (error: IOException) {
                file.failWrite(stream)
                throw error
            }
        } catch (error: IOException) {
            LogUtil.w(AppConfig.TAG, "Unable to save OTA trace (${error.javaClass.simpleName})")
        } catch (error: SecurityException) {
            LogUtil.w(AppConfig.TAG, "OTA trace storage access denied (${error.javaClass.simpleName})")
        }
    }

    fun beginDownload(expectedCode: Long?, size: Long, sha256: String?, url: String) {
        record("Download installedBuild=${BuildConfig.VERSION_CODE} sdk=${Build.VERSION.SDK_INT} " +
            "expectedCode=$expectedCode expectedBytes=$size expectedSha256=${publicDigest(sha256)} source=${publicSource(url)}")
    }

    fun http(url: String, status: Int?, hop: Int, bytes: Long?) =
        record("HTTP hop=$hop source=${publicSource(url)} status=$status declaredBytes=$bytes")

    fun body(bytes: Long, expected: Long, complete: Boolean) =
        record("Body actualBytes=$bytes expectedBytes=$expected complete=$complete")

    fun checksum(actual: String, expected: String?, accepted: Boolean) =
        record("SHA256 actual=${publicDigest(actual)} expected=${publicDigest(expected)} accepted=$accepted")

    fun stage(stage: Stage, passed: Boolean) = record("${stage.name} passed=$passed")

    fun packages(actual: String?, expected: String?, accepted: Boolean) =
        record("Package actual=${publicPackage(actual)} expected=${publicPackage(expected)} accepted=$accepted")

    fun versions(actual: Long, expected: Long?, installed: Long, accepted: Boolean) =
        record("VersionCode actual=$actual expected=$expected installed=$installed accepted=$accepted")

    fun architecture(actual: Set<String>, expected: String?, device: Array<String>, accepted: Boolean) =
        record("ABI actual=${actual.map(::publicAbi).distinct().sorted()} expected=${publicAbi(expected)} " +
            "device=${device.map(::publicAbi).distinct()} accepted=$accepted")

    fun signatures(actual: Set<Signature>, installed: Set<Signature>, accepted: Boolean) =
        record("Certificate actual=${fingerprints(actual)} installed=${fingerprints(installed)} accepted=$accepted")

    fun rejected(reason: UpdateCheckerManager.Failure) = record("Rejected reason=${reason.name}")

    fun exception(stage: Stage, error: Throwable) = record("${stage.name} exception=${exceptionTypes(error)}")

    companion object {
        private val lock = Any()
        private var active: RelayOtaTrace? = null
        private val digestPattern = Regex("[0-9a-fA-F]{64}")
        private val knownAbis = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64", "riscv64")

        fun begin(context: Context): RelayOtaTrace = synchronized(lock) {
            RelayOtaTrace(journal(context)).also {
                active = it
                it.record("RELAY OTA diagnostics")
            }
        }

        fun export(context: Context, destination: Uri): Boolean {
            val bytes = synchronized(lock) {
                try {
                    journal(context).readFully()
                } catch (_: FileNotFoundException) {
                    return false
                }
            }
            val stream = context.contentResolver.openOutputStream(destination, "wt") ?: return false
            stream.use { it.write(bytes) }
            return true
        }

        private fun journal(context: Context) = AtomicFile(File(context.noBackupFilesDir, "relay-ota-diagnostics.txt"))

        internal fun publicSource(url: String): String =
            if (UpdateCheckerManager.isTrustedTransport(url)) url.toHttpUrlOrNull()?.host ?: "blocked" else "blocked"

        internal fun publicDigest(value: String?): String =
            when {
                value == null -> "absent"
                digestPattern.matches(value) -> value.lowercase()
                else -> "invalid"
            }

        internal fun publicPackage(value: String?): String =
            if (value == "com.v2ray.ang.glass") value else if (value == null) "absent" else "different"

        private fun publicAbi(value: String?): String = if (value in knownAbis) value.orEmpty() else "unknown"

        internal fun exceptionTypes(error: Throwable): String =
            generateSequence(error) { it.cause }.take(4).joinToString(" > ") { it.javaClass.name }

        private fun fingerprints(signatures: Set<Signature>): List<String> = signatures.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
        }.sorted()
    }
}
