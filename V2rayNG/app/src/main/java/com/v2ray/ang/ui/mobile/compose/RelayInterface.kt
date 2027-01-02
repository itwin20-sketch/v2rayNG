package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.main.component.drawPowerSymbol

internal object RelayInterface {
    private const val KEY = "relay_modern_interface"
    var modern by mutableStateOf(MmkvManager.decodeSettingsBool(KEY, false))
        private set

    fun select(value: Boolean) {
        if (MmkvManager.encodeSettings(KEY, value)) modern = value
    }
}

@Composable
internal fun InterfacePicker() {
    val palette = glassPalette(LocalDarkTheme.current)
    GlassPreferenceGroup(stringResource(R.string.relay_interface_mode)) {
        Row(Modifier.fillMaxWidth().padding(10.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (modern in listOf(false, true)) {
                val selected = RelayInterface.modern == modern
                Column(Modifier.weight(1f).glassSurface(palette, GlassCardShape)
                    .then(if (selected) Modifier.border(1.dp, palette.accent, GlassCardShape) else Modifier)
                    .selectable(selected, role = Role.RadioButton) { RelayInterface.select(modern) }
                    .padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.height(74.dp).fillMaxWidth().glassBackdrop(palette, false).padding(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
                        if (modern) Canvas(Modifier.size(34.dp)) {
                            drawCircle(palette.accent.copy(alpha = .18f))
                            drawPowerSymbol(palette.accent, 8.dp.toPx(), 2.dp.toPx())
                        }
                        repeat(if (modern) 1 else 4) {
                            Box(Modifier.fillMaxWidth().height(9.dp).background(palette.secondary.copy(alpha = .18f), GlassCardShape)) {
                                Box(Modifier.padding(3.dp).fillMaxWidth(.45f).height(3.dp).background(palette.accent))
                            }
                        }
                    }
                    Text(stringResource(if (modern) R.string.relay_modern else R.string.relay_classic_ui),
                        style = MaterialTheme.typography.labelMedium, color = if (selected) palette.accent else palette.foreground)
                }
            }
        }
    }
}
