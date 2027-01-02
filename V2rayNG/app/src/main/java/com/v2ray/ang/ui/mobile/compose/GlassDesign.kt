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
import androidx.compose.ui.graphics.compositeOver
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
    val styled: Boolean = false,
    val liquidOpacity: Float? = null,
    val modern: Boolean = false,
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
internal fun glassPalette(dark: Boolean): GlassPalette {
    val base = styledGlassPalette(dark, LocalRelayStyle.current, LocalRelayAccent.current, LocalRelayOpacity.current)
    if (!RelayInterface.modern) return base
    return base.copy(modern = true, edgeShadow = base.edgeShadow.copy(alpha = .46f))
}

internal enum class RelayStyle(val label: Int) {
    Classic(R.string.relay_style_classic),
    Amoled(R.string.relay_style_amoled),
    Liquid(R.string.relay_style_liquid);

    companion object {
        fun read(value: String?) = entries.firstOrNull { it.name == value } ?: Classic
    }
}

internal val LocalRelayStyle = androidx.compose.runtime.compositionLocalOf { RelayStyle.Classic }

internal val LocalRelayOpacity = androidx.compose.runtime.compositionLocalOf { 70 }

internal fun relayOpacity(value: Int?) = (value ?: 70).coerceIn(55, 90)

internal fun styledGlassPalette(dark: Boolean, style: RelayStyle, accent: RelayAccent, opacity: Int = 70): GlassPalette {
    val base = baseGlassPalette(dark).copy(accent = accent.readableColor(dark))
    if (style == RelayStyle.Classic) return base
    fun tint(color: Color, amount: Float) = androidx.compose.ui.graphics.lerp(color, base.accent, amount)
    val black = style == RelayStyle.Amoled && dark
    if (style == RelayStyle.Liquid) return base.copy(
        backdropTop = Color(if (dark) 0xFF0A111A else 0xFFEDF4FC),
        backdropBottom = Color(if (dark) 0xFF23394C else 0xFFC9DCED),
        surfaceTop = Color(if (dark) 0xFF334958 else 0xFFFFFFFF),
        surfaceBottom = Color(if (dark) 0xFF121D2B else 0xFFDCE8F2),
        edgeShadow = Color(if (dark) 0xFF7998AB else 0xFF829CB1),
        navigationSurface = Color(if (dark) 0xFF152331 else 0xFFE1EBF4),
        styled = true,
        liquidOpacity = relayOpacity(opacity) / 100f,
    )
    val liquid = false
    val top = when {
        black -> Color.Black
        liquid -> tint(base.backdropTop, 0.10f)
        else -> tint(base.backdropTop, 0.03f)
    }
    return base.copy(
        backdropTop = top,
        backdropBottom = if (black) top else tint(base.backdropBottom, if (liquid) 0.16f else 0.05f),
        surfaceTop = if (black) Color(0xFF101218) else tint(base.surfaceTop, if (liquid) 0.12f else 0.04f),
        surfaceBottom = if (black) Color(0xFF08090C) else tint(base.surfaceBottom, if (liquid) 0.07f else 0.02f),
        edgeShadow = tint(base.edgeShadow, if (liquid) 0.26f else 0.18f),
        navigationSurface = tint(if (black) Color(0xFF0B0D11) else base.navigationSurface, 0.06f),
        styled = true,
    )
}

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
    else if (palette.modern && palette.liquidOpacity != null) {
        background(Brush.verticalGradient(listOf(palette.backdropTop,
            Color(0x223962CB).compositeOver(palette.backdropTop),
            palette.accent.copy(alpha = .13f).compositeOver(palette.backdropBottom), palette.backdropBottom)))
            .background(Brush.radialGradient(listOf(Color(0x303AA8EB), Color.Transparent)))
    }
    else background(Brush.verticalGradient(listOf(palette.backdropTop, palette.backdropBottom)))

internal fun Modifier.glassSurface(
    palette: GlassPalette,
    shape: Shape = CircleShape,
): Modifier {
    val opacity = palette.liquidOpacity
    if (opacity != null) {
        return clip(shape)
            .background(Brush.linearGradient(listOf(
                if (palette.modern) Color.White.copy(alpha = .10f).compositeOver(palette.liquidFill(palette.surfaceTop))
                else palette.liquidFill(palette.surfaceTop),
                palette.liquidFill(palette.surfaceBottom),
                palette.liquidFill(palette.surfaceTop, 0.76f),
            )))
            .border(if (palette.modern) .5.dp else 1.dp, Brush.linearGradient(listOf(
                palette.edgeShadow,
                palette.edgeShadow.copy(alpha = 0.18f + opacity * 0.35f),
                palette.edgeShadow.copy(alpha = 0.40f + opacity * 0.50f),
            )), shape)
    }
    return clip(shape)
    .then(if (palette.styled) Modifier.background(Brush.verticalGradient(listOf(palette.surfaceTop, palette.surfaceBottom)))
        else Modifier.background(palette.surfaceTop))
    .border(1.dp, palette.edgeShadow, shape)
}

internal fun Modifier.liquidOr(palette: GlassPalette, classic: Modifier, shape: Shape = GlassCardShape): Modifier =
    then(if (palette.liquidOpacity != null) Modifier.glassSurface(palette, shape) else classic)

// Expand the small saved slider range into a perceptible fill range. Text is drawn above it.
internal fun GlassPalette.liquidFill(color: Color, strength: Float = 1f): Color {
    val value = liquidOpacity ?: return color
    val fraction = ((value - 0.55f) / 0.35f).coerceIn(0f, 1f)
    return color.copy(alpha = (0.25f + 0.70f * fraction) * strength)
}

internal fun GlassPalette.materialSurface(color: Color): Color {
    if (liquidOpacity == null) return color
    return liquidFill(color).compositeOver(backdropTop)
}

internal fun Modifier.softAccentSurface(palette: GlassPalette, shape: Shape = GlassCardShape): Modifier =
    if (palette.liquidOpacity != null) glassSurface(palette, shape) else clip(shape)
        .background(Brush.horizontalGradient(listOf(palette.surfaceBottom, palette.surfaceTop)))
        .border(1.dp, palette.edgeShadow, shape)


internal fun subscriptionMarkerColor(index: Int?, dark: Boolean): Color? {
    val light = listOf(0xFF397B70, 0xFF5F689D, 0xFF80638B, 0xFF936468, 0xFF8C693D, 0xFF58764D, 0xFF527582, 0xFF666E79)
    val night = listOf(0xFF79AA9F, 0xFF9AA5CF, 0xFFB098BB, 0xFFC09497, 0xFFBCA27E, 0xFF9AAF90, 0xFF87AEBD, 0xFFA3AAB5)
    return index?.let { (if (dark) night else light).getOrNull(it) }?.let(::Color)
}
