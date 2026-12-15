package com.v2ray.ang.ui.mobile.main

import com.v2ray.ang.dto.VpnSession
import android.graphics.Bitmap
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.LocateTarget
import com.v2ray.ang.dto.ProxyTrafficSample
import com.v2ray.ang.dto.RealPingResult
import com.v2ray.ang.dto.entities.ProfileItem
import java.util.UUID

/** Locale-neutral state formatted only when it reaches the main UI. */
sealed interface MainStatus {
    data object Disconnected : MainStatus
    data object Connected : MainStatus
    data object Testing : MainStatus
    data class TestProgress(val progress: String) : MainStatus
    data class ConnectionTest(val result: ConnectionTestResult) : MainStatus
}

internal data class HomeTraffic(
    val sample: ProxyTrafficSample,
    val recentRates: List<Long>,
)

/**
 * Main UI state
 */
enum class ConnectionTransition { Connecting, Reconnecting }

data class MainUiState(
    val groups: List<GroupMapItem> = emptyList(),
    val selectedGroupId: String = "",
    val selectedGuid: String? = null,
    val isRunning: Boolean = false,
    val speedEnabled: Boolean = false,
    val runningServerGuid: String? = null,
    val connectedAtElapsedMillis: Long? = null,
    val connectionTest: ConnectionTestResult? = null,
    val connectionError: Boolean = false,
    val connectionTransition: ConnectionTransition? = null,
    val profileManualStop: Int = 0,
    val isTesting: Boolean = false,
    val bulkPingProgress: String? = null,
    val status: MainStatus = MainStatus.Disconnected,
    val searchQuery: String = "",
    val locateTarget: LocateTarget? = null,
    val confirmRemove: Boolean = false,
    val doubleColumnDisplay: Boolean = false,
    val shareQRCodeBitmap: Bitmap? = null
)

/**
 * All possible user interaction intents
 */
sealed interface MainAction {
    data object Initialize : MainAction
    data object RefreshGroups : MainAction
    data object ToggleService : MainAction
    data object TestCurrentServer : MainAction
    data object TestAllServers : MainAction
    data object TestRealAllServers : MainAction
    data object CancelTesting : MainAction
    data object RemoveAllServers : MainAction
    data object RemoveDuplicateServers : MainAction
    data object RemoveInvalidServers : MainAction
    data object SortByTestResults : MainAction
    data object UpdateSubscriptions : MainAction
    data class UpdateGroupSubscription(val groupId: String) : MainAction
    data object ExportAll : MainAction

    data object ImportQRcode : MainAction
    data object ImportClipboard : MainAction
    data object ImportConfigLocal : MainAction
    data class ImportManually(val type: Int) : MainAction
    data object RestartService : MainAction
    data object LocateSelectedServer : MainAction

    data class SelectGroup(val groupId: String) : MainAction
    data class SelectServer(val guid: String) : MainAction
    data class RemoveServer(val guid: String) : MainAction
    data class EditServer(val guid: String, val profile: ProfileItem) : MainAction
    data class Search(val query: String) : MainAction
    data class ShareQRCode(val guid: String) : MainAction
    data class ShareClipboard(val guid: String) : MainAction
    data class ShareFullContent(val guid: String) : MainAction
    data object DismissQRCodeDialog : MainAction

    data class ImportBatchConfig(val configText: String) : MainAction

    data class LocateHandled(val target: LocateTarget) : MainAction
    data class MoveServer(val groupId: String, val fromGuid: String, val toGuid: String) : MainAction
    data object Exit : MainAction
}

/**
 * Events received from background V2Ray Core and Test services
 */
sealed class MainServiceEvent {
    data class StateRunning(val session: VpnSession?) : MainServiceEvent()
    data object StateNotRunning : MainServiceEvent()
    data class StateStartSuccess(val session: VpnSession?) : MainServiceEvent()
    data class StateStartFailure(val message: String? = null) : MainServiceEvent()
    data object StateStopSuccess : MainServiceEvent()
    data object ProfileManualStop : MainServiceEvent()
    internal data class Doctor(val id: String, val probe: com.v2ray.ang.dto.DoctorProbe) : MainServiceEvent()
    internal data class SmartHealth(val id: String, val probe: SmartProbe?) : MainServiceEvent()
    data class ProxyTraffic(val sample: ProxyTrafficSample) : MainServiceEvent()
    data class MeasureDelayResult(val result: ConnectionTestResult, val requestId: String) : MainServiceEvent()
    data class MeasureDelayCancelled(val requestId: String) : MainServiceEvent()
    data class MeasureConfigRow(val row: com.v2ray.ang.dto.RealPingEvent.Row, val requestId: String) : MainServiceEvent()
    data class MeasureConfigSuccess(val result: RealPingResult, val requestId: String) : MainServiceEvent()
    data class MeasureConfigNotify(val progress: String, val requestId: String) : MainServiceEvent()
    data class MeasureConfigFinish(val requestId: String) : MainServiceEvent()
    data class MeasureConfigCancelled(val requestId: String) : MainServiceEvent()
}

/** Main-thread request ownership; a late reply must not complete a newer test. */
internal class MainTestRequests {
    data class Bulk(val id: String, val groupId: String)

    private var current: String? = null
    private var currentPending = false
    var bulk: Bulk? = null
        private set
    val isTesting: Boolean get() = currentPending || bulk != null

    fun beginCurrent(): String = UUID.randomUUID().toString().also {
        current = it
        currentPending = true
    }

    fun acceptCurrentResult(id: String): Boolean {
        if (id != current) return false
        // The service may send latency first and IP details in a second response.
        currentPending = false
        return true
    }

    fun completeCurrent(id: String): Boolean {
        if (id != current) return false
        invalidateCurrent()
        return true
    }

    fun invalidateCurrent(): Boolean {
        val wasPending = currentPending
        current = null
        currentPending = false
        return wasPending
    }

    fun beginBulk(groupId: String): Bulk = Bulk(UUID.randomUUID().toString(), groupId).also { bulk = it }

    fun completeBulk(id: String): Bulk? {
        val request = bulk?.takeIf { it.id == id } ?: return null
        bulk = null
        return request
    }

    fun cancelBulk() {
        bulk = null
    }
}
