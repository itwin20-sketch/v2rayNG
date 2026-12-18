package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R

@Composable
internal fun RelayStylePreferences() {
    val style by ThemeManager.style.collectAsState()
    val opacity by ThemeManager.opacity.collectAsState()
    val dark = LocalDarkTheme.current
    val accent = LocalRelayAccent.current
    GlassPreferenceGroup(stringResource(R.string.relay_style)) {
        Row(Modifier.fillMaxWidth().padding(8.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RelayStyle.entries.forEach { option ->
                val selected = option == style
                val palette = remember(dark, option, accent, opacity) { styledGlassPalette(dark, option, accent, opacity) }
                Column(Modifier.weight(1f).selectable(selected, role = Role.RadioButton) { ThemeManager.setStyle(option) },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.fillMaxWidth()
                        .glassSurface(palette.copy(surfaceTop = palette.backdropTop), GlassCardShape)
                        .then(if (selected) Modifier.border(1.dp, palette.accent, GlassCardShape) else Modifier)
                        .padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (selected) "RELAY ✓" else "RELAY", color = palette.foreground, style = MaterialTheme.typography.labelSmall)
                        repeat(3) { index ->
                            Box(Modifier.fillMaxWidth().height(9.dp).glassSurface(palette), contentAlignment = Alignment.CenterStart) {
                                Box(Modifier.padding(start = 4.dp).width(20.dp).height(2.dp)
                                    .background(if (index == 1) palette.accent else palette.secondary))
                            }
                        }
                    }
                    Text(stringResource(option.label), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 4.dp))
                }
            }
        }
        if (style == RelayStyle.Liquid) {
            Column(Modifier.padding(horizontal = 12.dp)) {
                Text("${stringResource(R.string.relay_glass_opacity)} · $opacity%", style = MaterialTheme.typography.labelMedium)
                Slider(value = opacity.toFloat(), onValueChange = { ThemeManager.setOpacity(it.toInt(), persist = false) },
                    onValueChangeFinished = { ThemeManager.setOpacity(ThemeManager.opacity.value, persist = true) },
                    valueRange = 55f..90f)
            }
        }
    }
    GlassPreferenceGroup(stringResource(R.string.relay_appearance_theme_colors)) { AccentPicker() }
}
