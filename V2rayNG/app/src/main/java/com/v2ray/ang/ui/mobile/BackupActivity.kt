package com.v2ray.ang.ui.mobile

import android.content.Intent
import android.app.Activity
import android.provider.DocumentsContract
import android.os.Bundle
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.v2ray.ang.handler.RelayBackupEnvelope
import com.v2ray.ang.handler.RelayBackupInterval
import com.v2ray.ang.handler.message
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import kotlinx.coroutines.delay
import com.v2ray.ang.util.Utils
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.WebDavConfig
import com.v2ray.ang.ui.mobile.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.GlassPreferenceGroup
import com.v2ray.ang.ui.mobile.compose.GlassSectionControls
import com.v2ray.ang.ui.mobile.compose.GlassSectionHeader
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.glassBackdrop
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.rememberReducedGlassEffects
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.mobile.compose.InputDialog
import com.v2ray.ang.ui.mobile.compose.InputField
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.SelectListDialog
import com.v2ray.ang.ui.mobile.compose.SettingsMenuItem
import com.v2ray.ang.vm.BackupViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

enum class BackupLocation(@StringRes val labelRes: Int) {
    Local(R.string.backup_location_local),
    WebDav(R.string.backup_location_webdav)
}

class BackupActivity : HelperBaseComponentActivity() {

    private val viewModel: BackupViewModel by viewModels()

    private val saveRelayDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        viewModel.finishRelayDocument(uri)
    }

    private val automaticFolderPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val uri = data?.data
        if (result.resultCode == Activity.RESULT_OK && data != null && uri != null) viewModel.setAutomaticFolder(uri, data.flags)
    }

    private fun chooseAutomaticFolder(initial: Uri? = null) {
        automaticFolderPicker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && initial != null) {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, initial)
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observeViewModel()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    viewModel.refreshAutomatic()
                    delay(5_000)
                }
            }
        }
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    when (event) {
                        is BackupViewModel.BackupViewModelEvent.ShareFile -> {
                            handleShareFile(event.filePath)
                        }

                        else -> {}
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        var export by remember { mutableStateOf<Boolean?>(null) }
        var previewUri by rememberSaveable { mutableStateOf<Uri?>(null) }
        val openRelayDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { previewUri = it }
        val preview by viewModel.preview.collectAsState()
        val restoring by viewModel.restoring.collectAsState()
        val restoreBlock by viewModel.restoreBlock.collectAsState()
        val busy by viewModel.isLoading.collectAsState()
        BackupScreen(
            automaticSection = { AutomaticBackupSection(busy) },
            onRelayExport = { if (!busy) export = false },
            onRelayShare = { if (!busy) export = true },
            onRelayPreview = { if (!busy) openRelayDocument.launch(arrayOf("*/*")) },
            isLoadingState = viewModel.isLoading,
            webDavConfigState = viewModel.webDavConfig,
            onBackupOptionSelected = { location ->
                when (location) {
                    BackupLocation.Local -> backupViaLocal()
                    BackupLocation.WebDav -> viewModel.backupViaWebDav(cacheDir, getString(R.string.app_name))
                }
            },
            onShareClick = { viewModel.shareBackup(cacheDir, getString(R.string.app_name)) },
            onRestoreOptionSelected = { location ->
                when (location) {
                    BackupLocation.Local -> launchFileChooser { uri -> uri?.let(viewModel::previewLegacyFromUri) }
                    BackupLocation.WebDav -> viewModel.previewViaWebDav()
                }
            },
            onCleanupProfiles = viewModel::cleanupProfileStorage,
            onWebDavSave = { config -> viewModel.saveWebDavConfig(config) },
            onBackClick = { finish() }
        )

        export?.let { share ->
            RelayBackupPasswordDialog(confirmPassword = true, allowUnencrypted = false, onDismiss = { export = null }) { password ->
                export = null
                val name = viewModel.generateBackupFileName("RELAY").removeSuffix(".zip") + ".relay"
                if (share) viewModel.exportRelay(null, password, name)
                else {
                    viewModel.prepareRelayDocument(name, password)
                    saveRelayDocument.launch(name)
                }
            }
        }
        previewUri?.let { uri ->
            RelayBackupPasswordDialog(confirmPassword = false, onDismiss = { previewUri = null }) { password ->
                previewUri = null
                viewModel.previewRelay(uri, password)
            }
        }
        if (restoring) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(R.string.title_configuration_restore)) },
                text = { CircularProgressIndicator() },
                confirmButton = {},
                properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            )
        }
        preview?.takeUnless { restoring }?.let { info ->
            AlertDialog(
                onDismissRequest = viewModel::clearPreview,
                title = { Text(stringResource(R.string.relay_backup_contents)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        restoreBlock?.let { block ->
                            val message = when (block.reason) {
                                com.v2ray.ang.handler.RelayBackupRestore.Blocker.Core ->
                                    if (block.alwaysOn) R.string.relay_restore_always_on else R.string.relay_restore_core_busy
                                com.v2ray.ang.handler.RelayBackupRestore.Blocker.BackgroundWork -> R.string.relay_restore_background_busy
                                com.v2ray.ang.handler.RelayBackupRestore.Blocker.OtherRestore -> R.string.relay_restore_other_busy
                                com.v2ray.ang.handler.RelayBackupRestore.Blocker.Storage -> R.string.relay_restore_storage_busy
                            }
                            Text(stringResource(message), color = MaterialTheme.colorScheme.error)
                            if (block.reason == com.v2ray.ang.handler.RelayBackupRestore.Blocker.Core) {
                                if (!block.alwaysOn) TextButton(onClick = viewModel::disconnectForRestore) {
                                    Text(stringResource(R.string.relay_restore_disconnect))
                                }
                                TextButton(onClick = {
                                    try {
                                        startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS))
                                    } catch (_: android.content.ActivityNotFoundException) {
                                        startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                                    }
                                }) { Text(stringResource(R.string.relay_restore_open_vpn_settings)) }
                            }
                        }
                        if (info.legacy) Text(stringResource(R.string.relay_backup_legacy))
                        else Text(stringResource(R.string.relay_backup_version, Utils.formatTimestamp(info.createdAt),
                            info.appVersion.orEmpty(), RelayBackupEnvelope.VERSION))
                        Text(stringResource(R.string.relay_backup_counts, info.subscriptions, info.servers, info.favorites))
                        Text(stringResource(if (info.smartConnect) R.string.relay_backup_sc_yes else R.string.relay_backup_sc_no))
                        if (info.resourceWarning) Text(stringResource(R.string.relay_backup_resource_warning))
                        if (info.missingResources > 0) Text(stringResource(R.string.relay_backup_missing_here, info.missingResources))
                        if ((info.missingApps ?: 0) > 0) Text(stringResource(R.string.relay_backup_missing_apps, info.missingApps ?: 0))
                        if (info.missingProfiles > 0) Text(stringResource(R.string.relay_backup_missing_profiles, info.missingProfiles))
                        if (info.danglingFavorites > 0) Text(stringResource(R.string.relay_backup_missing_favorites, info.danglingFavorites))
                        Text(stringResource(R.string.relay_restore_replace_warning))
                    }
                },
                confirmButton = {
                    TextButton(onClick = viewModel::restorePreview, enabled = !busy) {
                        Text(stringResource(R.string.relay_backup_apply))
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::clearPreview) { Text(stringResource(android.R.string.cancel)) }
                },
            )
        }
    }

    @Composable
    private fun AutomaticBackupSection(busy: Boolean) {
        val state by viewModel.automatic.collectAsState()
        var chooseInterval by remember { mutableStateOf(false) }
        var chooseRetention by remember { mutableStateOf(false) }
        var choosePassword by remember { mutableStateOf(false) }
        val empty = stringResource(R.string.relay_auto_backup_unset)
        val palette = glassPalette(LocalDarkTheme.current)
        GlassPreferenceGroup(stringResource(R.string.relay_auto_backup_title)) {
            SettingsSwitchItem(
                title = stringResource(R.string.relay_auto_backup_enable),
                checked = state.enabled,
                enabled = !busy,
                onCheckedChange = { enabled ->
                    when {
                        enabled && state.tree == null -> chooseAutomaticFolder()
                        enabled && !state.configured -> choosePassword = true
                        else -> viewModel.setAutomaticEnabled(enabled)
                    }
                },
            )
            SettingsMenuItem(
                title = stringResource(R.string.relay_auto_backup_folder),
                subtitle = state.folderName ?: if (state.tree != null) stringResource(R.string.relay_auto_backup_folder_set) else empty,
                onClick = { if (!busy) chooseAutomaticFolder(state.tree?.let(Uri::parse)) },
            )
            SettingsMenuItem(
                title = stringResource(R.string.relay_backup_password),
                subtitle = if (state.passwordCiphertext != null) stringResource(R.string.relay_auto_backup_password_set) else empty,
                onClick = { if (!busy) choosePassword = true },
            )
            SettingsMenuItem(
                title = stringResource(R.string.relay_auto_backup_interval),
                subtitle = stringResource(state.interval.label()),
                onClick = { if (!busy) chooseInterval = true },
            )
            SettingsMenuItem(
                title = stringResource(R.string.relay_auto_backup_retention),
                subtitle = state.keep.toString(),
                onClick = { if (!busy) chooseRetention = true },
            )
            SettingsMenuItem(
                title = stringResource(R.string.relay_auto_backup_now),
                onClick = {
                    if (!busy) when {
                        state.tree == null -> chooseAutomaticFolder()
                        !state.configured -> choosePassword = true
                        else -> viewModel.createAutomaticFolderBackup()
                    }
                },
            )
            Column(
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(stringResource(R.string.relay_auto_backup_last,
                    state.lastSuccess.takeIf { it > 0 }?.let { Utils.formatTimestamp(it) } ?: empty), color = palette.secondary)
                Text(stringResource(R.string.relay_auto_backup_next,
                    state.nextEstimated?.let { Utils.formatTimestamp(it) } ?: empty), color = palette.secondary)
                state.result.message?.let { Text(stringResource(it), color = palette.foreground) }
            }
        }
        if (chooseInterval) {
            SelectListDialog(
                title = stringResource(R.string.relay_auto_backup_interval),
                options = RelayBackupInterval.entries,
                optionText = { stringResource(it.label()) },
                onSelected = { chooseInterval = false; viewModel.setAutomaticInterval(it) },
                onDismiss = { chooseInterval = false },
            )
        }
        if (chooseRetention) {
            SelectListDialog(
                title = stringResource(R.string.relay_auto_backup_retention),
                options = listOf(3, 5, 10),
                optionText = { it.toString() },
                onSelected = { chooseRetention = false; viewModel.setAutomaticRetention(it) },
                onDismiss = { chooseRetention = false },
            )
        }
        if (choosePassword) {
            RelayBackupPasswordDialog(confirmPassword = true, allowUnencrypted = false, onDismiss = { choosePassword = false }) {
                choosePassword = false
                it?.let(viewModel::setAutomaticPassword)
            }
        }
    }

    private fun RelayBackupInterval.label(): Int = when (this) {
        RelayBackupInterval.Daily -> R.string.relay_auto_backup_daily
        RelayBackupInterval.Weekly -> R.string.relay_auto_backup_weekly
        RelayBackupInterval.Monthly -> R.string.relay_auto_backup_monthly
    }

    private fun handleShareFile(filePath: String) {
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType(if (filePath.endsWith(".relay")) "application/octet-stream" else "application/zip")
                    .setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .putExtra(
                        Intent.EXTRA_STREAM,
                        FileProvider.getUriForFile(
                            this,
                            BuildConfig.APPLICATION_ID + ".cache",
                            File(filePath)
                        )
                    ),
                getString(R.string.title_configuration_share)
            )
        )
    }

    private fun backupViaLocal() {
        val appName = getString(R.string.app_name)
        val defaultFileName = viewModel.generateBackupFileName(appName)

        launchCreateDocument(defaultFileName) { uri ->
            if (uri != null) {
                viewModel.exportBackupToUri(cacheDir, appName, uri)
            }
        }
    }


}

@Composable
fun BackupScreen(
    automaticSection: @Composable () -> Unit,
    isLoadingState: StateFlow<Boolean>,
    webDavConfigState: StateFlow<WebDavConfig?>,
    onBackupOptionSelected: (BackupLocation) -> Unit,
    onShareClick: () -> Unit,
    onRelayExport: () -> Unit,
    onRelayShare: () -> Unit,
    onRelayPreview: () -> Unit,
    onRestoreOptionSelected: (BackupLocation) -> Unit,
    onCleanupProfiles: () -> Unit,
    onWebDavSave: (WebDavConfig) -> Unit,
    onBackClick: () -> Unit
) {
    val isLoading by isLoadingState.collectAsState()
    val currentWebDavConfig by webDavConfigState.collectAsState()
    var showBackupDialog by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var showCleanupDialog by remember { mutableStateOf(false) }
    var showWebDavDialog by remember { mutableStateOf(false) }

    val webDavSummary = currentWebDavConfig?.baseUrl

    GlassSectionControls {
        val palette = glassPalette(LocalDarkTheme.current)
        Scaffold(
            modifier = Modifier.fillMaxSize().glassBackdrop(palette, rememberReducedGlassEffects()),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0),
            topBar = {
                GlassSectionHeader(
                    title = stringResource(R.string.title_configuration_backup_restore),
                    onBack = onBackClick,
                    loading = isLoading,
                )
            },
        ) { innerPadding ->
            Column(
                Modifier.fillMaxSize().padding(innerPadding).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassPreferenceGroup(stringResource(R.string.relay_backup)) {
                    SettingsMenuItem(title = stringResource(R.string.relay_backup_create), onClick = onRelayExport)
                    SettingsMenuItem(title = stringResource(R.string.relay_backup_share), onClick = onRelayShare)
                    SettingsMenuItem(title = stringResource(R.string.relay_backup_preview), onClick = onRelayPreview)
                }
                automaticSection()
                GlassPreferenceGroup(stringResource(R.string.title_advanced)) {
                    SettingsMenuItem(
                        icon = painterResource(R.drawable.ic_backup_24dp),
                        title = stringResource(R.string.title_configuration_backup),
                        onClick = { showBackupDialog = true },
                    )
                    SettingsMenuItem(
                        icon = painterResource(R.drawable.ic_share_24dp),
                        title = stringResource(R.string.title_configuration_share),
                        onClick = onShareClick,
                    )
                    SettingsMenuItem(
                        icon = painterResource(R.drawable.ic_restore_24dp),
                        title = stringResource(R.string.relay_backup_preview_zip),
                        onClick = { showRestoreDialog = true },
                    )
                    SettingsMenuItem(
                        icon = painterResource(R.drawable.ic_settings_24dp),
                        title = stringResource(R.string.title_webdav_config_setting),
                        subtitle = webDavSummary,
                        onClick = { showWebDavDialog = true },
                    )
                    SettingsMenuItem(
                        icon = painterResource(R.drawable.ic_delete_24dp),
                        title = stringResource(R.string.title_profile_storage_cleanup),
                        subtitle = stringResource(R.string.summary_profile_storage_cleanup),
                        onClick = { showCleanupDialog = true },
                    )
                }
                NavigationBarsSpacer()
            }
        }
        if (showBackupDialog) {
            SelectListDialog(
                title = stringResource(R.string.title_configuration_backup),
                options = BackupLocation.entries,
                optionText = { stringResource(it.labelRes) },
                onSelected = { location ->
                    showBackupDialog = false
                    onBackupOptionSelected(location)
                },
                onDismiss = { showBackupDialog = false }
            )
        }
        if (showRestoreDialog) {
            SelectListDialog(
                title = stringResource(R.string.relay_backup_preview_zip),
                options = BackupLocation.entries,
                optionText = { stringResource(it.labelRes) },
                onSelected = { location ->
                    showRestoreDialog = false
                    onRestoreOptionSelected(location)
                },
                onDismiss = { showRestoreDialog = false }
            )
        }
        if (showCleanupDialog) {
            DeleteConfirmDialog(
                message = stringResource(R.string.message_profile_storage_cleanup),
                onConfirm = onCleanupProfiles,
                onDismiss = { showCleanupDialog = false }
            )
        }
        if (showWebDavDialog) {
            WebDavInputDialog(
                initialConfig = currentWebDavConfig,
                onSave = {
                    showWebDavDialog = false
                    onWebDavSave(it)
                },
                onDismiss = { showWebDavDialog = false }
            )
        }
    }
}

@Composable
private fun WebDavInputDialog(
    initialConfig: WebDavConfig?,
    onSave: (WebDavConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var url by remember { mutableStateOf(initialConfig?.baseUrl ?: "") }
    var username by remember { mutableStateOf(initialConfig?.username ?: "") }
    var password by remember { mutableStateOf(initialConfig?.password ?: "") }
    var remotePath by remember { mutableStateOf(initialConfig?.remoteBasePath ?: "/") }

    val fields = listOf(
        InputField(
            label = stringResource(R.string.title_webdav_url),
            value = url
        ),
        InputField(
            label = stringResource(R.string.title_webdav_user),
            value = username
        ),
        InputField(
            label = stringResource(R.string.title_webdav_pass),
            value = password,
            visualTransformation = VisualTransformation.None
        ),
        InputField(
            label = stringResource(R.string.title_webdav_remote_path),
            value = remotePath
        )
    )

    InputDialog(
        title = stringResource(R.string.title_webdav_config_setting),
        fields = fields,
        onFieldChange = { index, value ->
            when (index) {
                0 -> url = value
                1 -> username = value
                2 -> password = value
                3 -> remotePath = value
            }
        },
        confirmText = stringResource(R.string.menu_item_save_config),
        dismissText = stringResource(R.string.action_cancel),
        onConfirm = {
            onSave(
                WebDavConfig(
                    baseUrl = url.trim(),
                    username = username.trim().ifEmpty { null },
                    password = password,
                    remoteBasePath = remotePath.trim().ifEmpty { AppConfig.WEBDAV_BACKUP_DIR }
                )
            )
        },
        onDismiss = onDismiss
    )
}

@Composable
private fun RelayBackupPasswordDialog(
    confirmPassword: Boolean,
    allowUnencrypted: Boolean = true,
    onDismiss: () -> Unit,
    onSubmit: (CharArray?) -> Unit,
) {
    val password = remember { TextFieldState() }
    val confirmation = remember { TextFieldState() }
    var visible by remember { mutableStateOf(false) }
    var warnPlain by remember { mutableStateOf(false) }
    val issue = if (confirmPassword) backupPasswordIssue(password.text, confirmation.text) else null
    if (warnPlain) {
        AlertDialog(
            onDismissRequest = { warnPlain = false },
            title = { Text(stringResource(R.string.relay_backup_plain)) },
            text = { Text(stringResource(R.string.relay_backup_plain_warning)) },
            confirmButton = { TextButton(onClick = { onSubmit(null) }) { Text(stringResource(android.R.string.ok)) } },
            dismissButton = { TextButton(onClick = { warnPlain = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.relay_backup_password)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val obfuscation = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden
                OutlinedSecureTextField(
                    state = password,
                    label = { Text(stringResource(R.string.relay_backup_password)) },
                    textObfuscationMode = obfuscation,
                    inputTransformation = InputTransformation.maxLengthTrim(257),
                    isError = issue == BackupPasswordIssue.TooLong,
                    supportingText = when (issue) {
                        BackupPasswordIssue.Empty -> ({ Text(stringResource(R.string.relay_backup_password_empty)) })
                        BackupPasswordIssue.TooLong -> ({ Text(stringResource(R.string.relay_backup_password_long)) })
                        else -> null
                    },
                )
                if (confirmPassword) {
                    OutlinedSecureTextField(
                        state = confirmation,
                        label = { Text(stringResource(R.string.relay_backup_confirm_password)) },
                        textObfuscationMode = obfuscation,
                        inputTransformation = InputTransformation.maxLengthTrim(257),
                        isError = issue == BackupPasswordIssue.Mismatch || issue == BackupPasswordIssue.ConfirmTooLong,
                        supportingText = when (issue) {
                            BackupPasswordIssue.Confirm -> ({ Text(stringResource(R.string.relay_backup_password_confirm_required)) })
                            BackupPasswordIssue.ConfirmTooLong -> ({ Text(stringResource(R.string.relay_backup_password_long)) })
                            BackupPasswordIssue.Mismatch -> ({ Text(stringResource(R.string.relay_backup_password_mismatch)) })
                            else -> null
                        },
                    )
                }
                TextButton(onClick = { visible = !visible }) {
                    Text(stringResource(if (visible) R.string.relay_backup_hide else R.string.relay_backup_show))
                }
                if (confirmPassword) {
                    Text(stringResource(R.string.relay_backup_resource_warning))
                    if (allowUnencrypted) {
                        TextButton(onClick = { warnPlain = true }) { Text(stringResource(R.string.relay_backup_plain)) }
                    } else {
                        Text(stringResource(R.string.relay_auto_backup_password_hint))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = issue == null,
                onClick = { onSubmit(password.text.takeIf { it.isNotEmpty() }?.let { text -> CharArray(text.length) { text[it] } }) },
            ) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}


internal enum class BackupPasswordIssue { Empty, TooLong, Confirm, ConfirmTooLong, Mismatch }

internal fun backupPasswordIssue(password: CharSequence, confirmation: CharSequence): BackupPasswordIssue? = when {
    password.isEmpty() -> BackupPasswordIssue.Empty
    password.length > 256 -> BackupPasswordIssue.TooLong
    confirmation.isEmpty() -> BackupPasswordIssue.Confirm
    confirmation.length > 256 -> BackupPasswordIssue.ConfirmTooLong
    password.length != confirmation.length || password.indices.any { password[it] != confirmation[it] } -> BackupPasswordIssue.Mismatch
    else -> null
}
