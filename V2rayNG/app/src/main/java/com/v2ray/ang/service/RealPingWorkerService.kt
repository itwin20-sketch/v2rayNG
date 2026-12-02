package com.v2ray.ang.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.dto.PingMethod
import com.v2ray.ang.dto.RealPingEvent
import com.v2ray.ang.dto.supportsTcpPing
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.vm.ProfileLink
import com.v2ray.ang.vm.observeLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlin.time.TimeSource

internal object RealPingExecutionLimiter {
    private val customConfigMutex = Mutex()
    val batch = Mutex()

    suspend fun <T> run(configType: EConfigType, block: suspend () -> T): T {
        // Custom profiles bypass speed-test trimming and start complete Xray configs.
        // Parallel teardown can abort the native probe process, so serialize their
        // JNI measurements globally across batches.
        return if (configType == EConfigType.CUSTOM) {
            customConfigMutex.withLock { block() }
        } else {
            block()
        }
    }
}

/**
 * Worker that runs a batch of real-ping tests independently.
 * Each batch owns its own CoroutineScope/dispatcher and can be cancelled separately.
 */
class RealPingWorkerService(
    private val context: Context,
    private val guids: List<String>,
    private val onlyTcp: Boolean = false,
    private val onEvent: (RealPingEvent) -> Unit = {}
) {
    private val job = SupervisorJob()
    private val concurrency = SettingsManager.getRealPingConcurrency()
    private val dispatcher = Executors.newFixedThreadPool(concurrency).asCoroutineDispatcher()
    private val scope = CoroutineScope(job + dispatcher + CoroutineName("RealPingBatchWorker"))

    private val progressLock = Any()
    private var completed = 0

    init {
        job.invokeOnCompletion { dispatcher.close() }
    }

    fun start() {
        scope.launch {
            try {
                val lease = com.v2ray.ang.handler.RelayBackupRestore.enterBackground(context)
                if (lease == null) {
                    if (isActive) onEvent(RealPingEvent.Finish("error"))
                    return@launch
                }
                job.invokeOnCompletion { lease.close() }
                RealPingExecutionLimiter.batch.withLock {
                    val network = MutableStateFlow(ProbeLink())
                    val monitor = launch(Dispatchers.Default) {
                        observeLink(context).collect { current ->
                            network.value = network.value.update(current)
                        }
                    }
                    try {
                        withTimeoutOrNull(2_000) { network.first { it.link.handle >= 0 } }
                        val targets = guids.distinct()
                        val method = if (onlyTcp) PingMethod.Tcp else PingMethod.Real
                        val timeout = SettingsManager.getPingTimeoutMillis(method)
                        val url = SettingsManager.getDelayTestUrl()
                        val slots = Semaphore(concurrency)
                        coroutineScope {
                            for (guid in targets) launch(Dispatchers.Default) {
                                slots.withPermit {
                                    val profile = withContext(dispatcher) { MmkvManager.decodeServerConfig(guid) }
                                    if (profile == null) {
                                        publish(guid, null, network.value, network, targets.size)
                                    } else {
                                        val measure: suspend () -> Unit = {
                                            checkServer(guid, profile, method, timeout, url, network, targets.size)
                                        }
                                        if (onlyTcp) measure() else RealPingExecutionLimiter.run(profile.configType, measure)
                                    }
                                }
                            }
                        }
                        if (isActive) onEvent(RealPingEvent.Finish("0"))
                    } finally {
                        monitor.cancel()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.w(AppConfig.TAG, "Ping batch failed: ${error.javaClass.simpleName}")
                if (isActive) onEvent(RealPingEvent.Finish("error"))
            } finally {
                job.complete()
            }
        }
    }

    fun cancel() {
        job.cancel()
    }

    private suspend fun checkServer(
        guid: String, profile: ProfileItem, method: PingMethod, timeout: Int, url: String,
        network: MutableStateFlow<ProbeLink>, total: Int,
    ) = coroutineScope {
        val before = network.value
        if (before.link.handle < 0 || (method == PingMethod.Tcp && !profile.supportsTcpPing())) {
            publish(guid, null, before, network, total)
            return@coroutineScope
        }
        onEvent(RealPingEvent.Row(guid, active = true))
        val probe = async(dispatcher) {
            try {
                if (method == PingMethod.Tcp) startTcping(profile, timeout, before.link)
                else startRealPing(guid, url, before.link)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.w(AppConfig.TAG, "Ping ${method.name} failed for profile $guid: ${error.javaClass.simpleName}")
                -1L
            }
        }
        val result = withTimeoutOrNull(timeout.toLong()) { ProbeOutcome(probe.await()) }
        if (result == null) LogUtil.w(AppConfig.TAG, "Ping ${method.name} timed out for profile $guid after ${timeout}ms")
        publish(guid, if (result == null) -1L else result.delay, before, network, total)
        // Keep the native slot occupied until JNI returns, even when the UI has its timeout result.
        probe.join()
    }

    private fun publish(
        guid: String, delay: Long?, before: ProbeLink, network: MutableStateFlow<ProbeLink>, total: Int,
    ) {
        synchronized(progressLock) {
            if (!scope.isActive) return
            if (delay != null && before == network.value) {
                onEvent(RealPingEvent.Result(guid, delay, before.link.network.name, System.currentTimeMillis()))
            }
            onEvent(RealPingEvent.Row(guid, active = false))
            completed++
            onEvent(RealPingEvent.Progress("$completed/$total"))
        }
    }

    private fun startRealPing(guid: String, url: String, link: ProfileLink): Long? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val active = manager.activeNetwork ?: return null
        // Native sockets use the process default network. Refuse to nest the probe inside a VPN.
        if (active != link.physicalNetwork ||
            manager.getNetworkCapabilities(active)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) != true
        ) return null
        val config = CoreConfigManager.getV2rayConfig4Speedtest(context, guid)
        if (!config.status) return null
        return CoreNativeManager.measureOutboundDelay(config.content, url)
    }

    private fun startTcping(config: ProfileItem, timeout: Int, link: ProfileLink): Long? {
        val host = config.server?.takeIf(String::isNotBlank) ?: return null
        val port = config.serverPort?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val physical = link.physicalNetwork ?: return null
        physical.socketFactory.createSocket().use { socket ->
            val endpoint = InetSocketAddress(physical.getByName(host), port)
            val start = TimeSource.Monotonic.markNow()
            socket.connect(endpoint, timeout)
            return start.elapsedNow().inWholeMilliseconds
        }
    }

    private data class ProbeOutcome(val delay: Long?)

}

internal data class ProbeLink(val link: ProfileLink = ProfileLink(), val revision: Long = 0) {
    fun update(current: ProfileLink): ProbeLink =
        if (link.handle == current.handle && link.network == current.network) this
        else ProbeLink(current, revision + 1)
}
