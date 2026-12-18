package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R

@Composable
internal fun AccentPicker() {
    val selected by ThemeManager.accent.collectAsStateWithLifecycle()
    val dark = LocalDarkTheme.current
    val palette = glassPalette(dark)
    Text(stringResource(R.string.relay_interface_accent), Modifier.padding(horizontal = 12.dp),
        color = palette.foreground, style = MaterialTheme.typography.titleSmall)
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).selectableGroup(), horizontalAlignment = Alignment.CenterHorizontally) {
        RelayAccent.entries.chunked(3).forEach { row ->
            Row(Modifier.widthIn(max = 216.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { accent ->
                    val label = stringResource(accent.label)
                    Box(
                        Modifier.weight(1f).heightIn(min = 48.dp)
                            .selectable(accent == selected, role = Role.RadioButton) { ThemeManager.setAccent(accent) }
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) {
                        val outline = Modifier.size(30.dp)
                        Box(
                            if (accent == selected) outline.border(2.dp, palette.foreground, CircleShape) else outline,
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(24.dp).background(accent.color(dark), CircleShape))
                        }
                    }
                }
            }
        }
    }
    Text(stringResource(selected.label), Modifier.padding(horizontal = 12.dp), color = palette.foreground,
        style = MaterialTheme.typography.bodySmall)
}
