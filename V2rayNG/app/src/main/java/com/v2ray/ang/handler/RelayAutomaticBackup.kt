package com.v2ray.ang.handler

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.system.ErrnoException
import android.system.OsConstants
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.multiprocess.RemoteWorkManager
import androidx.work.workDataOf
import com.v2ray.ang.util.JsonUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

internal enum class RelayBackupInterval(val days: Long) {
    Daily(1), Weekly(7), Monthly(30);

    fun next(after: Long): Long = after + TimeUnit.DAYS.toMillis(days)
}

internal enum class RelayAutoBackupResult { None, Saved, FolderUnavailable, CreateFailed, NoSpace, KeystoreFailed, CryptoFailed, InvalidSnapshot, IntegrityFailed, WriteFailed, RetentionFailed, Busy, ScheduleFailed }

internal data class RelayOwnedBackup(
    val tree: String,
    val document: String,
    val sha256: String,
    val writtenAt: Long,
)

internal data class RelayAutoBackupState(
    val enabled: Boolean = false,
    val tree: String? = null,
    val folderName: String? = null,
    val passwordCiphertext: String? = null,
    val interval: RelayBackupInterval = RelayBackupInterval.Daily,
    val keep: Int = 5,
    val scheduleId: String = "",
    val estimateFrom: Long = 0,
    val lastSuccess: Long = 0,
    val result: RelayAutoBackupResult = RelayAutoBackupResult.None,
    val owned: List<RelayOwnedBackup> = emptyList(),
) {
    val configured get() = tree != null && passwordCiphertext != null
    val nextEstimated get() = if (enabled && estimateFrom > 0) interval.next(estimateFrom) else null

    fun acceptsWorker(generation: String): Boolean = enabled && scheduleId == generation

    fun outdated(): List<RelayOwnedBackup> = owned.filter { it.tree == tree }
        .sortedByDescending { it.writtenAt }.drop(keep)
}

internal object RelayAutomaticBackup {
    private const val WORK = "relay-automatic-backup"
    private const val KEY = "relay_auto_backup_v1"
    private const val GENERATION = "generation"
    private const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private const val MAX_FILE_BYTES = RelayBackupEnvelope.MAX_PAYLOAD_BYTES + 128

    fun read(): RelayAutoBackupState = MmkvManager.decodeSettingsString(KEY)
        ?.let { JsonUtil.fromJsonSafe(it, RelayAutoBackupState::class.java) } ?: RelayAutoBackupState()

    private fun persist(state: RelayAutoBackupState) {
        check(MmkvManager.encodeSettings(KEY, JsonUtil.toJson(state)))
    }

    private fun <T : Any> locked(context: Context, operation: () -> T): T? =
        SubscriptionRefreshLock.tryRun(context.noBackupFilesDir.resolve("relay-auto-backup"), WORK, operation)

    fun setFolder(context: Context, tree: Uri, grantedFlags: Int): RelayAutoBackupResult = change(context) { state ->
        require(DocumentsContract.isTreeUri(tree))
        val resolver = context.contentResolver
        require(grantedFlags and READ_WRITE == READ_WRITE)
        resolver.takePersistableUriPermission(tree, grantedFlags and READ_WRITE)
        check(hasAccess(resolver, tree))
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val label = runCatching {
            resolver.query(parent, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
        state.copy(tree = tree.toString(), folderName = label, result = RelayAutoBackupResult.None)
    }

    fun setPassword(context: Context, password: CharArray): RelayAutoBackupResult = change(context) { state ->
        state.copy(passwordCiphertext = RelayBackupPassword.seal(password), result = RelayAutoBackupResult.None)
    }

    fun setEnabled(context: Context, enabled: Boolean): RelayAutoBackupResult = change(context) {
        check(!enabled || it.configured)
        it.copy(enabled = enabled)
    }

    fun setInterval(context: Context, interval: RelayBackupInterval): RelayAutoBackupResult =
        change(context) { it.copy(interval = interval) }

    fun setRetention(context: Context, keep: Int): RelayAutoBackupResult = locked(context) {
        require(keep in listOf(3, 5, 10))
        persist(read().copy(keep = keep))
        RelayAutoBackupResult.None
    } ?: RelayAutoBackupResult.Busy

    private fun change(context: Context, edit: (RelayAutoBackupState) -> RelayAutoBackupState): RelayAutoBackupResult =
        locked(context) {
            val previous = read()
            val next = edit(previous)
            if (next == previous) return@locked RelayAutoBackupResult.None
            val schedule = next.copy(scheduleId = UUID.randomUUID().toString(), estimateFrom = System.currentTimeMillis())
            persist(schedule)
            try {
                schedule(context, schedule)
                if (previous.tree != null && previous.tree != schedule.tree) {
                    runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(previous.tree), READ_WRITE) }
                }
                RelayAutoBackupResult.None
            } catch (_: Exception) {
                persist(previous.copy(result = RelayAutoBackupResult.ScheduleFailed))
                runCatching { schedule(context, previous) }
                if (schedule.tree != null && previous.tree != schedule.tree) {
                    runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(schedule.tree), READ_WRITE) }
                }
                RelayAutoBackupResult.ScheduleFailed
            }
        } ?: RelayAutoBackupResult.Busy

    private fun schedule(context: Context, state: RelayAutoBackupState) {
        val manager = RemoteWorkManager.getInstance(context)
        val future = if (state.enabled) {
            val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(state.interval.days, TimeUnit.DAYS)
                .setInitialDelay(state.interval.days, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build())
                .setInputData(workDataOf(GENERATION to state.scheduleId))
                .build()
            manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request)
        } else manager.cancelUniqueWork(WORK)
        future.get(5, TimeUnit.SECONDS)
    }

    private fun hasAccess(resolver: ContentResolver, tree: Uri): Boolean =
        resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission }

    fun create(context: Context, generation: String? = null): RelayAutoBackupResult = locked(context) {
        val state = read()
        if (generation != null && !state.acceptsWorker(generation)) return@locked RelayAutoBackupResult.None
        val now = System.currentTimeMillis()
        val attempt = if (generation == null) state else state.copy(estimateFrom = now)
        val folder = state.tree?.let(Uri::parse)
        val resolver = context.contentResolver
        if (folder == null || !hasAccess(resolver, folder)) {
            return@locked record(attempt, RelayAutoBackupResult.FolderUnavailable)
        }
        val password = try {
            RelayBackupPassword.open(checkNotNull(state.passwordCiphertext))
        } catch (_: Exception) {
            return@locked record(attempt, RelayAutoBackupResult.KeystoreFailed)
        }
        try {
            val snapshot = RelayBackupRestore.enterBackground(context) ?: return@locked RelayAutoBackupResult.Busy
            val bytes = try {
                snapshot.use { RelayPortableBackup.export(context, password) }
            } catch (_: Exception) {
                return@locked record(attempt, RelayAutoBackupResult.CryptoFailed)
            }
            try {
                try {
                    RelayPortableBackup.preview(bytes.inputStream(), password)
                } catch (_: java.security.GeneralSecurityException) {
                    return@locked record(attempt, RelayAutoBackupResult.IntegrityFailed)
                } catch (_: Exception) {
                    return@locked record(attempt, RelayAutoBackupResult.InvalidSnapshot)
                }
                writeVerified(resolver, folder, bytes, attempt, now, scheduled = generation != null)
            } finally {
                bytes.fill(0)
            }
        } catch (_: SecurityException) {
            record(attempt, RelayAutoBackupResult.FolderUnavailable)
        } catch (error: Exception) {
            val stage = (error as? BackupFailure)?.result ?: RelayAutoBackupResult.WriteFailed
            record(attempt, classifyBackupFailure(stage, error))
        } finally {
            password.fill('\u0000')
        }
    } ?: RelayAutoBackupResult.Busy

    private fun record(state: RelayAutoBackupState, result: RelayAutoBackupResult): RelayAutoBackupResult {
        persist(state.copy(result = result))
        return result
    }

    private fun writeVerified(
        resolver: ContentResolver,
        folder: Uri,
        bytes: ByteArray,
        state: RelayAutoBackupState,
        now: Long,
        scheduled: Boolean,
    ): RelayAutoBackupResult {
        val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val prefix = if (scheduled) "RELAY-auto" else "RELAY"
        val file = backupStage(RelayAutoBackupResult.CreateFailed) {
            val created = checkNotNull(DocumentsContract.createDocument(
                resolver, parent, "application/octet-stream", "$prefix-$now-${UUID.randomUUID()}.relay",
            ))
            check(created.authority == folder.authority)
            val id = DocumentsContract.getDocumentId(created)
            check(id != DocumentsContract.getTreeDocumentId(folder))
            DocumentsContract.buildDocumentUriUsingTree(folder, id)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
        val entry = RelayOwnedBackup(folder.toString(), file.toString(), digest, now)
        val verified = state.copy(
            lastSuccess = now,
            result = RelayAutoBackupResult.Saved,
            owned = state.owned + if (scheduled) listOf(entry) else emptyList(),
        )
        try {
            backupStage(RelayAutoBackupResult.WriteFailed) {
                // A fresh SAF document has no previous data to truncate.
                checkNotNull(resolver.openOutputStream(file, "w")).use { it.write(bytes) }
            }
            backupStage(RelayAutoBackupResult.IntegrityFailed) {
                check(documentDigest(resolver, file) == digest)
            }
            persist(verified)
        } catch (error: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, file) }
            throw error
        }
        if (!scheduled) return RelayAutoBackupResult.Saved
        var failed = false
        val removed = verified.outdated().filter { old ->
            try {
                val oldFile = Uri.parse(old.document)
                // A provider can reuse document IDs. Recheck the contents before deleting.
                val existingDigest = documentDigest(resolver, oldFile)
                if (existingDigest == null || existingDigest != old.sha256) true
                else DocumentsContract.deleteDocument(resolver, oldFile).also { if (!it) failed = true }
            } catch (_: java.io.FileNotFoundException) {
                true
            } catch (_: Exception) {
                failed = true
                false
            }
        }.toSet()
        return record(verified.copy(owned = verified.owned.filterNot(removed::contains)),
            if (failed) RelayAutoBackupResult.RetentionFailed else RelayAutoBackupResult.Saved)
    }

    private fun documentDigest(resolver: ContentResolver, file: Uri): String? =
        resolver.openInputStream(file)?.use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = ByteArray(16 * 1024)
            var remaining = MAX_FILE_BYTES
            while (true) {
                val count = input.read(bytes)
                if (count < 0) break
                if (count > remaining) return null
                digest.update(bytes, 0, count)
                remaining -= count
            }
            digest.digest().hex()
        }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            val generation = inputData.getString(GENERATION) ?: return@withContext Result.failure()
            try {
                if (create(applicationContext, generation) == RelayAutoBackupResult.Busy) Result.retry() else Result.success()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                Result.failure()
            }
        }
    }
}

private class BackupFailure(val result: RelayAutoBackupResult, cause: Exception) : Exception(cause)

private inline fun <T> backupStage(result: RelayAutoBackupResult, action: () -> T): T = try {
    action()
} catch (error: Exception) {
    throw BackupFailure(result, error)
}

internal fun classifyBackupFailure(stage: RelayAutoBackupResult, error: Throwable): RelayAutoBackupResult {
    val causes = generateSequence(error) { it.cause?.takeUnless { cause -> cause === it } }.take(12).toList()
    return when {
        causes.any { it is SecurityException } -> RelayAutoBackupResult.FolderUnavailable
        causes.any { cause ->
            (cause is ErrnoException && cause.errno == OsConstants.ENOSPC) ||
                cause.message?.let { it.contains("ENOSPC", true) || it.contains("No space left on device", true) } == true
        } -> RelayAutoBackupResult.NoSpace
        else -> stage
    }
}

internal val RelayAutoBackupResult.message: Int?
    get() = when (this) {
        RelayAutoBackupResult.None -> null
        RelayAutoBackupResult.Saved -> com.v2ray.ang.R.string.relay_auto_backup_saved
        RelayAutoBackupResult.FolderUnavailable -> com.v2ray.ang.R.string.relay_auto_backup_folder_error
        RelayAutoBackupResult.CryptoFailed -> com.v2ray.ang.R.string.relay_auto_backup_crypto_error
        RelayAutoBackupResult.CreateFailed -> com.v2ray.ang.R.string.relay_auto_backup_create_error
        RelayAutoBackupResult.NoSpace -> com.v2ray.ang.R.string.relay_auto_backup_space_error
        RelayAutoBackupResult.KeystoreFailed -> com.v2ray.ang.R.string.relay_auto_backup_keystore_error
        RelayAutoBackupResult.InvalidSnapshot -> com.v2ray.ang.R.string.relay_auto_backup_snapshot_error
        RelayAutoBackupResult.IntegrityFailed -> com.v2ray.ang.R.string.relay_auto_backup_integrity_error
        RelayAutoBackupResult.WriteFailed -> com.v2ray.ang.R.string.relay_auto_backup_write_error
        RelayAutoBackupResult.RetentionFailed -> com.v2ray.ang.R.string.relay_auto_backup_retention_error
        RelayAutoBackupResult.Busy -> com.v2ray.ang.R.string.relay_auto_backup_busy
        RelayAutoBackupResult.ScheduleFailed -> com.v2ray.ang.R.string.relay_auto_backup_schedule_error
    }
