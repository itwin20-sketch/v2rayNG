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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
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
    backdropTop = Color(0xFFFCFDFF),
    backdropBottom = Color(0xFFEFF4FF),
    foreground = Color(0xFF10223D),
    secondary = Color(0xFF344B69),
    accent = Color(0xFF154395),
    traffic = Color(0xFF15787D),
    connected = Color(0xFF007A6E),
    surfaceTop = Color(0xD6FFFFFF),
    surfaceBottom = Color(0xC4E3EFFB),
    edgeLight = Color(0xE6FFFFFF),
    edgeShadow = Color(0xB0688CBC),
    navigationSurface = Color(0xDEF9FBFF),
    idleControl = Color(0xFF52637A),
    activeControl = Color(0xFF087C80),
    cyanGlow = Color(0xFF70C9F0),
    violetGlow = Color(0xFFB493F2),
)

private val darkGlass = GlassPalette(
    backdropTop = Color(0xFF080D17),
    backdropBottom = Color(0xFF050912),
    foreground = Color(0xFFF0F5FF),
    secondary = Color(0xFFAFBED8),
    accent = Color(0xFF97CEFF),
    traffic = Color(0xFF77DCE4),
    connected = Color(0xFF69DED0),
    surfaceTop = Color(0xBD263A59),
    surfaceBottom = Color(0xCB0C172B),
    edgeLight = Color(0xA1A4CBF9),
    edgeShadow = Color(0x583C5C91),
    navigationSurface = Color(0xE8111B2D),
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

/** Static light layers are cached. The reduced mode keeps the contrast and skips the decorative paths. */
internal fun Modifier.glassBackdrop(palette: GlassPalette, reducedEffects: Boolean): Modifier = drawWithCache {
    val base = Brush.verticalGradient(listOf(palette.backdropTop, palette.backdropBottom))
    if (reducedEffects || size.width <= 0 || size.height <= 0) {
        onDrawBehind { drawRect(base) }
    } else {
        val width = size.width
        val height = size.height
        val radius = size.maxDimension * 0.50f
        val cyan = Brush.radialGradient(
            listOf(palette.cyanGlow.copy(alpha = 0.20f), Color.Transparent),
            center = Offset(width * 0.10f, height * 0.25f),
            radius = radius,
        )
        val violet = Brush.radialGradient(
            listOf(palette.violetGlow.copy(alpha = 0.19f), Color.Transparent),
            center = Offset(width * 0.91f, height * 0.32f),
            radius = radius,
        )
        val upperWave = Path().apply {
            moveTo(-width * 0.07f, height * 0.42f)
            cubicTo(width * 0.21f, height * 0.33f, width * 0.49f, height * 0.35f, width * 0.67f, height * 0.26f)
            cubicTo(width * 0.82f, height * 0.19f, width * 0.93f, height * 0.20f, width * 1.06f, height * 0.12f)
        }
        val lowerWave = Path().apply {
            moveTo(-width * 0.06f, height * 0.48f)
            cubicTo(width * 0.25f, height * 0.43f, width * 0.38f, height * 0.36f, width * 0.62f, height * 0.35f)
            cubicTo(width * 0.83f, height * 0.34f, width * 0.97f, height * 0.26f, width * 1.06f, height * 0.21f)
        }
        val waveLight = Brush.horizontalGradient(
            listOf(Color.Transparent, palette.cyanGlow.copy(alpha = 0.54f), palette.violetGlow.copy(alpha = 0.38f), Color.Transparent)
        )
        val waveHalo = Brush.horizontalGradient(
            listOf(Color.Transparent, palette.cyanGlow.copy(alpha = 0.10f), palette.violetGlow.copy(alpha = 0.14f), Color.Transparent)
        )
        onDrawBehind {
            drawRect(base)
            drawRect(cyan)
            drawRect(violet)
            drawPath(upperWave, waveHalo, style = Stroke(width = 41.dp.toPx()))
            drawPath(upperWave, waveHalo, style = Stroke(width = 19.dp.toPx()))
            drawPath(lowerWave, waveHalo, style = Stroke(width = 25.dp.toPx()))
            drawPath(upperWave, waveLight, alpha = 0.35f, style = Stroke(width = 5.dp.toPx()))
            drawPath(lowerWave, waveLight, alpha = 0.28f, style = Stroke(width = 4.dp.toPx()))
            drawPath(upperWave, waveLight, style = Stroke(width = 1.4.dp.toPx()))
            drawPath(lowerWave, waveLight, style = Stroke(width = 0.9.dp.toPx()))
        }
    }
}

internal fun Modifier.glassSurface(
    palette: GlassPalette,
    shape: Shape = CircleShape,
): Modifier = clip(shape)
    .background(Brush.verticalGradient(listOf(palette.surfaceTop, palette.surfaceBottom)))
    .drawWithCache {
        val highlight = Brush.radialGradient(
            listOf(palette.edgeLight.copy(alpha = 0.40f), Color.Transparent),
            center = Offset(size.width * 0.12f, 0f),
            radius = (size.width * 0.78f).coerceAtLeast(1f),
        )
        val upperReflection = Brush.verticalGradient(
            0f to palette.edgeLight.copy(alpha = 0.27f),
            0.18f to Color.Transparent,
        )
        val lowerReflection = Brush.linearGradient(
            listOf(Color.Transparent, palette.violetGlow.copy(alpha = 0.15f)),
            start = Offset(size.width * 0.2f, size.height * 0.4f),
            end = Offset(size.width, size.height),
        )
        onDrawWithContent {
            drawRect(highlight)
            drawRect(upperReflection)
            drawRect(lowerReflection)
            drawContent()
        }
    }
    .border(
        0.9.dp,
        Brush.linearGradient(
            0f to palette.edgeLight,
            0.24f to palette.cyanGlow.copy(alpha = 0.48f),
            0.58f to palette.edgeShadow,
            0.84f to palette.violetGlow.copy(alpha = 0.42f),
            1f to palette.edgeLight,
        ),
        shape,
    )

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
