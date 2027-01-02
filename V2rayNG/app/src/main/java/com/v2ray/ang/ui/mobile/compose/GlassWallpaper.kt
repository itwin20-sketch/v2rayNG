package com.v2ray.ang.ui.mobile.compose

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object GlassWallpaper {
    const val IMAGE = "relay_glass_wallpaper"
    const val BRIGHTNESS = "relay_glass_brightness"
    const val BLUR = "relay_glass_blur"
    var image by mutableStateOf(MmkvManager.decodeSettingsString(IMAGE))
    var brightness by mutableIntStateOf(MmkvManager.decodeSettingsString(BRIGHTNESS)?.toIntOrNull()?.coerceIn(70, 120) ?: 105)
    var blur by mutableIntStateOf(MmkvManager.decodeSettingsString(BLUR)?.toIntOrNull()?.coerceIn(0, 100) ?: 50)
}

@Composable
internal fun GlassWallpaperPreference() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val encoded = withContext(Dispatchers.IO) {
                runCatching {
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    require(options.outWidth > 0 && options.outHeight > 0)
                    val edge = maxOf(options.outWidth, options.outHeight)
                    options.inSampleSize = if (edge > 768) Integer.highestOneBit((edge - 1) / 768) * 2 else 1
                    options.inJustDecodeBounds = false
                    val bitmap = requireNotNull(context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, options)
                    })
                    val bytes = java.io.ByteArrayOutputStream()
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, bytes))
                    bitmap.recycle()
                    Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
                }.getOrNull()
            }
            failed = encoded == null || !MmkvManager.encodeSettings(GlassWallpaper.IMAGE, encoded)
            if (!failed) GlassWallpaper.image = encoded
            busy = false
        }
    }
    Column(Modifier.fillMaxWidth().padding(12.dp)) {
        LiquidGlassHost(true, LocalDarkTheme.current, MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth().height(100.dp)) {
            Box(Modifier.fillMaxSize()) {}
        }
        Text(stringResource(R.string.relay_wallpaper_brightness, GlassWallpaper.brightness))
        Slider(GlassWallpaper.brightness.toFloat(), { GlassWallpaper.brightness = it.toInt() },
            valueRange = 70f..120f, onValueChangeFinished = {
                MmkvManager.encodeSettings(GlassWallpaper.BRIGHTNESS, GlassWallpaper.brightness.toString())
            })
        Text(stringResource(R.string.relay_wallpaper_blur, GlassWallpaper.blur))
        Slider(GlassWallpaper.blur.toFloat(), { GlassWallpaper.blur = it.toInt() },
            valueRange = 0f..100f, onValueChangeFinished = {
                MmkvManager.encodeSettings(GlassWallpaper.BLUR, GlassWallpaper.blur.toString())
            })
        TextButton(onClick = { picker.launch("image/*") }, enabled = !busy) {
            Text(stringResource(R.string.relay_wallpaper_pick))
        }
        TextButton(enabled = !busy, onClick = {
            GlassWallpaper.image = null
            GlassWallpaper.brightness = 105
            GlassWallpaper.blur = 50
            listOf(GlassWallpaper.IMAGE, GlassWallpaper.BRIGHTNESS, GlassWallpaper.BLUR).forEach {
                MmkvManager.encodeSettings(it, null as String?)
            }
            failed = false
        }) { Text(stringResource(R.string.relay_wallpaper_reset)) }
        if (failed) Text(stringResource(R.string.relay_wallpaper_error), color = MaterialTheme.colorScheme.error)
    }
}
