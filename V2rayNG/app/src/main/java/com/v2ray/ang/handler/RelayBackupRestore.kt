package com.v2ray.ang.handler

import android.app.Application
import android.content.Context
import android.os.Build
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
    class Busy : IOException()
    private const val JOURNAL = "relay-restore-v1"
    private const val ROUTING = "relay-routing-custom.json"
    private const val KEY_ALIAS = "relay-local-restore-v1"
    private const val MAX_BYTES = 96 * 1024 * 1024
    private val gson = Gson()

    // A daemon can retain a VPN configuration even between service calls. Keep its
    // lease for the process lifetime, including system-initiated Always-on starts.
    private var serviceProcessLease: Closeable? = null

    fun initialize(context: Context, initializeAppState: () -> Unit) {
        val privateFiles = context.noBackupFilesDir
        val process = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Application.getProcessName()
        else File("/proc/self/cmdline").inputStream().use { input ->
            generateSequence { input.read().takeIf { it > 0 } }.take(256).map(Int::toChar).joinToString("")
        }
        val retain = process.endsWith(":daemon") || process.endsWith(":tasks")
        val journal = File(privateFiles, JOURNAL)
        val deadline = android.os.SystemClock.elapsedRealtime() + 4_000
        var storageInitialized = false
        while (true) {
            val lease = RelayRestoreAccess.tryAcquire(privateFiles, exclusive = false)
            if (lease != null) {
                if (!journal.exists()) {
                    try {
                        if (!storageInitialized) MmkvManager.initialize(context)
                        initializeAppState()
                        if (retain) serviceProcessLease = lease
                        return
                    } finally {
                        if (serviceProcessLease !== lease) lease.close()
                    }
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
            if (android.os.SystemClock.elapsedRealtime() >= deadline) throw Busy()
            Thread.sleep(25)
        }
    }

    fun enterBackground(context: Context): Closeable? {
        val files = context.noBackupFilesDir
        val lease = RelayRestoreAccess.tryAcquire(files, exclusive = false) ?: return null
        if (File(files, JOURNAL).exists()) {
            lease.close()
            return null
        }
        return lease
    }

    fun apply(context: Context, state: RelayRestoreState): Set<String> {
        val lease = RelayRestoreAccess.tryAcquire(context.noBackupFilesDir, exclusive = true) ?: throw Busy()
        return lease.use {
            MmkvManager.withRestoreStores {
                val previous = MmkvManager.decodeSubsList().toSet()
                transaction(context).apply(state)
                previous - state.subscriptions.keys
            }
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
