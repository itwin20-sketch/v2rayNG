package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R

internal enum class RelayFontSize(val percent: Int, val label: Int) {
    ExtraSmall(85, R.string.relay_font_extra_small),
    Small(90, R.string.relay_font_small),
    P95(95, R.string.relay_font_standard),
    Standard(100, R.string.relay_font_standard),
    P105(105, R.string.relay_font_standard),
    P110(110, R.string.relay_font_large),
    Large(115, R.string.relay_font_large),
    P120(120, R.string.relay_font_large),
    P125(125, R.string.relay_font_large),
    P130(130, R.string.relay_font_large);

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
    var percent by androidx.compose.runtime.remember(selected) { androidx.compose.runtime.mutableIntStateOf(selected.percent) }
    fun apply(value: Int) {
        percent = value.coerceIn(85, 130)
        ThemeManager.setFontSize(RelayFontSize.read(percent.toString()))
    }
    Column(Modifier.padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            androidx.compose.material3.TextButton(onClick = { apply(percent - 5) }, enabled = percent > 85) { Text("−") }
            Text("$percent%")
            androidx.compose.material3.TextButton(onClick = { apply(percent + 5) }, enabled = percent < 130) { Text("+") }
        }
        androidx.compose.material3.Slider(percent.toFloat(), { percent = kotlin.math.round(it).toInt() }, valueRange = 85f..130f,
            steps = 8, onValueChangeFinished = { apply(percent) })
        CompositionLocalProvider(LocalDensity provides systemDensity.withRelayFontSize(RelayFontSize.read(percent.toString()))) {
            Text(stringResource(R.string.relay_font_sample), Modifier.padding(bottom = 8.dp))
        }
    }
}
