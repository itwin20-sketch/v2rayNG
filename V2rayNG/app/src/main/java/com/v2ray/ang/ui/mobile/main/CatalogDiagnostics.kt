package com.v2ray.ang.ui.mobile.main

import com.v2ray.ang.dto.RealPingResult
import com.v2ray.ang.dto.PingMeasurement
import com.v2ray.ang.dto.PingMethod
import com.v2ray.ang.handler.CatalogRefreshEvent

/** Temporary, in-memory report for the catalog. Only typed outcomes and session-local numbers are copied. */
internal enum class CatalogDiagnosticProtocol { XhttpReality, Reality, Hysteria2, Other, Unknown }

internal data class CatalogDiagnosticRow(val exclusion: CatalogExclusion, val protocol: CatalogDiagnosticProtocol)

internal data class CatalogDiagnosticStorage(
    val indexPosition: Int?,
    val payloadFingerprint: Int?,
    val measurements: Map<String, PingMeasurement>,
)

internal class CatalogDiagnostics {
    private val ids = mutableMapOf<String, Int>()
    private val snapshots = ArrayDeque<String>()
    private var sequence = 0
    private var previousStorage = emptyMap<String, CatalogDiagnosticStorage>()

    val report: String get() = snapshots.joinToString("\n\n")

    internal fun trackedProfiles(): Set<String> = ids.keys.toSet()

    fun capture(
        summary: CatalogDiagnosticCounts,
        reasons: Map<String, CatalogDiagnosticRow>,
        outcomes: Map<String, RealPingResult>,
        storage: Map<String, CatalogDiagnosticStorage> = emptyMap(),
        refreshes: List<CatalogRefreshEvent> = emptyList(),
    ) {
        val snapshot = buildString {
            appendLine("Snapshot ${++sequence} | ${summary.scope.name}")
            appendLine("MMKV indexed=${summary.indexed} payloads=${summary.payloads} VM=${summary.viewModel} candidates=${summary.candidates} shown=${summary.shown} lazyRows=${summary.lazyRows}")
            appendLine("VPN=${summary.vpn} testing=${summary.testing} hideUnavailable=${summary.hideUnavailable} favorites=${summary.favorites} search=${summary.search} region=${summary.region} network=${summary.network.name} grouped=${summary.grouped} regionValue=${summary.regionValue?.name ?: "Any"} vmSearch=${summary.vmSearch} collapsed=${summary.collapsed} runningReveal=${summary.runningReveal} storedHideUnavailable=${summary.storedHideUnavailable} pingMode=${summary.pingMode.name} manualFavorites=${summary.manualFavorites} sortDelay=${summary.sortDelay} sortReliability=${summary.sortReliability} unavailableLast=${summary.unavailableLast}")
            for (event in refreshes) {
                appendLine("Subscription ${event.phase.name} indexed=${event.indexed} parsed=${event.parsed}")
            }
            for ((guid, row) in reasons.entries.take(60)) {
                if (guid !in ids && ids.size >= 300) continue
                append("Row ${ids.getOrPut(guid) { ids.size + 1 }} | ${row.protocol.name} | ${row.exclusion.name}")
                storage[guid]?.let { current ->
                    val prior = previousStorage[guid]
                    append(" | index=${current.indexPosition ?: "absent"} profile=${if (current.payloadFingerprint == null) "missing" else "present"}")
                    if (prior != null) {
                        append(" delta(index=${prior.indexPosition != current.indexPosition}, config=${prior.payloadFingerprint != current.payloadFingerprint}, ping=${prior.measurements != current.measurements})")
                    }
                    for ((network, label) in listOf("Wifi" to "WiFi", "Mobile" to "LTE", "Other" to "Other", "Offline" to "Offline")) {
                        for ((method, methodLabel) in listOf("Tcp" to "TCP", "Real" to "Proxy")) {
                            val sample = current.measurements["$network:$method"] ?: continue
                            val result = when {
                                sample.failedOnce -> "Unconfirmed"
                                sample.delayMillis > 0 -> "${sample.delayMillis}ms"
                                sample.delayMillis < 0 -> "ConfirmedFailure"
                                else -> "NoConfirmedResult"
                            }
                            append(" | MMKV $methodLabel $label $result")
                            sample.failure?.let { append(" ${it.name}") }
                        }
                    }
                }
                outcomes[guid]?.let { ping ->
                    val method = when (ping.measurementKey.substringAfter(':')) {
                        "Real" -> "Proxy"
                        "Tcp" -> "TCP"
                        else -> "Unknown"
                    }
                    val network = when (ping.measurementKey.substringBefore(':')) {
                        "Wifi" -> "WiFi"
                        "Mobile" -> "LTE"
                        else -> "Unknown"
                    }
                    val result = when {
                        ping.unverified -> "Unverified"
                        ping.delayMillis > 0 -> "Success"
                        ping.delayMillis < 0 -> "ConfirmedFailure"
                        else -> "NoConfirmedResult"
                    }
                    append(" | $method $network $result")
                    ping.verificationIssue?.let { append(" ${it.name}") }
                    ping.failure?.let { append(" ${it.name}") }
                }
                appendLine()
            }
            if (reasons.size > 60 || ids.size >= 300) appendLine("Row limit reached")
        }
        previousStorage = storage.filterKeys(ids::containsKey)
        if (snapshots.size == 8) snapshots.removeFirst()
        snapshots.addLast(snapshot)
    }
}

internal enum class CatalogDiagnosticScope { Subscription, All, Local }

internal data class CatalogDiagnosticCounts(
    val scope: CatalogDiagnosticScope,
    val indexed: Int,
    val payloads: Int,
    val viewModel: Int,
    val candidates: Int,
    val shown: Int,
    val lazyRows: Int,
    val vpn: Boolean,
    val testing: Boolean,
    val hideUnavailable: Boolean,
    val favorites: Boolean,
    val search: Boolean,
    val region: Boolean,
    val network: ProfileMode,
    val grouped: Boolean,
    val sortDelay: Boolean,
    val sortReliability: Boolean,
    val unavailableLast: Boolean,
    val regionValue: ServerRegion? = null,
    val vmSearch: Boolean = false,
    val collapsed: Int = 0,
    val runningReveal: Boolean = false,
    val storedHideUnavailable: Boolean = false,
    val pingMode: PingMethod = PingMethod.Real,
    val manualFavorites: Boolean = false,
)
