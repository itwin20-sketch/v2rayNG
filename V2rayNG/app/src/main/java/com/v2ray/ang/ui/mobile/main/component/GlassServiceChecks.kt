package com.v2ray.ang.ui.mobile.main.component

import android.content.pm.PackageManager
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.handler.InternetService
import com.v2ray.ang.handler.ServiceAvailability
import com.v2ray.ang.handler.ServiceCatalog
import com.v2ray.ang.handler.ServiceCategory
import com.v2ray.ang.handler.ServiceCheckResult
import com.v2ray.ang.handler.ServiceIssue
import com.v2ray.ang.handler.ServiceLayout
import com.v2ray.ang.handler.ServiceLayoutStorage
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.compose.reorderableDragHandle
import com.v2ray.ang.vm.ServiceChecksState
import com.v2ray.ang.vm.ServiceChecksViewModel
import com.v2ray.ang.vm.ServiceConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import java.text.DateFormat
import java.util.Date
import java.util.UUID

@Composable
internal fun GlassServiceChecks(
    viewModel: ServiceChecksViewModel,
    palette: GlassPalette,
    inset: Dp,
    reducedEffects: Boolean,
    onHide: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val layout = state.layout
    val icons = installedServiceIcons()
    var showActions by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var detailsId by rememberSaveable { mutableStateOf<String?>(null) }
    val visible = remember(layout) { layout?.visible.orEmpty() }
    val ready = state.connection == ServiceConnection.Ready
    Column(
        Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape).padding(horizontal = inset, vertical = 5.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.glass_services), Modifier.weight(1f),
                color = palette.foreground, fontWeight = FontWeight.SemiBold)
            val canCheck = ready && visible.any { it.id !in state.running }
            if (onHide == null) {
                TextButton(onClick = { viewModel.check(visible) }, enabled = canCheck) {
                    Text(stringResource(R.string.svc_check_all))
                }
                TextButton(onClick = { editing = true }, enabled = layout != null) {
                    Text(stringResource(R.string.svc_edit_short))
                }
            } else {
                TextButton(onClick = onHide) { Text(stringResource(R.string.svc_hide)) }
                Box {
                    IconButton(onClick = { showActions = true }) {
                        Icon(painterResource(R.drawable.ic_more_vert_24dp), stringResource(R.string.acc_more))
                    }
                    DropdownMenu(showActions, onDismissRequest = { showActions = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.svc_check_all)) }, enabled = canCheck,
                            onClick = { showActions = false; viewModel.check(visible) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.svc_edit_short)) }, enabled = layout != null,
                            onClick = { showActions = false; editing = true })
                    }
                }
            }
        }
        val status = state.connection.notice() ?: R.string.svc_empty.takeIf { visible.isEmpty() }
        if (status != null) Text(stringResource(status), Modifier.padding(bottom = 6.dp),
            color = palette.secondary, style = MaterialTheme.typography.bodySmall)
        if (layout != null && visible.isNotEmpty()) {
            val select: (InternetService) -> Unit = { service ->
                detailsId = service.id
                viewModel.check(listOf(service))
            }
            if (layout.rows == 1) {
                LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(visible, key = InternetService::id) { service ->
                        ServiceTile(service, state, icons[service.id], palette, reducedEffects,
                            Modifier.width(69.dp), select, { editing = true })
                    }
                }
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val pageWidth = maxWidth
                    LazyRow(Modifier.fillMaxWidth()) {
                        items(visible.chunked(8)) { page ->
                            Column(Modifier.width(pageWidth)) {
                                page.chunked(4).forEach { row ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                        for (service in row) {
                                            ServiceTile(service, state, icons[service.id], palette,
                                                reducedEffects, Modifier.weight(1f), select, { editing = true })
                                        }
                                        repeat(4 - row.size) { Box(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (editing && layout != null) ServiceEditor(layout, icons, palette, viewModel, { editing = false })
    val target = remember(layout, detailsId) { layout?.all?.find { it.id == detailsId } }
    if (target != null) ServiceDetails(target, state, palette, onClose = { detailsId = null }) {
        viewModel.check(listOf(target))
    }
}

@Composable
private fun ServiceTile(
    service: InternetService,
    state: ServiceChecksState,
    icon: ImageBitmap?,
    palette: GlassPalette,
    reducedEffects: Boolean,
    modifier: Modifier,
    onClick: (InternetService) -> Unit,
    onEdit: () -> Unit,
) {
    val checking = service.id in state.running
    val result = state.results[service.id]
    val description = stringResource(serviceStatus(checking, result))
    val editLabel = stringResource(R.string.svc_editor)
    Column(
        modifier.clip(GlassCardShape)
            .combinedClickable(role = Role.Button, onClick = { onClick(service) },
                onLongClickLabel = editLabel, onLongClick = onEdit)
            .semantics { stateDescription = description }
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            ServiceBadge(service, icon, palette)
            val phase by if (checking && !reducedEffects) {
                rememberInfiniteTransition(label = "Service check").animateFloat(
                    initialValue = 0.40f, targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(620), RepeatMode.Reverse),
                    label = "Service status",
                )
            } else remember { mutableStateOf(1f) }
            val dark = palette.foreground.luminance() > 0.5f
            val color = when {
                checking -> palette.accent.copy(alpha = phase)
                result?.availability == ServiceAvailability.Available -> if (dark) Color(0xFF66E5A6) else Color(0xFF13764A)
                result?.availability == ServiceAvailability.Unstable -> if (dark) Color(0xFFF4C451) else Color(0xFF966000)
                result?.availability == ServiceAvailability.Unavailable -> MaterialTheme.colorScheme.error
                else -> palette.secondary
            }
            Box(Modifier.size(11.dp).background(palette.foreground, CircleShape).padding(1.5.dp)
                .background(color, CircleShape))
        }
        Text(service.name, color = palette.foreground, style = MaterialTheme.typography.labelSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ServiceBadge(service: InternetService, icon: ImageBitmap?, palette: GlassPalette, modifier: Modifier = Modifier) {
    Box(modifier.size(34.dp).glassSurface(palette, GlassCardShape), contentAlignment = Alignment.Center) {
        val bundled = when (service.id) {
            "telegram" -> R.drawable.brand_service_telegram
            "whatsapp" -> R.drawable.brand_service_whatsapp
            "instagram" -> R.drawable.brand_service_instagram
            "discord" -> R.drawable.brand_service_discord
            else -> null
        }
        when {
            bundled != null -> Image(painterResource(bundled), null, Modifier.size(26.dp))
            icon != null -> Image(icon, null, Modifier.size(28.dp))
            else -> ServiceCategoryArt(service, palette)
        }
    }
}

/** Original illustrations for services without a bundled mark and for user sites. */
@Composable
private fun ServiceCategoryArt(service: InternetService, palette: GlassPalette) {
    val dark = palette.foreground.luminance() > 0.5f
    val accent = when (service.id) {
        "chatgpt" -> if (dark) Color(0xFF66DFBA) else Color(0xFF137659)
        "gemini" -> if (dark) Color(0xFFAFA4FF) else Color(0xFF513ABA)
        "claude" -> if (dark) Color(0xFFFFB599) else Color(0xFFAB4C31)
        "youtube" -> if (dark) Color(0xFFFF9F99) else Color(0xFFAA352E)
        else -> palette.accent
    }
    Canvas(Modifier.size(23.dp)) {
        val u = size.minDimension / 24f
        val style = Stroke(width = 1.65f * u)
        fun point(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(accent, point(x1, y1), point(x2, y2), strokeWidth = 1.65f * u)
        when (service.id) {
            "chatgpt" -> {
                drawRoundRect(accent, point(2.5f, 4f), Size(19f * u, 13f * u), CornerRadius(3f * u), style = style)
                line(7f, 17f, 7f, 21f)
                line(7f, 21f, 11f, 17f)
                line(7f, 9f, 17f, 9f)
                line(7f, 12.5f, 14f, 12.5f)
            }
            "gemini" -> {
                drawCircle(accent, 5.3f * u, point(8.3f, 8.2f), style = style)
                drawCircle(accent, 5.3f * u, point(15.7f, 15.8f), style = style)
                drawCircle(accent, 1.1f * u, point(19.2f, 4.4f))
            }
            "claude" -> {
                drawRoundRect(accent, point(5f, 3f), Size(14f * u, 18f * u), CornerRadius(2f * u), style = style)
                line(8.5f, 8.5f, 15.5f, 8.5f)
                line(8.5f, 12f, 15.5f, 12f)
                line(8.5f, 15.5f, 13f, 15.5f)
            }
            "youtube" -> {
                drawRoundRect(accent, point(2f, 4f), Size(20f * u, 14f * u), CornerRadius(2.5f * u), style = style)
                val play = Path().apply {
                    moveTo(10f * u, 8f * u)
                    lineTo(15.5f * u, 11f * u)
                    lineTo(10f * u, 14f * u)
                    close()
                }
                drawPath(play, accent)
                line(7f, 21f, 17f, 21f)
            }
            else -> {
                drawCircle(accent, 9f * u, center, style = style)
                drawOval(accent, point(8f, 3f), Size(8f * u, 18f * u), style = style)
                line(3f, 12f, 21f, 12f)
            }
        }
    }
}

@Composable
private fun installedServiceIcons(): Map<String, ImageBitmap> {
    val context = LocalContext.current.applicationContext
    val icons by produceState(emptyMap(), context) {
        value = withContext(Dispatchers.IO) {
            servicePackages.mapNotNull { (id, packageName) ->
                try {
                    id to context.packageManager.getApplicationIcon(packageName).toBitmap(96, 96).asImageBitmap()
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                }
            }.toMap()
        }
    }
    return icons
}

private val servicePackages = mapOf(
    "chatgpt" to "com.openai.chatgpt",
    "gemini" to "com.google.android.apps.bard",
    "claude" to "com.anthropic.claude",
    "youtube" to "com.google.android.youtube",
)

private fun serviceStatus(checking: Boolean, result: ServiceCheckResult?): Int = when {
    checking -> R.string.svc_checking
    result?.availability == ServiceAvailability.Available -> R.string.svc_available
    result?.availability == ServiceAvailability.Unstable -> R.string.svc_unstable
    result?.availability == ServiceAvailability.Unavailable -> R.string.svc_unavailable
    else -> R.string.svc_unchecked
}

private fun ServiceConnection.notice(): Int? = when (this) {
    ServiceConnection.Disconnected -> R.string.svc_connect_vpn
    ServiceConnection.Waiting -> R.string.svc_waiting
    ServiceConnection.Unavailable -> R.string.svc_no_proxy
    ServiceConnection.CustomUnavailable -> R.string.svc_custom_no_route
    ServiceConnection.Ready -> null
}

@Composable
private fun ServiceDetails(
    service: InternetService,
    state: ServiceChecksState,
    palette: GlassPalette,
    onClose: () -> Unit,
    onTest: () -> Unit,
) {
    val result = state.results[service.id]
    val checking = service.id in state.running
    ServiceDialog(service.name, palette, onClose) {
        val category = when (service.category) {
            ServiceCategory.Communication -> R.string.svc_communication
            ServiceCategory.Ai -> R.string.svc_ai
            ServiceCategory.Video -> R.string.svc_video
            ServiceCategory.Custom -> R.string.svc_custom
        }
        Text(stringResource(category), color = palette.secondary)
        Text(stringResource(serviceStatus(checking, result)), color = palette.foreground, fontWeight = FontWeight.SemiBold)
        state.connection.notice()?.let { Text(stringResource(it), color = palette.secondary) }
        result?.latencyMillis?.let { time ->
            Text(stringResource(R.string.svc_latency, time), color = palette.foreground)
        }
        if (result != null) {
            val localDate = remember(result.checkedAtMillis) {
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(result.checkedAtMillis))
            }
            Text(stringResource(R.string.svc_last_at, localDate), color = palette.secondary)
            val issueRes = when (result.issue) {
                ServiceIssue.Redirect -> R.string.svc_issue_redirect
                ServiceIssue.AccessDenied -> R.string.svc_issue_denied
                ServiceIssue.RateLimited -> R.string.svc_issue_rate
                ServiceIssue.Http -> R.string.svc_issue_http
                ServiceIssue.Slow -> R.string.svc_issue_slow
                ServiceIssue.Dns -> R.string.svc_issue_dns
                ServiceIssue.DnsResolver -> R.string.svc_issue_resolver
                ServiceIssue.Tls -> R.string.svc_issue_tls
                ServiceIssue.Proxy -> R.string.svc_issue_proxy
                ServiceIssue.Timeout -> R.string.svc_issue_timeout
                ServiceIssue.Transport -> R.string.svc_issue_transport
                ServiceIssue.Tcp -> R.string.doctor_cause_tcp
                null -> null
            }
            issueRes?.let { Text(stringResource(it), color = palette.foreground) }
            result.code?.let { code ->
                val format = when (result.issue) {
                    ServiceIssue.Dns -> R.string.svc_dns_code
                    ServiceIssue.Proxy -> R.string.svc_proxy_code
                    else -> R.string.svc_http_code
                }
                Text(stringResource(format, code), color = palette.secondary)
            }
        }
        Text(stringResource(R.string.svc_limit), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.svc_resolver_note), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onTest, enabled = state.connection == ServiceConnection.Ready && !checking) {
                Text(stringResource(R.string.svc_test))
            }
            TextButton(onClick = onClose) { Text(stringResource(android.R.string.ok)) }
        }
    }
}

@Composable
private fun ServiceDialog(title: String, palette: GlassPalette, onClose: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape).padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, color = palette.foreground, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

private val layoutSaver = Saver<ServiceLayout, String>(save = { ServiceLayoutStorage.encode(it) }, restore = ServiceLayoutStorage::decode)

@Composable
private fun ServiceEditor(
    saved: ServiceLayout,
    icons: Map<String, ImageBitmap>,
    palette: GlassPalette,
    viewModel: ServiceChecksViewModel,
    onClose: () -> Unit,
) {
    var draft by rememberSaveable(stateSaver = layoutSaver) { mutableStateOf(saved) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState()
    val drag = rememberReorderableLazyGridState(grid) { from, to ->
        val id = from.key as? String ?: return@rememberReorderableLazyGridState
        val target = to.key as? String ?: return@rememberReorderableLazyGridState
        if (!saving) draft = draft.move(id, target)
    }
    ServiceDialog(stringResource(R.string.svc_editor), palette, { if (!saving) onClose() }) {
        Text(stringResource(R.string.svc_drag_hint), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (rows in 1..2) {
                TextButton(
                    onClick = { draft = draft.copy(rows = rows) },
                    enabled = !saving,
                    modifier = Modifier.weight(1f).glassSurface(palette, GlassCardShape)
                        .background(palette.accent.copy(alpha = if (draft.rows == rows) 0.17f else 0f)),
                ) {
                    Text(stringResource(if (rows == 1) R.string.svc_one_row else R.string.svc_two_rows))
                }
            }
        }
        val all = remember(draft) { draft.all }
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxWidth().heightIn(max = 290.dp),
            state = grid,
            verticalArrangement = Arrangement.spacedBy(5.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(all, key = InternetService::id) { item ->
                ReorderableItem(drag, key = item.id) { moving ->
                    Column(
                        Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)
                            .background(palette.accent.copy(alpha = if (moving) 0.22f else 0f))
                            .padding(top = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ServiceBadge(item, icons[item.id], palette,
                            if (saving) Modifier else reorderableDragHandle().semantics { contentDescription = item.name })
                        Text(item.name, color = palette.foreground, style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val hidden = item.id in draft.hidden
                        TextButton(
                            onClick = { draft = draft.toggleHidden(item.id) },
                            enabled = !saving,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 1.dp),
                        ) {
                            Text(stringResource(if (hidden) R.string.svc_show else R.string.svc_hide),
                                style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
        }
        TextButton(onClick = { adding = true }, enabled = !saving && draft.custom.size < ServiceLayoutStorage.MAX_CUSTOM) {
            Text(stringResource(R.string.svc_add))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { draft = draft.reset() }, enabled = !saving) {
                Text(stringResource(R.string.glass_home_reset))
            }
            TextButton(onClick = {
                saving = true
                scope.launch {
                    try {
                        if (viewModel.save(draft)) onClose()
                    } finally {
                        saving = false
                    }
                }
            }, enabled = !saving) { Text(stringResource(R.string.glass_home_save)) }
        }
    }
    if (adding) AddServiceDialog(palette, onClose = { adding = false }) { name, url ->
        val item = InternetService("custom-${UUID.randomUUID()}", name, url, ServiceCategory.Custom)
        draft = draft.copy(order = draft.order + item.id, custom = draft.custom + item)
        adding = false
    }
}

@Composable
private fun AddServiceDialog(palette: GlassPalette, onClose: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var input by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    ServiceDialog(stringResource(R.string.svc_add), palette, onClose) {
        OutlinedTextField(name, { name = it.take(ServiceLayoutStorage.MAX_NAME_LENGTH) },
            label = { Text(stringResource(R.string.svc_name)) }, singleLine = true)
        OutlinedTextField(input, { input = it.take(512); invalid = false },
            label = { Text(stringResource(R.string.svc_url)) }, singleLine = true, isError = invalid)
        Text(stringResource(R.string.svc_url_hint), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onClose) { Text(stringResource(android.R.string.cancel)) }
            TextButton(onClick = {
                val url = ServiceCatalog.normalizeUrl(input)
                if (url == null) invalid = true else onAdd(name.trim(), url)
            }, enabled = name.isNotBlank() && input.isNotBlank()) {
                Text(stringResource(R.string.svc_add_action))
            }
        }
    }
}
