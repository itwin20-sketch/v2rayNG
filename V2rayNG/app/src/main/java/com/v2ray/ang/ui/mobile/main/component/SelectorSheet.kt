package com.v2ray.ang.ui.mobile.main.component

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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.Selectors
import com.v2ray.ang.core.supportsStrictChainHop
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.compose.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectorSheet(palette: GlassPalette, dismiss: () -> Unit) {
    var groups by remember { mutableStateOf(Selectors.load()) }
    var editing by remember { mutableStateOf<RulesetItem?>(null) }
    var failed by remember { mutableStateOf(false) }
    val servers by produceState<Map<String, String>?>(null) {
        value = withContext(Dispatchers.IO) {
            MmkvManager.readCatalogIndex("").mapNotNull { (id, p) ->
                p?.takeIf(::supportsStrictChainHop)?.let { id to "${it.remarks} · ${id.takeLast(6)}" }
            }.toMap()
        }
    }
    fun save(next: List<RulesetItem>) {
        failed = !Selectors.save(next)
        if (!failed) {
            groups = next
            editing = null
        }
    }
    val social = stringResource(R.string.selector_social)
    val direct = stringResource(R.string.selector_direct)
    val choose = stringResource(R.string.selector_choose)
    val missing = stringResource(R.string.selector_missing)
    fun title(item: RulesetItem) = if (item.id == "Social") social else item.remarks.orEmpty()
    fun label(id: String) = when (id) {
        "" -> choose
        AppConfig.TAG_DIRECT -> direct
        else -> servers?.let { it[id] ?: missing } ?: "…"
    }
    var help by remember { mutableStateOf(false) }
    if (help) AlertDialog(
        onDismissRequest = { help = false },
        title = { Text(stringResource(R.string.relay_selectors)) },
        text = { Text(stringResource(R.string.selector_info)) },
        confirmButton = { TextButton(onClick = { help = false }) { Text(stringResource(android.R.string.ok)) } },
    )
    RelayBottomSheet(palette, onDismissRequest = dismiss) {
        val current = editing
        if (failed) Text(stringResource(R.string.selector_failed), Modifier.padding(horizontal = 16.dp))
        if (current == null) {
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.relay_selectors), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        IconButton(onClick = { help = true }) {
                            Icon(painterResource(android.R.drawable.ic_menu_info_details),
                                stringResource(R.string.selector_help), tint = palette.accent)
                        }
                    }
                    val configured = groups.filter { it.outboundTag.isNotBlank() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.selector_all_configured), Modifier.weight(1f))
                        Switch(configured.isNotEmpty() && configured.all { it.enabled }, { enabled ->
                            save(groups.map { group -> group.copy(enabled = enabled && group.outboundTag.isNotBlank()) })
                        }, enabled = configured.isNotEmpty())
                    }
                }
                items(groups, key = { it.id }) { group ->
                    Row(Modifier.fillMaxWidth().clickable { editing = group }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val icon = when (group.id) {
                            "YouTube" -> android.R.drawable.ic_media_play
                            "AI" -> android.R.drawable.ic_menu_search
                            "Telegram" -> android.R.drawable.ic_menu_send
                            "Social" -> android.R.drawable.ic_menu_share
                            else -> R.drawable.ic_per_apps_24dp
                        }
                        Icon(painterResource(icon), null, Modifier.padding(end = 12.dp).size(20.dp), tint = palette.accent)
                        Column(Modifier.weight(1f)) {
                            Text(title(group))
                            Text(label(group.outboundTag), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(group.enabled, { enabled ->
                            if (enabled && group.outboundTag.isBlank()) editing = group.copy(enabled = true)
                            else save(groups.map { if (it.id == group.id) it.copy(enabled = enabled) else it })
                        })
                    }
                }
                item {
                    TextButton(onClick = { editing = RulesetItem(id = UUID.randomUUID().toString()) }) {
                        Text(stringResource(R.string.selector_add))
                    }
                }
            }
        } else {
            var name by remember(current) { mutableStateOf(title(current)) }
            var input by remember(current) { mutableStateOf(current.domain.orEmpty().joinToString(", ")) }
            var target by remember(current) { mutableStateOf(current.outboundTag) }
            var search by remember { mutableStateOf("") }
            val names = remember(input) { Selectors.domains(input) }
            val conflict = names != null && groups.any { it.id != current.id && Selectors.overlaps(names, it.domain.orEmpty()) }
            val custom = current.id.length == 36
            val exists = groups.any { it.id == current.id }
            val matches = remember(servers, search) { servers.orEmpty().filterValues { it.contains(search.trim(), true) }.toList() }
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { editing = null }) { Text(stringResource(android.R.string.cancel)) }
                        Spacer(Modifier.weight(1f))
                        if (custom && exists) TextButton(onClick = { save(groups.filterNot { it.id == current.id }) }) {
                            Text(stringResource(R.string.selector_delete))
                        }
                        Button(enabled = name.isNotBlank() && names != null && !conflict &&
                            (target == AppConfig.TAG_DIRECT || servers?.containsKey(target) == true), onClick = {
                            val updated = current.copy(remarks = name.trim(), domain = names, outboundTag = target)
                            save(if (exists) groups.map { if (it.id == current.id) updated else it } else groups + updated)
                        }) { Text(stringResource(R.string.selector_save)) }
                    }
                    if (custom) OutlinedTextField(name, { name = it.take(48) }, singleLine = true,
                        label = { Text(stringResource(R.string.selector_name)) })
                    else Text(name, style = MaterialTheme.typography.titleMedium)
                }
                item {
                    OutlinedTextField(input, { input = it.take(8192) }, Modifier.fillMaxWidth(), maxLines = 4,
                        isError = conflict || names == null, label = { Text(stringResource(R.string.selector_domains)) })
                    if (conflict || names == null) Text(stringResource(if (conflict) R.string.selector_overlap else R.string.selector_invalid))
                }
                item {
                    Text(label(target), color = palette.accent)
                    TextButton(onClick = { target = AppConfig.TAG_DIRECT }) { Text(direct) }
                    OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(choose) })
                }
                items(matches, key = { it.first }) { (id, text) ->
                    Row(Modifier.fillMaxWidth().clickable { target = id }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(target == id, null)
                        Text(text, Modifier.padding(start = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
