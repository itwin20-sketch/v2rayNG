package com.v2ray.ang.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.glassPalette
import kotlinx.coroutines.launch

class VpnPauseActivity : BaseComponentActivity() {
    override val protectsInterface = false
    // Material 3 currently exposes the standard swipe-to-dismiss sheet behind this opt-in.
    // Remove it when ModalBottomSheet is stable in the pinned Material 3 version.
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun ScreenContent() {
        val options = listOf(
            5 to R.string.relay_vpn_pause_five,
            15 to R.string.relay_vpn_pause_fifteen,
            30 to R.string.relay_vpn_pause_thirty,
            60 to R.string.relay_vpn_pause_sixty,
        )
        val palette = glassPalette(LocalDarkTheme.current)
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        var selected by rememberSaveable { mutableIntStateOf(5) }
        var closing by remember { mutableStateOf(false) }
        fun close(confirm: Boolean) {
            if (closing) return
            closing = true
            if (confirm) MessageHelper.sendMsg2Service(this, AppConfig.MSG_VPN_PAUSE, selected)
            scope.launch {
                sheet.hide()
                finish()
            }
        }

        ModalBottomSheet(onDismissRequest = { finish() }, sheetState = sheet,
            containerColor = palette.surfaceTop.copy(alpha = 0.98f),
            contentColor = palette.foreground,
            dragHandle = {
                Box(Modifier.padding(top = 8.dp, bottom = 6.dp).size(28.dp, 3.dp)
                    .background(palette.secondary.copy(alpha = 0.55f), CircleShape))
            },
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)
                .padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(R.drawable.ic_relay_pause), null, Modifier.size(18.dp), tint = palette.connected)
                    Text(stringResource(R.string.relay_vpn_pause_title), style = MaterialTheme.typography.titleMedium)
                }
                Column(Modifier.selectableGroup()) {
                    options.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { (minutes, label) ->
                                val active = minutes == selected
                                Surface(Modifier.weight(1f).padding(vertical = 2.dp), shape = GlassCardShape,
                                    color = if (active) palette.connected.copy(alpha = 0.16f) else palette.surfaceBottom,
                                    border = if (active) BorderStroke(1.dp, palette.connected) else null) {
                                    Box(Modifier.selectable(active, enabled = !closing, role = Role.RadioButton) {
                                        selected = minutes
                                    }.heightIn(min = 44.dp).padding(horizontal = 6.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                                        Text(stringResource(label), style = MaterialTheme.typography.labelLarge,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                    }
                                }
                            }
                        }
                    }
                }
                Surface(shape = GlassCardShape, color = palette.surfaceBottom) {
                    Text(stringResource(R.string.relay_vpn_pause_warning), Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    val actionPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    TextButton(contentPadding = actionPadding, onClick = { close(false) }, enabled = !closing) { Text(stringResource(android.R.string.cancel)) }
                    Button(contentPadding = actionPadding, onClick = { close(true) }, enabled = !closing) { Text(stringResource(R.string.relay_vpn_pause)) }
                }
            }
        }
    }
}
