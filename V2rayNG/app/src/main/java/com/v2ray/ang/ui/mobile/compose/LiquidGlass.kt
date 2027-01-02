package com.v2ray.ang.ui.mobile.compose

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class GlassTokens(val low: Float, val high: Float) {
    Row(.12f, .20f), Panel(.16f, .24f), Navigation(.24f, .32f), Lens(.15f, .25f), Overlay(.32f, .45f);

    fun tint(opacity: Float) = low + (high - low) * ((opacity - .55f) / .35f).coerceIn(0f, 1f)
}

private data class Backdrop(val size: IntSize, val base: ImageBitmap, val soft: ImageBitmap, val deep: ImageBitmap)
private val LocalBackdrop = compositionLocalOf<Backdrop?> { null }

// Only the static wallpaper is sampled. Two small filtered mip levels are shared across rows.
private fun renderBackdrop(size: IntSize, density: Float, dark: Boolean, accent: Color, wallpaper: Bitmap?, brightness: Int, blur: Int): Backdrop {
    val width = (size.width / 4).coerceAtLeast(1)
    val height = (size.height / 4).coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.DITHER_FLAG)
    val top = if (dark) 0xff101f42 else 0xffdce9ff
    val bottom = if (dark) 0xff070a12 else 0xfff6f8fc
    paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), top.toInt(), bottom.toInt(), Shader.TileMode.CLAMP)
    canvas.drawPaint(paint)
    fun pool(x: Float, y: Float, radius: Float, color: Color, strength: Float) {
        val light = color.copy(alpha = strength * if (dark) .80f else .38f)
        paint.shader = RadialGradient(width * x, height * y, width * radius,
            light.toArgb(), light.copy(alpha = 0f).toArgb(), Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
    }
    pool(.16f, .02f, .78f, Color(0xff365de2), .47f)
    pool(.76f, .35f, .68f, Color(0xff009abb), .39f)
    pool(.12f, .57f, .71f, Color(0xff7458cd), .32f)
    pool(.65f, .48f, .56f, accent, .09f)
    pool(.36f, .29f, .26f, Color(0xff78d3ff), .10f)
    if (wallpaper != null) {
        val scale = maxOf(width.toFloat() / wallpaper.width, height.toFloat() / wallpaper.height)
        val x = (width - wallpaper.width * scale) / 2
        val y = (height - wallpaper.height * scale) / 2
        canvas.drawBitmap(wallpaper, null, android.graphics.RectF(x, y, width - x, height - y), Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.drawColor((if (dark) Color.Black.copy(alpha = .46f) else Color.White.copy(alpha = .52f)).toArgb())
    }
    val shade = (brightness - 100) / 100f
    canvas.drawColor((if (shade >= 0) Color.White else Color.Black).copy(alpha = kotlin.math.abs(shade)).toArgb())
    fun filtered(dp: Int): ImageBitmap {
        if (dp == 0) return bitmap.asImageBitmap()
        val step = (density * dp / 4).toInt().coerceAtLeast(2)
        // Average a succession of half-size samples to avoid aliasing on large reductions.
        var image = bitmap
        var divisor = 2
        while (divisor <= step) {
            image = Bitmap.createScaledBitmap(image, maxOf(1, width / divisor), maxOf(1, height / divisor), true)
            divisor *= 2
        }
        return Bitmap.createScaledBitmap(image, maxOf(1, width / step), maxOf(1, height / step), true).asImageBitmap()
    }
    return Backdrop(size, bitmap.asImageBitmap(), filtered(24 * blur / 100), filtered(36 * blur / 100))
}

@Composable
internal fun LiquidGlassHost(enabled: Boolean, dark: Boolean, accent: Color, modifier: Modifier = Modifier.fillMaxSize(), content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current.density
    val reduced = rememberReducedGlassEffects()
    val encoded = GlassWallpaper.image
    val brightness = GlassWallpaper.brightness
    val blur = GlassWallpaper.blur
    val wallpaper by produceState<Bitmap?>(null, encoded) {
        value = withContext(Dispatchers.IO) {
            encoded?.let { runCatching {
                val bytes = android.util.Base64.decode(it, android.util.Base64.NO_WRAP)
                val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                require(options.outWidth in 1..768 && options.outHeight in 1..768)
                options.inJustDecodeBounds = false
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            }.getOrNull() }
        }
    }
    val backdrop by produceState<Backdrop?>(null, listOf(size, density, dark, accent, wallpaper, brightness, blur)) {
        if (size.width > 0 && size.height > 0) {
            value = withContext(Dispatchers.Default) { renderBackdrop(size, density, dark, accent, wallpaper, brightness, if (reduced) 0 else blur) }
        }
    }
    CompositionLocalProvider(LocalBackdrop provides backdrop) {
        Box(modifier.onSizeChanged { size = it }.drawWithCache {
            val image = backdrop
            onDrawBehind {
                if (image == null) drawRect(if (dark) Color(0xff101f42) else Color(0xffdce9ff))
                else drawImage(image.base, dstSize = image.size, filterQuality = FilterQuality.Low)
            }
        }) { content() }
    }
}

internal fun Modifier.liquidSurface(palette: GlassPalette, shape: Shape, role: GlassTokens): Modifier = composed {
    val image = LocalBackdrop.current
    val offset = remember { mutableStateOf(IntOffset.Zero) }
    val tracking = if (image == null) Modifier else Modifier.onGloballyPositioned {
        offset.value = it.positionInWindow().round()
    }
    val alpha = role.tint(requireNotNull(palette.liquidOpacity))
    val dark = palette.backdropTop.luminance() < .5f
    val edge = if (dark) Color.White else Color(0xff244067)
    val outline = remember(edge, palette.edgeShadow, role, palette.accent) {
        val rim = if (palette.edgeShadow == palette.accent) palette.accent else edge.copy(alpha = .21f)
        if (role == GlassTokens.Lens) Brush.linearGradient(listOf(
            edge.copy(alpha = .58f), palette.accent.copy(alpha = .24f), edge.copy(alpha = .32f)
        )) else Brush.linearGradient(listOf(rim, edge.copy(alpha = .055f), edge.copy(alpha = .12f)))
    }
    this.then(tracking).clip(shape).drawWithCache {
        val highlight = Brush.verticalGradient(listOf(Color.White.copy(alpha = .067f), Color.Transparent),
            endY = (size.height * .45f).coerceAtLeast(1f))
        val tint = palette.surfaceTop.copy(alpha = alpha)
        val texture = if (role == GlassTokens.Navigation || role == GlassTokens.Overlay) image?.deep else image?.soft
        onDrawBehind {
            if (image != null && texture != null) {
                val position = offset.value
                drawImage(texture, dstOffset = IntOffset(-position.x, -position.y), dstSize = image.size,
                    filterQuality = FilterQuality.Low)
            }
            drawRect(tint)
            drawRect(highlight)
        }
    }.border(if (role == GlassTokens.Lens) 1.dp else .5.dp, outline, shape)
}
