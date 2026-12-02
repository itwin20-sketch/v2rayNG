package com.v2ray.ang.handler

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import com.google.gson.Gson
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object RelayBackupRestore {
    enum class Blocker { Core, BackgroundWork, OtherRestore, Storage }
    class Busy(val blocker: Blocker) : IOException()
    private const val ADMISSION = "relay-restore-admission.lock"
    private const val CORE = "relay-restore-core.lock"
    private const val JOURNAL = "relay-restore-v1"
    private const val ROUTING = "relay-routing-custom.json"
    private const val KEY_ALIAS = "relay-local-restore-v1"
    private const val MAX_BYTES = 96 * 1024 * 1024
    private val gson = Gson()

    fun initialize(context: Context, initializeAppState: () -> Unit) {
        val privateFiles = context.noBackupFilesDir
        val journal = File(privateFiles, JOURNAL)
        val deadline = android.os.SystemClock.elapsedRealtime() + 4_000
        var storageInitialized = false
        while (true) {
            val lease = RelayRestoreAccess.tryAcquire(privateFiles, exclusive = false)
            if (lease != null) {
                if (!journal.exists()) {
                    lease.use {
                        if (!storageInitialized) MmkvManager.initialize(context)
                        initializeAppState()
                    }
                    return
                }
                lease.close()
                val recovery = RelayRestoreAccess.tryAcquire(privateFiles, exclusive = true)
                if (recovery != null) recovery.use {
                    if (!storageInitialized) {
                        MmkvManager.initialize(context)
                        storageInitialized = true
                    }
                    MmkvManager.withRestoreStores { transaction(context).recover() }
                }
            }
            if (android.os.SystemClock.elapsedRealtime() >= deadline) throw Busy(Blocker.Storage)
            Thread.sleep(25)
        }
    }

    fun enterBackground(context: Context): Closeable? {
        val files = context.noBackupFilesDir
        val gate = RelayRestoreAccess.tryAcquire(files, exclusive = false, ADMISSION) ?: return null
        val lease = gate.use { RelayRestoreAccess.tryAcquire(files, exclusive = false) } ?: return null
        if (File(files, JOURNAL).exists()) {
            lease.close()
            return null
        }
        return lease
    }

    fun enterCore(context: Context): Closeable? {
        val files = context.noBackupFilesDir
        val gate = RelayRestoreAccess.tryAcquire(files, exclusive = false, ADMISSION) ?: return null
        return gate.use {
            val marker = RelayRestoreAccess.tryAcquire(files, exclusive = false, CORE) ?: return null
            val lease = try {
                enterBackground(context)
            } catch (error: Exception) {
                marker.close()
                throw error
            }
            if (lease == null) {
                marker.close()
                return null
            }
            Closeable { try { lease.close() } finally { marker.close() } }
        }
    }

    private fun coreActive(files: File): Boolean =
        RelayRestoreAccess.tryAcquire(files, exclusive = true, CORE)?.use { false } ?: true

    internal fun <T> withRestoreLease(files: File, waitMillis: Long = 12_000, now: () -> Long, apply: () -> T): T {
        val writer = RelayRestoreAccess.tryAcquire(files, exclusive = true, "relay-restore-writer.lock")
            ?: throw Busy(Blocker.OtherRestore)
        return writer.use {
            val deadline = now() + waitMillis
            fun waitForLease(attempt: () -> Closeable?): Closeable {
                while (true) {
                    attempt()?.let { return it }
                    if (now() >= deadline) throw Busy(Blocker.BackgroundWork)
                    Thread.sleep(25)
                }
            }

            val gate = waitForLease { RelayRestoreAccess.tryAcquire(files, exclusive = true, ADMISSION) }
            gate.use {
                if (coreActive(files)) throw Busy(Blocker.Core)
                waitForLease { RelayRestoreAccess.tryAcquire(files, exclusive = true) }.use { apply() }
            }
        }
    }

    fun apply(context: Context, state: RelayRestoreState): Set<String> =
        withRestoreLease(context.noBackupFilesDir, now = android.os.SystemClock::elapsedRealtime) {
            MmkvManager.withRestoreStores {
                val previous = MmkvManager.decodeSubsList().toSet()
                transaction(context).apply(state)
                previous - state.subscriptions.keys
            }
        }

    private fun transaction(context: Context): RelayRestoreTransaction<RelayRestoreState> {
        val journal = File(context.noBackupFilesDir, JOURNAL)
        val routing = AtomicFile(File(context.filesDir, ROUTING))
        return RelayRestoreTransaction(
            hasJournal = journal::exists,
            readJournal = { read(journal) },
            saveJournal = { write(journal, it) },
            discardJournal = { check(journal.delete()) },
            capture = {
                val custom = try {
                    routing.openRead().use { it.readBytes().decodeToString() }
                } catch (_: java.io.FileNotFoundException) {
                    null
                }
                MmkvManager.captureRestoreState(custom)
            },
            replace = { state ->
                if (state.customRouting == null) {
                    routing.delete()
                    check(!routing.baseFile.exists())
                } else {
                    atomicWrite(routing, state.customRouting.encodeToByteArray())
                }
                MmkvManager.applyRestoreState(state)
            },
            hasSpace = { original, target ->
                val oldSize = gson.toJson(original).encodeToByteArray().size
                val newSize = gson.toJson(target).encodeToByteArray().size
                oldSize <= MAX_BYTES && newSize <= MAX_BYTES &&
                    journal.parentFile!!.usableSpace >= (oldSize.toLong() + newSize) * 3 + 4 * 1024 * 1024
            },
        )
    }

    private fun read(journal: File): RelayRestoreState {
        val encrypted = AtomicFile(journal).openRead().use { input ->
            require(journal.length() in 29L..(MAX_BYTES + 28L))
            input.readBytes()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, encrypted.copyOfRange(0, 12)))
        cipher.updateAAD(JOURNAL.encodeToByteArray())
        val plain = cipher.doFinal(encrypted, 12, encrypted.size - 12)
        return try {
            checkNotNull(gson.fromJson(plain.decodeToString(throwOnInvalidSequence = true), RelayRestoreState::class.java))
        } finally {
            plain.fill(0)
        }
    }

    private fun write(journal: File, state: RelayRestoreState) {
        val plain = gson.toJson(state).encodeToByteArray()
        try {
            require(plain.size <= MAX_BYTES)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
            check(cipher.iv.size == 12)
            cipher.updateAAD(JOURNAL.encodeToByteArray())
            atomicWrite(AtomicFile(journal), cipher.iv + cipher.doFinal(plain))
            val directory = Os.open(journal.parentFile!!.absolutePath, OsConstants.O_RDONLY, 0)
            try {
                Os.fsync(directory)
            } finally {
                Os.close(directory)
            }
        } finally {
            plain.fill(0)
        }
    }

    private fun atomicWrite(file: AtomicFile, bytes: ByteArray) {
        val output = file.startWrite()
        try {
            output.write(bytes)
            output.fd.sync()
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }.generateKey()
    }
}
