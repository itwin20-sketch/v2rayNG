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
    backdropTop = Color(0xFFF6F8FB),
    backdropBottom = Color(0xFFF1F5FA),
    foreground = Color(0xFF19243A),
    secondary = Color(0xFF4B5970),
    accent = Color(0xFF075DAE),
    traffic = Color(0xFF15787D),
    connected = Color(0xFF007A6E),
    surfaceTop = Color(0xFFFFFFFF),
    surfaceBottom = Color(0xFFE8F3FF),
    edgeShadow = Color(0xFFDBE2EF),
    navigationSurface = Color(0xFFF9FAFE),
)

private val darkGlass = GlassPalette(
    backdropTop = Color(0xFF0B0F1A),
    backdropBottom = Color(0xFF0D1421),
    foreground = Color(0xFFF0F5FF),
    secondary = Color(0xFFAFBED8),
    accent = Color(0xFF65B1FF),
    traffic = Color(0xFF80DDDC),
    connected = Color(0xFF00E5C6),
    surfaceTop = Color(0xFF131D30),
    surfaceBottom = Color(0xFF192741),
    edgeShadow = Color(0xFF293754),
    navigationSurface = Color(0xFF101927),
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
