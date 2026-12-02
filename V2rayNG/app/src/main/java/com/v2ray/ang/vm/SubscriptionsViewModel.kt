package com.v2ray.ang.vm

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.SubscriptionUpdateResult
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.extension.moveItem
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SubscriptionUpdater
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.QRCodeDecoder
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SubscriptionsViewModel(application: Application) : BaseViewModel(application) {
    private var qrCodeJob: Job? = null
    private val _qrCode = MutableStateFlow<Bitmap?>(null)
    internal val qrCode = _qrCode.asStateFlow()
    private val subscriptions: MutableList<SubscriptionCache> =
        MmkvManager.decodeSubscriptions().toMutableList()

    private val _subsFlow = MutableStateFlow(subscriptions.toList())
    val subsFlow: StateFlow<List<SubscriptionCache>> = _subsFlow.asStateFlow()

    private var serverCountJob: Job? = null
    private val _serverCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    internal val serverCounts = _serverCounts.asStateFlow()

    fun getAll(): List<SubscriptionCache> = subscriptions.toList()

    fun reload() {
        subscriptions.clear()
        subscriptions.addAll(MmkvManager.decodeSubscriptions())
        _subsFlow.value = subscriptions.toList()
        val ids = subscriptions.map(SubscriptionCache::guid)
        serverCountJob?.cancel()
        serverCountJob = viewModelScope.launch {
            _serverCounts.value = withContext(Dispatchers.IO) {
                ids.associateWith { MmkvManager.decodeServerList(it).size }
            }
        }
    }

    fun remove(subId: String): Boolean {
        val changed = subscriptions.removeAll { it.guid == subId }
        if (changed) {
            SettingsManager.removeSubscriptionWithDefault(subId)
            SettingsChangeManager.makeSetupGroupTab()
        }
        _subsFlow.value = subscriptions.toList()
        return changed
    }

    fun update(subId: String, item: SubscriptionItem) {
        val idx = subscriptions.indexOfFirst { it.guid == subId }
        if (idx >= 0) {
            subscriptions[idx] = SubscriptionCache(subId, item)
            MmkvManager.encodeSubscription(subId, item)
        }
        _subsFlow.value = subscriptions.toList()
    }

    internal fun setSubscriptionEnabled(id: String, enabled: Boolean) =
        updateSubscriptionPresentation(id, reschedule = true) { it.copy(enabled = enabled) }

    internal fun setSubscriptionColor(id: String, color: Int?) =
        updateSubscriptionPresentation(id, reschedule = false) { it.copy(catalogColor = color) }

    private fun updateSubscriptionPresentation(id: String, reschedule: Boolean, edit: (SubscriptionItem) -> SubscriptionItem) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                val changed = MmkvManager.updateSubscriptionPresentation(id, edit)
                if (changed && reschedule) SubscriptionUpdater.syncOne(app, id)
                changed
            }
            if (saved) {
                reload()
                SettingsChangeManager.makeSetupGroupTab()
            }
        }
    }

    internal suspend fun usesSmartConnect(id: String): Boolean = withContext(Dispatchers.IO) {
        MmkvManager.subscriptionUsedBySmartConnect(id)
    }

    internal fun shareQRCode(url: String) {
        dismissQRCode()
        qrCodeJob = viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) { QRCodeDecoder.createQRCode(url) }
            if (bitmap == null) toastError(R.string.toast_failure)
            _qrCode.value = bitmap
        }
    }

    fun shareClipboard(url: String) {
        Utils.setClipboard(app, url)
        toastSuccess(R.string.toast_success)
    }

    internal fun dismissQRCode() {
        qrCodeJob?.cancel()
        qrCodeJob = null
        _qrCode.value = null
    }

    fun move(fromGuid: String, toGuid: String) {
        val fromPosition = subscriptions.indexOfFirst { it.guid == fromGuid }
        val toPosition = subscriptions.indexOfFirst { it.guid == toGuid }
        if (subscriptions.moveItem(fromPosition, toPosition)) {
            MmkvManager.encodeSubsList(subscriptions.mapTo(mutableListOf()) { it.guid })
            SettingsChangeManager.makeSetupGroupTab()
            _subsFlow.value = subscriptions.toList()
        }
    }

    internal fun importClipboard() = importText(Utils.getClipboard(app))

    internal fun importText(text: String) {
        if (isLoading.value) return
        launchLoading {
            try {
                var update: SubscriptionUpdateResult? = null
                val (profiles, importedSubscriptions) = withContext(Dispatchers.IO) {
                    val input = text.trim().trimStart('\uFEFF').trim()
                    AngConfigManager.importBatchConfig(input, "", true) { update = it }
                }
                if (profiles + importedSubscriptions > 0) {
                    SettingsChangeManager.makeSetupGroupTab()
                    reload()
                    val result = update
                    if (result != null && result.unsupportedClientCount == result.failureCount && result.failureCount > 0) {
                        toastError(R.string.subscription_unsupported_client)
                    } else if (result != null && result.failureCount > 0) {
                        toast(getString(R.string.title_update_subscription_result, result.configCount,
                            result.successCount, result.failureCount, result.skipCount))
                    } else toastSuccess(R.string.toast_success)
                } else {
                    toastError(R.string.toast_failure)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Subscription import failed: ${error.javaClass.simpleName}")
                toastError(R.string.toast_failure)
            }
        }
    }

    private val _refreshing = MutableStateFlow<Set<String>>(emptySet())
    internal val refreshing = _refreshing.asStateFlow()
    // WorkManager runs in a separate process. Query it only while the subscriptions screen is visible.
    internal val backgroundRefresh = flow {
        var previouslyRunning = emptySet<String>()
        while (true) {
            if (_subsFlow.value.any { it.subscription.enabled && SubscriptionUpdater.effectiveInterval(it.subscription) > 0 }) {
                val running = try {
                    SubscriptionUpdater.runningUpdates(app)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    LogUtil.w(AppConfig.TAG, "Could not read subscription work status (${error.javaClass.simpleName})")
                    emptySet()
                }
                if (previouslyRunning.any { it !in running }) reload()
                previouslyRunning = running
                emit(running)
            } else if (previouslyRunning.isNotEmpty()) {
                previouslyRunning = emptySet()
                emit(previouslyRunning)
            }
            delay(2_000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), emptySet())
    private val _batchProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    internal val batchProgress = _batchProgress.asStateFlow()
    private var updateJob: Job? = null

    fun updateSubscriptions(subId: String? = null) {
        if (isLoading.value || updateJob?.isActive == true) return
        updateJob = viewModelScope.launch {
            try {
                val targets = withContext(Dispatchers.IO) {
                    MmkvManager.decodeSubscriptions().filter {
                        it.subscription.enabled && it.subscription.url.isNotBlank() &&
                            (subId == null || it.guid == subId)
                    }
                }
                if (subId == null && targets.isNotEmpty()) _batchProgress.value = 0 to targets.size
                var result = SubscriptionUpdateResult()
                val refreshed = mutableListOf<String>()
                for ((index, target) in targets.withIndex()) {
                    _refreshing.value = setOf(target.guid)
                    val current = withContext(Dispatchers.IO) { AngConfigManager.updateConfigViaSub(target) }
                    result += current
                    if (current.successCount > 0) refreshed.add(target.guid)
                    if (subId == null) _batchProgress.value = index + 1 to targets.size
                }
                if (refreshed.isNotEmpty()) {
                    withContext(Dispatchers.IO) { SubscriptionUpdater.scheduleTests(app, refreshed) }
                }

                when {
                    result.unsupportedClientCount > 0 && result.unsupportedClientCount == result.failureCount && result.successCount == 0 ->
                        toastError(R.string.subscription_unsupported_client)

                    result.successCount + result.failureCount + result.skipCount == 0 ->
                        toast(R.string.title_update_subscription_no_subscription)

                    result.successCount > 0 && result.failureCount + result.skipCount == 0 ->
                        toast(
                            getQuantityString(
                                R.plurals.title_update_config_count,
                                result.configCount,
                                result.configCount,
                            )
                        )

                    else ->
                        toast(getString(R.string.title_update_subscription_result, result.configCount, result.successCount, result.failureCount, result.skipCount))
                }
                if (result.configCount > 0) {
                    SettingsChangeManager.makeSetupGroupTab()
                }
                reload()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.w(AppConfig.TAG, "Subscription refresh failed (${error.javaClass.simpleName})")
                toastError(R.string.toast_failure)
            } finally {
                _refreshing.value = emptySet()
                _batchProgress.value = null
            }
        }
    }
}
