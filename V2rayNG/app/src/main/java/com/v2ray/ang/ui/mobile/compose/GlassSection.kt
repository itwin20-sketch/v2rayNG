package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R

@Composable
internal fun GlassSectionHeader(
    title: String,
    onBack: () -> Unit,
    loading: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val palette = glassPalette(LocalDarkTheme.current)
    Column(Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        .glassSurface(palette, GlassCardShape)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back_24dp), stringResource(R.string.acc_back), tint = palette.accent)
            }
            Text(title, Modifier.weight(1f).semantics { heading() }, color = palette.foreground,
                style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            actions()
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = palette.accent,
            trackColor = palette.edgeShadow.copy(alpha = 0.28f))
    }
}

@Composable
internal fun GlassPreferenceGroup(
    title: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    val palette = glassPalette(LocalDarkTheme.current)
    Column(Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { onExpandedChange(!expanded) }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f).semantics { heading() }, color = palette.foreground,
                style = MaterialTheme.typography.titleMedium)
            Icon(painterResource(R.drawable.ic_expand_more_24dp), null,
                modifier = Modifier.rotate(if (expanded) 180f else 0f), tint = palette.accent)
        }
        if (expanded) content()
    }
}

/** Reuses the palette for standard widgets inside the settings and subscription forms. */
@Composable
internal fun GlassSectionControls(content: @Composable () -> Unit) {
    val palette = glassPalette(LocalDarkTheme.current)
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            primary = palette.accent,
            onPrimary = palette.backdropTop,
            secondary = palette.accent,
            onSecondary = palette.backdropTop,
            surface = palette.backdropTop,
            surfaceContainer = palette.backdropBottom,
            surfaceContainerHigh = palette.backdropBottom,
            onSurface = palette.foreground,
            onSurfaceVariant = palette.secondary,
            outline = palette.secondary,
            outlineVariant = palette.edgeShadow,
        ),
        content = content,
    )
}
