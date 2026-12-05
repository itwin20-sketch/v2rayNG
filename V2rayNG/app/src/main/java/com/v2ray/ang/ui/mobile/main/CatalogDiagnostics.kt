package com.v2ray.ang.ui.mobile.main

import com.v2ray.ang.dto.RealPingResult

/** Temporary, in-memory report for the catalog. Only typed outcomes and session-local numbers are copied. */
internal enum class CatalogDiagnosticProtocol { XhttpReality, Reality, Hysteria2, Other, Unknown }

internal data class CatalogDiagnosticRow(val exclusion: CatalogExclusion, val protocol: CatalogDiagnosticProtocol)

internal class CatalogDiagnostics {
    private val ids = mutableMapOf<String, Int>()
    private val snapshots = ArrayDeque<String>()
    private var sequence = 0

    val report: String get() = snapshots.joinToString("\n\n")

    internal fun trackedProfiles(): Set<String> = ids.keys.toSet()

    fun capture(
        summary: CatalogDiagnosticCounts,
        reasons: Map<String, CatalogDiagnosticRow>,
        outcomes: Map<String, RealPingResult>,
    ) {
        val snapshot = buildString {
            appendLine("Snapshot ${++sequence} | ${summary.scope.name}")
            appendLine("MMKV indexed=${summary.indexed} payloads=${summary.payloads} VM=${summary.viewModel} candidates=${summary.candidates} shown=${summary.shown} lazyRows=${summary.lazyRows}")
            appendLine("VPN=${summary.vpn} testing=${summary.testing} hideUnavailable=${summary.hideUnavailable} favorites=${summary.favorites} search=${summary.search} region=${summary.region} network=${summary.network.name} grouped=${summary.grouped} sortDelay=${summary.sortDelay} sortReliability=${summary.sortReliability} unavailableLast=${summary.unavailableLast}")
            for ((guid, row) in reasons.entries.take(60)) {
                if (guid !in ids && ids.size >= 300) continue
                append("Row ${ids.getOrPut(guid) { ids.size + 1 }} | ${row.protocol.name} | ${row.exclusion.name}")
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
)
