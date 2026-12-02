package com.v2ray.ang.ui.mobile.base

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.ui.mobile.compose.AppTheme

abstract class BaseComponentActivity : AppCompatActivity() {

    protected open val protectsInterface = true
    private val smartLockPrompt by lazy { SmartLockPrompt(this) }

    protected fun authenticateSmartLock(success: () -> Unit) {
        if (!smartLockPrompt.authenticate(success)) {
            android.widget.Toast.makeText(this, R.string.relay_lock_unavailable, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    override fun onStart() {
        if (protectsInterface) SmartLock.started(this)
        super.onStart()
    }

    override fun onStop() {
        if (protectsInterface) SmartLock.stopped(this)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLocaleManager.onActivityCreated(this)
        enableEdgeToEdge()
        setContent {
            val locked by SmartLock.locked.collectAsStateWithLifecycle()
            val guarded = protectsInterface && locked
            AppTheme(showNotices = !guarded) {
                if (guarded) SmartLockScreen { authenticateSmartLock(SmartLock::unlock) }
                else ScreenContent()
            }
        }
    }

    @Composable
    protected abstract fun ScreenContent()
}