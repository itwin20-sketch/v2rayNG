package com.v2ray.ang.ui.mobile.compose

import android.app.ActivityManager
import com.v2ray.ang.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

internal val GlassCardShape = RoundedCornerShape(14.dp)
internal val GlassNavigationShape = RoundedCornerShape(14.dp)

@Immutable
internal data class GlassPalette(
    val backdropTop: Color,
    val backdropBottom: Color,
    val foreground: Color,
    val secondary: Color,
    val accent: Color,
    val traffic: Color,
    val connected: Color,
    val surfaceTop: Color,
    val surfaceBottom: Color,
    val edgeShadow: Color,
    val navigationSurface: Color,
)

private val lightGlass = GlassPalette(
    backdropTop = Color(0xFFF0EFEB),
    backdropBottom = Color(0xFFEAE9E5),
    foreground = Color(0xFF30343C),
    secondary = Color(0xFF5E646E),
    accent = Color(0xFF346E64),
    traffic = Color(0xFF456E68),
    connected = Color(0xFF31695F),
    surfaceTop = Color(0xFFF8F7F4),
    surfaceBottom = Color(0xFFE5E4E0),
    edgeShadow = Color(0xFFD7D5D1),
    navigationSurface = Color(0xFFEEEDE9),
)

private val darkGlass = GlassPalette(
    backdropTop = Color(0xFF121316),
    backdropBottom = Color(0xFF17191E),
    foreground = Color(0xFFE5E7EB),
    secondary = Color(0xFFA0A6B2),
    accent = Color(0xFFA9A6D0),
    traffic = Color(0xFF78AB9F),
    connected = Color(0xFF73AC9F),
    surfaceTop = Color(0xFF1D2026),
    surfaceBottom = Color(0xFF282C34),
    edgeShadow = Color(0xFF343840),
    navigationSurface = Color(0xFF191B21),
)

internal enum class RelayAccent(val label: Int, val light: Long, val dark: Long, val storageKey: String) {
    Lavender(R.string.relay_accent_lavender, 0xFF346E64, 0xFFA9A6D0, "Standard"),
    Silver(R.string.relay_accent_silver, 0xFF515A64, 0xFFADB8C2, "Graphite"),
    Amber(R.string.relay_accent_amber, 0xFF80591D, 0xFFD9B478, "Amber"),
    Emerald(R.string.relay_accent_emerald, 0xFF23674D, 0xFF42B883, "Green"),
    SteelBlue(R.string.relay_accent_steel_blue, 0xFF36578B, 0xFF628FD4, "Blue"),
    Terracotta(R.string.relay_accent_terracotta, 0xFF894833, 0xFFD47B60, "Terracotta"),
    Raspberry(R.string.relay_accent_raspberry, 0xFF893D58, 0xFFC65D82, "Purple"),
    Pearl(R.string.relay_accent_pearl, 0xFF555555, 0xFFE5E5E5, "Pearl"),
    Lime(R.string.relay_accent_lime, 0xFF536522, 0xFFB0CB68, "Lime");

    fun color(darkTheme: Boolean) = Color(if (darkTheme) dark else light)

    fun readableColor(darkTheme: Boolean) = when {
        darkTheme && this == SteelBlue -> Color(0xFF719DE2)
        darkTheme && this == Raspberry -> Color(0xFFDC7A9B)
        else -> color(darkTheme)
    }

    companion object {
        fun fromStored(key: String?): RelayAccent =
            if (key == "Teal") Emerald else entries.firstOrNull { it.storageKey == key } ?: Lavender
    }
}

internal val LocalRelayAccent = androidx.compose.runtime.compositionLocalOf { RelayAccent.Lavender }

@Composable
internal fun glassPalette(dark: Boolean): GlassPalette =
    baseGlassPalette(dark).copy(accent = LocalRelayAccent.current.readableColor(dark))

internal fun baseGlassPalette(dark: Boolean): GlassPalette = if (dark) darkGlass else lightGlass

@Composable
internal fun rememberReducedGlassEffects(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        ContextCompat.getSystemService(context, ActivityManager::class.java)?.isLowRamDevice == true
    }
}

internal fun Modifier.glassBackdrop(palette: GlassPalette, reducedEffects: Boolean): Modifier =
    if (reducedEffects) background(palette.backdropTop)
    else background(Brush.verticalGradient(listOf(palette.backdropTop, palette.backdropBottom)))

internal fun Modifier.glassSurface(
    palette: GlassPalette,
    shape: Shape = CircleShape,
): Modifier = clip(shape)
    .background(palette.surfaceTop)
    .border(1.dp, palette.edgeShadow, shape)

internal fun Modifier.softAccentSurface(palette: GlassPalette, shape: Shape = GlassCardShape): Modifier =
    clip(shape)
        .background(Brush.horizontalGradient(listOf(palette.surfaceBottom, palette.surfaceTop)))
        .border(1.dp, palette.edgeShadow, shape)


internal fun subscriptionMarkerColor(index: Int?, dark: Boolean): Color? {
    val light = listOf(0xFF397B70, 0xFF5F689D, 0xFF80638B, 0xFF936468, 0xFF8C693D, 0xFF58764D, 0xFF527582, 0xFF666E79)
    val night = listOf(0xFF79AA9F, 0xFF9AA5CF, 0xFFB098BB, 0xFFC09497, 0xFFBCA27E, 0xFF9AAF90, 0xFF87AEBD, 0xFFA3AAB5)
    return index?.let { (if (dark) night else light).getOrNull(it) }?.let(::Color)
}
