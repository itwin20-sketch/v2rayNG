package com.v2ray.ang.ui.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.dto.AppInfo
import com.v2ray.ang.handler.SmartAppPreset
import com.v2ray.ang.handler.SmartAppPresets
import com.v2ray.ang.ui.mobile.compose.AppListItem
import java.util.UUID

@Composable
private fun presetName(preset: SmartAppPreset): String =
    SmartAppPresets.titles[preset.id]?.let { stringResource(it) } ?: preset.name

@Composable
internal fun SmartAppPresetDialog(
    apps: List<AppInfo>,
    presets: List<SmartAppPreset>,
    selectedPackages: Set<String>,
    mode: Int,
    onSave: (List<SmartAppPreset>) -> Unit,
    onApply: (Set<String>) -> Unit,
    onClose: () -> Unit,
) {
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var editing by remember { mutableStateOf<SmartAppPreset?>(null) }
    var deleting by remember { mutableStateOf<SmartAppPreset?>(null) }
    var preview by remember { mutableStateOf(false) }
    val installed = remember(apps) { apps.mapTo(hashSetOf(), AppInfo::packageName) }
    val found = remember(presets, selected, installed) { SmartAppPresets.installed(presets, selected, installed) }
    val categories = SmartAppPresets.defaults.take(4).mapTo(hashSetOf(), SmartAppPreset::id)

    val editor = editing
    val remove = deleting
    when {
        editor != null -> PresetEditor(editor, apps, selectedPackages, { editing = null }) { saved ->
            val next = if (presets.any { it.id == saved.id }) presets.map { if (it.id == saved.id) saved else it }
            else presets + saved
            onSave(next)
            editing = null
        }
        remove != null -> AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.relay_apps_delete_preset, presetName(remove))) },
            confirmButton = {
                TextButton(onClick = {
                    onSave(presets.filterNot { it.id == remove.id })
                    selected -= remove.id
                    deleting = null
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
        preview -> AlertDialog(
            onDismissRequest = { preview = false },
            title = { Text(stringResource(R.string.relay_apps_found, found.size)) },
            text = {
                Column {
                    Text(stringResource(mode), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.relay_apps_keep_manual), style = MaterialTheme.typography.bodySmall)
                    LazyColumn(Modifier.heightIn(max = 240.dp)) {
                        items(apps.filter { it.packageName in found }, key = AppInfo::packageName) {
                            Text(it.appName, Modifier.padding(vertical = 6.dp))
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { onApply(found); onClose() }) { Text(stringResource(R.string.relay_apps_apply)) } },
            dismissButton = { TextButton(onClick = { preview = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
        else -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.relay_apps_presets)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    item {
                        val all = selected.containsAll(categories)
                        Row(Modifier.fillMaxWidth().clickable { selected = if (all) selected - categories else selected + categories },
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(all, null, Modifier.padding(8.dp))
                            Column {
                                Text(stringResource(R.string.relay_apps_categories))
                                val count = SmartAppPresets.installed(presets, categories, installed).size
                                Text(stringResource(R.string.relay_apps_found, count), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    items(presets, key = SmartAppPreset::id) { preset ->
                        val active = preset.id in selected
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).clickable {
                                selected = if (active) selected - preset.id else selected + preset.id
                            }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(active, null, Modifier.padding(8.dp))
                                Column {
                                    Text(presetName(preset))
                                    Text(stringResource(R.string.relay_apps_found, preset.packages.count { it in installed }),
                                        style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            IconButton(onClick = { editing = preset }) {
                                Icon(painterResource(R.drawable.ic_edit_24dp), stringResource(R.string.action_edit))
                            }
                            if (preset.id !in SmartAppPresets.titles) TextButton(onClick = { deleting = preset }) {
                                Text(stringResource(R.string.action_delete))
                            }
                        }
                    }
                    item {
                        TextButton(onClick = { editing = SmartAppPreset(UUID.randomUUID().toString()) }) {
                            Text(stringResource(R.string.relay_apps_new_preset))
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { preview = true }, enabled = found.isNotEmpty()) {
                Text(stringResource(R.string.relay_apps_preview))
            } },
            dismissButton = { TextButton(onClick = onClose) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
private fun PresetEditor(
    preset: SmartAppPreset,
    apps: List<AppInfo>,
    selectedPackages: Set<String>,
    onClose: () -> Unit,
    onSave: (SmartAppPreset) -> Unit,
) {
    var name by remember(preset.id) { mutableStateOf(preset.name) }
    var packages by remember(preset.id) { mutableStateOf(preset.packages) }
    var query by remember(preset.id) { mutableStateOf("") }
    val standard = SmartAppPresets.defaults.firstOrNull { it.id == preset.id }
    val choices = remember(apps, packages, query) {
        val known = apps.mapTo(hashSetOf(), AppInfo::packageName)
        val all = apps + (packages - known).map { AppInfo(it, it, false, 0) }
        all.filter { it.appName.contains(query, true) || it.packageName.contains(query, true) }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (standard != null) presetName(preset) else stringResource(R.string.action_edit)) },
        text = {
            Column {
                if (standard == null) OutlinedTextField(name, { name = it }, singleLine = true,
                    label = { Text(stringResource(R.string.relay_apps_preset_name)) })
                OutlinedTextField(query, { query = it }, singleLine = true,
                    label = { Text(stringResource(R.string.menu_item_search)) })
                if (standard != null) TextButton(onClick = { packages = standard.packages }) {
                    Text(stringResource(R.string.relay_apps_reset_preset))
                }
                if (preset.id == "mine" || standard == null) TextButton(onClick = { packages = packages + selectedPackages }) {
                    Text(stringResource(R.string.relay_apps_add_selected))
                }
                LazyColumn(Modifier.heightIn(max = 248.dp)) {
                    items(choices, key = AppInfo::packageName) { app ->
                        AppListItem(app.appName, app.packageName, null, app.packageName in packages,
                            onCheckedChange = { enabled -> packages = if (enabled) packages + app.packageName else packages - app.packageName },
                            showPackageName = false)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onSave(preset.copy(name = name.trim(), packages = packages)) },
            enabled = standard != null || name.isNotBlank()) { Text(stringResource(R.string.relay_apps_save)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(android.R.string.cancel)) } },
    )
}
