package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R

internal enum class RelayFontSize(val percent: Int, val label: Int) {
    ExtraSmall(85, R.string.relay_font_extra_small),
    Small(90, R.string.relay_font_small),
    Standard(100, R.string.relay_font_standard),
    Large(115, R.string.relay_font_large);

    val multiplier get() = percent / 100f

    companion object {
        fun read(value: String?): RelayFontSize =
            entries.firstOrNull { it.percent.toString() == value } ?: Standard
    }
}

internal val LocalRelaySystemDensity = staticCompositionLocalOf<Density?> { null }

/** Retains Android's own SP conversion, including nonlinear accessibility scaling. */
internal fun Density.withRelayFontSize(size: RelayFontSize): Density {
    if (size == RelayFontSize.Standard) return this
    val system = this
    val factor = size.multiplier
    return object : Density {
        override val density = system.density
        override val fontScale = system.fontScale * factor

        override fun TextUnit.toDp(): Dp = with(system) { this@toDp.toDp() } * factor
        override fun Dp.toSp(): TextUnit = with(system) { (this@toSp / factor).toSp() }
    }
}

@Composable
internal fun RelayFontSizePicker() {
    val selected by ThemeManager.fontSize.collectAsStateWithLifecycle()
    val systemDensity = LocalRelaySystemDensity.current ?: LocalDensity.current
    Column(Modifier.selectableGroup()) {
        RelayFontSize.entries.forEach { option ->
            val preview = remember(systemDensity, option) { systemDensity.withRelayFontSize(option) }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(option == selected, role = Role.RadioButton) { ThemeManager.setFontSize(option) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = option == selected, onClick = null)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.relay_font_option, stringResource(option.label), option.percent),
                        color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                    CompositionLocalProvider(LocalDensity provides preview) {
                        Text(stringResource(R.string.relay_font_sample),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
