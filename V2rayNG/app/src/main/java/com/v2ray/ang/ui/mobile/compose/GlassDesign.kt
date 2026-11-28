package com.v2ray.ang.ui.mobile.compose

import android.app.ActivityManager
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

internal val GlassCardShape = RoundedCornerShape(16.dp)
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
    val edgeLight: Color,
    val edgeShadow: Color,
    val navigationSurface: Color,
    val idleControl: Color,
    val activeControl: Color,
    val cyanGlow: Color,
    val violetGlow: Color,
)

private val lightGlass = GlassPalette(
    backdropTop = Color(0xFFF6F8FC),
    backdropBottom = Color(0xFFF0F3F9),
    foreground = Color(0xFF19243A),
    secondary = Color(0xFF4B5970),
    accent = Color(0xFF314BBE),
    traffic = Color(0xFF15787D),
    connected = Color(0xFF007A6E),
    surfaceTop = Color(0xFFFFFFFF),
    surfaceBottom = Color(0xFFE9EEFE),
    edgeLight = Color(0xE6FFFFFF),
    edgeShadow = Color(0xFFDBE2EF),
    navigationSurface = Color(0xFFF9FAFE),
    idleControl = Color(0xFF52637A),
    activeControl = Color(0xFF087C80),
    cyanGlow = Color(0xFF70C9F0),
    violetGlow = Color(0xFFB493F2),
)

private val darkGlass = GlassPalette(
    backdropTop = Color(0xFF151B28),
    backdropBottom = Color(0xFF111724),
    foreground = Color(0xFFF0F5FF),
    secondary = Color(0xFFAFBED8),
    accent = Color(0xFFA9B9FF),
    traffic = Color(0xFF77DCE4),
    connected = Color(0xFF69DED0),
    surfaceTop = Color(0xFF202939),
    surfaceBottom = Color(0xFF293554),
    edgeLight = Color(0xA1A4CBF9),
    edgeShadow = Color(0xFF35425A),
    navigationSurface = Color(0xFF171F2E),
    idleControl = Color(0xFF35445C),
    activeControl = Color(0xFF087A80),
    cyanGlow = Color(0xFF2BBEDB),
    violetGlow = Color(0xFF7E5BEF),
)

internal fun glassPalette(dark: Boolean): GlassPalette = if (dark) darkGlass else lightGlass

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

internal fun Modifier.glassControl(
    palette: GlassPalette,
    active: Boolean,
    failureColor: Color? = null,
): Modifier {
    val base = failureColor ?: if (active) palette.activeControl else palette.idleControl
    return clip(CircleShape)
        .background(Brush.verticalGradient(listOf(lerp(base, Color.White, 0.06f), base)))
        .border(0.5.dp, palette.edgeLight, CircleShape)
}
