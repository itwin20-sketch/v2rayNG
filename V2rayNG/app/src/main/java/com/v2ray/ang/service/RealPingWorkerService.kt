package com.v2ray.ang.service

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.dto.CatalogPingBatch
import com.v2ray.ang.dto.PingVerificationIssue
import com.v2ray.ang.dto.PingFailure
import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.adaptiveTcpTimeout
import com.v2ray.ang.dto.proxyFailure
import libv2ray.Libv2ray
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlin.time.TimeSource

internal object RealPingExecutionLimiter {
    private val customConfigMutex = Mutex()
    private val proxySlots = Semaphore(PROXY_PROBE_LIMIT)
    val batch = Mutex()

    suspend fun <T> run(configType: EConfigType, block: suspend () -> T): T {
        // Custom profiles bypass speed-test trimming and start complete Xray configs.
        // Parallel teardown can abort the native probe process, so serialize their
        // JNI measurements globally across batches.
        return if (configType == EConfigType.CUSTOM) {
            customConfigMutex.withLock { proxySlots.withPermit { block() } }
        } else {
            proxySlots.withPermit { block() }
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
    private val interactive: Boolean = true,
    private val onEvent: (RealPingEvent) -> Unit = {}
) {
    private val job = SupervisorJob()
    private val concurrency = pingBatchWidth(SettingsManager.getRealPingConcurrency(),
        !interactive || context.getSystemService(ActivityManager::class.java)?.isLowRamDevice != false)
    private val dispatcher = Executors.newFixedThreadPool(concurrency).asCoroutineDispatcher()
    private val scope = CoroutineScope(job + dispatcher + CoroutineName("RealPingBatchWorker"))

    private val progressLock = Any()
    private var completed = 0
    private val progressCadence = PingProgressCadence()
    private val tcpProbes = TcpBatchProbes<ProbeOutcome>(SystemClock::elapsedRealtime)
    private var unverifiedRevision = -1L
    private val unverified = mutableMapOf<String, PingMethod>()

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
                        val url = SettingsManager.getSmartPingUrl()
                        drainPingQueue(targets, concurrency) { guid ->
                            val profile = MmkvManager.decodeServerConfig(guid)
                            if (profile == null) {
                                publish(guid, null, ProbeOutcome(issue = PingVerificationIssue.ProfileMissing),
                                    network.value, network, targets.size)
                            } else {
                                checkServer(guid, profile, url, network, targets.size)
                            }
                        }
                        if (isActive) {
                            val current = network.value
                            val batch = CatalogPingBatch(current.link.network.name,
                                if (onlyTcp) PingMethod.Tcp else PingMethod.Real,
                                if (unverifiedRevision == current.revision) unverified.toMap() else emptyMap())
                            onEvent(RealPingEvent.Finish("0", batch))
                        }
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
        guid: String, profile: ProfileItem, url: String?,
        network: MutableStateFlow<ProbeLink>, total: Int,
    ) {
        val before = network.value
        val link = before.link
        val method = when {
            link.handle < 0 -> null
            !onlyTcp && context.nativeUsesPhysical(link) -> PingMethod.Real
            profile.supportsTcpPing() -> PingMethod.Tcp
            else -> null
        }
        if (method == null) {
            val issue = when {
                link.handle < 0 -> PingVerificationIssue.NoPhysicalNetwork
                onlyTcp -> PingVerificationIssue.TcpUnsupported
                else -> PingVerificationIssue.ProxyRouteNotConfirmed
            }
            publish(guid, null, ProbeOutcome(issue = issue), before, network, total)
            return
        }
        onEvent(RealPingEvent.Row(guid, active = true))
        val outcome = if (method == PingMethod.Real) {
            RealPingExecutionLimiter.run(profile.configType) {
                when {
                    before != network.value -> ProbeOutcome(issue = PingVerificationIssue.NetworkChanged)
                    url == null -> ProbeOutcome(issue = PingVerificationIssue.TargetUnavailable)
                    else -> startRealPing(guid, url, link)
                }
            }
        } else {
            val host = profile.server?.takeIf(String::isNotBlank)
            val port = profile.serverPort?.toIntOrNull()?.takeIf { it in 1..65535 }
            if (host == null || port == null) {
                ProbeOutcome()
            } else {
                val ceiling = SettingsManager.getPingTimeoutMillis(method)
                val previous = MmkvManager.decodeServerAffiliationInfo(guid)?.pingMeasurements
                    ?.get(PingMeasurement.key(link.network.name, method))
                val last = previous?.delayMillis?.takeIf { it > 0 } ?: previous?.lastValidDelay
                val timeout = adaptiveTcpTimeout(ceiling, last, retry = false)
                val key = TcpProbeKey(before.revision, host, port, timeout, ceiling)
                tcpProbes.measure(key) {
                    val first = startTcping(host, port, timeout, link)
                    if (first.failure != null && scope.isActive && before == network.value && context.physicalAvailable(link)) {
                        val retry = startTcping(host, port, ceiling, link)
                        if (retry.failure == first.failure) retry.copy(confirmed = true) else retry
                    } else first
                }
            }
        }
        publish(guid, method, outcome, before, network, total)
    }

    private fun publish(
        guid: String, method: PingMethod?, outcome: ProbeOutcome?, before: ProbeLink,
        network: MutableStateFlow<ProbeLink>, total: Int,
    ) {
        synchronized(progressLock) {
            if (!scope.isActive) return
            val issue = outcome?.issue ?: when {
                before != network.value -> PingVerificationIssue.NetworkChanged
                method == null || outcome == null || outcome.delay < 0 && outcome.failure == null ->
                    PingVerificationIssue.NoUsableResult
                !context.physicalAvailable(before.link) -> PingVerificationIssue.NoPhysicalNetwork
                method == PingMethod.Real && !context.nativeUsesPhysical(before.link) -> PingVerificationIssue.ProxyRouteNotConfirmed
                else -> null
            }
            val attemptedMethod = method ?: if (onlyTcp) PingMethod.Tcp else PingMethod.Real
            if (issue != null && before.revision >= unverifiedRevision) {
                if (before.revision > unverifiedRevision) {
                    unverifiedRevision = before.revision
                    unverified.clear()
                }
                unverified[guid] = attemptedMethod
            }
            if (issue == null && method != null && outcome != null) {
                onEvent(RealPingEvent.Result(guid, outcome.delay, before.link.network.name,
                    System.currentTimeMillis(), method, outcome.failure, outcome.confirmed))
            } else {
                onEvent(RealPingEvent.Result(guid, 0, before.link.network.name, System.currentTimeMillis(),
                    attemptedMethod, PingFailure.Unverified, confirmed = false, verificationIssue = issue))
            }
            onEvent(RealPingEvent.Row(guid, active = false))
            completed++
            if (progressCadence.shouldPublish(completed, total, SystemClock.elapsedRealtime())) {
                onEvent(RealPingEvent.Progress("$completed/$total"))
            }
        }
    }

    private fun startRealPing(guid: String, url: String, link: ProfileLink): ProbeOutcome? {
        val config = CoreConfigManager.getV2rayConfig4Speedtest(context, guid)
        if (!config.status) return ProbeOutcome(issue = PingVerificationIssue.ProbeConfigUnavailable)
        if (!context.nativeUsesPhysical(link)) return ProbeOutcome(issue = PingVerificationIssue.ProxyRouteNotConfirmed)
        return try {
            val delay = Libv2ray.measureOutboundDelay(config.content, url)
            if (delay >= 0) ProbeOutcome(delay) else null
        } catch (error: Exception) {
            val failure = proxyFailure(error.message.orEmpty())
            if (failure == PingFailure.Unverified) null else ProbeOutcome(failure = failure)
        }
    }

    private suspend fun startTcping(host: String, port: Int, timeout: Int, link: ProfileLink): ProbeOutcome {
        val physical = link.physicalNetwork ?: return ProbeOutcome()
        return try {
            physical.socketFactory.createSocket().use { socket ->
                suspendCancellableCoroutine { continuation ->
                    // Closing this probe's socket unblocks connect without touching the service or native core.
                    continuation.invokeOnCancellation { runCatching { socket.close() } }
                    val result = runCatching {
                        val endpoint = InetSocketAddress(physical.getByName(host), port)
                        if (!continuation.isActive) return@suspendCancellableCoroutine
                        val start = TimeSource.Monotonic.markNow()
                        socket.connect(endpoint, timeout)
                        ProbeOutcome(start.elapsedNow().inWholeMilliseconds)
                    }
                    continuation.resumeWith(result)
                }
            }
        } catch (_: java.net.UnknownHostException) {
            ProbeOutcome(failure = PingFailure.Dns)
        } catch (_: java.net.SocketTimeoutException) {
            ProbeOutcome(failure = PingFailure.Timeout)
        } catch (_: java.net.ConnectException) {
            ProbeOutcome(failure = PingFailure.Tcp)
        } catch (_: java.io.IOException) {
            ProbeOutcome()
        }
    }

    private data class ProbeOutcome(
        val delay: Long = -1,
        val failure: PingFailure? = null,
        val confirmed: Boolean = false,
        val issue: PingVerificationIssue? = null,
    )
}

internal data class ProbeLink(val link: ProfileLink = ProfileLink(), val revision: Long = 0) {
    fun update(current: ProfileLink): ProbeLink =
        if (link.sameUpstream(current)) this
        else ProbeLink(current, revision + 1)
}

private fun Context.physicalAvailable(link: ProfileLink): Boolean {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return false
    val physical = link.physicalNetwork ?: return false
    return manager.getNetworkCapabilities(physical)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) == true
}

private fun Context.nativeUsesPhysical(link: ProfileLink): Boolean {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return false
    return link.physicalNetwork != null && manager.activeNetwork == link.physicalNetwork &&
        manager.boundNetworkForProcess.let { it == null || it == link.physicalNetwork } && physicalAvailable(link)
}

// The daemon owns native jobs. A superseded or timed-out JNI call can finish but cannot publish.
internal suspend fun CoroutineScope.measureFailoverReserves(
    context: Context, guids: List<String>, link: ProfileLink, current: () -> Boolean,
): Map<String, Long> {
    if (!current() || !context.nativeUsesPhysical(link)) return emptyMap()
    val url = SettingsManager.getSmartPingUrl() ?: return emptyMap()
    val results = java.util.concurrent.ConcurrentHashMap<String, Long>()
    val jobs = guids.map { guid ->
        launch {
            try {
                if (!current() || !context.nativeUsesPhysical(link)) return@launch
                val profile = MmkvManager.decodeServerConfig(guid) ?: return@launch
                RealPingExecutionLimiter.run(profile.configType) {
                    if (!isActive || !current()) return@run
                    val config = CoreConfigManager.getV2rayConfig4Speedtest(context, guid)
                    if (!config.status || !isActive || !current() || !context.nativeUsesPhysical(link)) return@run
                    val delay = Libv2ray.measureOutboundDelay(config.content, url)
                    if (delay >= 0 && isActive && current() && context.nativeUsesPhysical(link)) {
                        results[guid] = delay.coerceAtLeast(1L)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.w(AppConfig.TAG, "VPN failover probe $guid: ${error.javaClass.simpleName}")
            }
        }
    }
    try {
        withTimeoutOrNull(2_000L) { jobs.forEach { it.join() } }
        return if (current() && context.nativeUsesPhysical(link)) results.toMap() else emptyMap()
    } finally {
        jobs.forEach { it.cancel() }
    }
}
