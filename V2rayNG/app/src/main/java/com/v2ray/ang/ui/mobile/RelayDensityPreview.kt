package com.v2ray.ang.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.glassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.main.component.catalogRowHeight
import com.v2ray.ang.ui.mobile.main.component.catalogRowVerticalPadding

@Composable
internal fun RelayDensityPreview(compact: Boolean, concise: Boolean) {
    val palette = glassPalette(LocalDarkTheme.current)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp)
            .glassSurface(palette, GlassCardShape)
            .heightIn(min = catalogRowHeight(compact, concise).dp)
            .padding(horizontal = 10.dp, vertical = catalogRowVerticalPadding(compact).dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("🇳🇱", style = MaterialTheme.typography.titleMedium)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.relay_preview_server), color = palette.foreground,
                style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.relay_preview_protocol), color = palette.secondary,
                style = MaterialTheme.typography.bodySmall)
        }
        Text(stringResource(R.string.server_test_delay_value, 34L), color = palette.connected,
            style = MaterialTheme.typography.labelSmall)
    }
}
