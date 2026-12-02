package com.v2ray.ang.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.vm.UrlSchemeViewModel
import kotlinx.coroutines.launch

class UrlSchemeActivity : BaseComponentActivity() {

    private val viewModel: UrlSchemeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observeViewModel()
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    when (event) {
                        is UrlSchemeViewModel.UrlSchemeViewModelEvent.ImportFinished -> {
                            startActivity(Intent(this@UrlSchemeActivity, MainActivity::class.java).apply {
                                if (event.imported) putExtra(AppConfig.EXTRA_REFRESH_AFTER_IMPORT, true)
                            })
                            finish()
                        }
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        androidx.compose.runtime.LaunchedEffect(Unit) { viewModel.receive(intent) }
        val confirming by viewModel.confirming.collectAsStateWithLifecycle()
        if (confirming) {
            val dismiss = { viewModel.cancel(); finish() }
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(stringResource(R.string.relay_share_import_title)) },
                text = { Text(stringResource(R.string.relay_share_import_body)) },
                confirmButton = {
                    TextButton(onClick = viewModel::confirm) { Text(stringResource(R.string.relay_share_import)) }
                },
                dismissButton = {
                    TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) }
                },
            )
        }
    }
}
