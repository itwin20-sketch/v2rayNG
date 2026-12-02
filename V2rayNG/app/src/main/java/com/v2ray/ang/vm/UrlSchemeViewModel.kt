package com.v2ray.ang.vm

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class UrlSchemeViewModel(application: Application) : BaseViewModel(application) {

    sealed interface UrlSchemeViewModelEvent : ViewModelEvent {
        data class ImportFinished(val imported: Boolean) : UrlSchemeViewModelEvent
    }

    private var received = false
    private var pending: String? = null
    private val _confirming = MutableStateFlow(false)
    internal val confirming = _confirming.asStateFlow()

    fun receive(source: Intent) {
        if (received) return
        received = true
        val uri = source.data?.takeIf { it.isHierarchical }
        val text = try {
            when (source.action) {
                Intent.ACTION_SEND -> if (source.type == "text/plain") {
                    source.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                } else null
                Intent.ACTION_VIEW -> when (uri?.takeIf { it.scheme == "v2rayng" }?.host) {
                    "install-config", "install-sub" -> uri.getQueryParameter("url")
                    else -> null
                }
                else -> null
            }
        } catch (error: RuntimeException) {
            LogUtil.w(AppConfig.TAG, "Shared VPN text could not be read (${error.javaClass.simpleName})")
            null
        }
        if (text.isNullOrBlank() || text.length > MAX_SHARED_TEXT) {
            toastError(R.string.toast_failure)
            viewModelScope.launch { _viewModelEvent.send(UrlSchemeViewModelEvent.ImportFinished(false)) }
            return
        }
        // Android has already decoded getQueryParameter; shared plain text must stay literal.
        val fragment = uri?.fragment?.takeIf { source.action == Intent.ACTION_VIEW }
        pending = if (!fragment.isNullOrEmpty() && Uri.parse(text).fragment.isNullOrEmpty()) "$text#$fragment" else text
        _confirming.value = true
    }

    fun confirm() {
        val input = pending ?: return
        cancel()
        viewModelScope.launch {
            val imported = try {
                withContext(Dispatchers.IO) {
                    val (profiles, subscriptions) = AngConfigManager.importBatchConfig(input, "", true)
                    profiles > 0 || subscriptions > 0
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.w(AppConfig.TAG, "Shared VPN import failed (${error.javaClass.simpleName})")
                false
            }
            toast(if (imported) R.string.import_subscription_success else R.string.import_subscription_failure)
            _viewModelEvent.send(UrlSchemeViewModelEvent.ImportFinished(imported))
        }
    }

    fun cancel() {
        pending = null
        _confirming.value = false
    }

    private companion object {
        const val MAX_SHARED_TEXT = 1_048_576
    }
}
