package com.v2ray.ang.ui.mobile.compose

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private fun relayScheme(dark: Boolean, p: GlassPalette = baseGlassPalette(dark)): androidx.compose.material3.ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = p.accent,
        onPrimary = if (dark) p.backdropTop else Color.White,
        primaryContainer = p.surfaceBottom,
        onPrimaryContainer = p.foreground,
        secondary = p.connected,
        onSecondary = if (dark) p.backdropTop else Color.White,
        secondaryContainer = p.surfaceBottom,
        onSecondaryContainer = p.foreground,
        tertiary = p.traffic,
        onTertiary = if (dark) p.backdropTop else Color.White,
        tertiaryContainer = p.surfaceBottom,
        onTertiaryContainer = p.foreground,
        background = p.backdropTop,
        onBackground = p.foreground,
        surface = p.surfaceTop,
        onSurface = p.foreground,
        surfaceVariant = p.surfaceBottom,
        onSurfaceVariant = p.secondary,
        outline = p.secondary,
        outlineVariant = p.edgeShadow,
        surfaceTint = p.accent,
        surfaceContainerLowest = p.backdropTop,
        surfaceContainerLow = p.backdropBottom,
        surfaceContainer = p.surfaceTop,
        surfaceContainerHigh = p.surfaceBottom,
        surfaceContainerHighest = p.surfaceBottom,
    )
}

private val LightColor = relayScheme(false)
private val DarkColor = relayScheme(true)

// Semantic Colors
val colorPing = Color(0xFF009966) // Green
val colorPingRed = Color(0xFFFF0099) // Pink Red
val colorConfigType = Color(0xFFf97910) // Orange
val colorFabActive = Color(0xFFf97910) // Orange
val colorFabInactiveLight = Color(0xFF9C9C9C) // Gray
val colorFabInactiveDark = Color(0xFF646464) // Dark Gray
val dividerColorLight = Color(0xFFE0E0E0) // Light Gray
val dividerColorDark = Color(0xFF424242) // Dark Gray

object ThemeManager {
    private val _themeMode = MutableStateFlow(
        MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
    )
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _dynamicColorEnabled = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, true)
    )
    val dynamicColorEnabled: StateFlow<Boolean> = _dynamicColorEnabled.asStateFlow()

    fun setThemeMode(mode: String) {
        MmkvManager.encodeSettings(AppConfig.PREF_UI_MODE_NIGHT, mode)
        _themeMode.value = mode
        com.v2ray.ang.receiver.WidgetProvider.refresh(com.v2ray.ang.AngApplication.application)
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        MmkvManager.encodeSettings(AppConfig.PREF_DYNAMIC_COLOR, enabled)
        _dynamicColorEnabled.value = enabled
    }

    internal fun readAccent(): RelayAccent {
        val saved = MmkvManager.decodeSettingsString(AppConfig.PREF_RELAY_ACCENT)
        return RelayAccent.fromStored(saved)
    }

    private val accentState = MutableStateFlow(readAccent())
    internal val accent = accentState.asStateFlow()

    internal fun setAccent(accent: RelayAccent) {
        if (MmkvManager.encodeSettings(AppConfig.PREF_RELAY_ACCENT, accent.storageKey)) {
            accentState.value = accent
            com.v2ray.ang.receiver.WidgetProvider.refresh(com.v2ray.ang.AngApplication.application)
        }
    }

    internal fun readFontSize() = RelayFontSize.read(MmkvManager.decodeSettingsString(AppConfig.PREF_RELAY_FONT_SIZE))
    private val fontSizeState = MutableStateFlow(readFontSize())
    internal val fontSize = fontSizeState.asStateFlow()

    internal fun setFontSize(size: RelayFontSize) {
        if (MmkvManager.encodeSettings(AppConfig.PREF_RELAY_FONT_SIZE, size.percent.toString())) {
            fontSizeState.value = size
            com.v2ray.ang.receiver.WidgetProvider.refresh(com.v2ray.ang.AngApplication.application)
        }
    }

    private fun readStyle() = RelayStyle.read(MmkvManager.decodeSettingsString(AppConfig.PREF_RELAY_STYLE))
    private val styleState = MutableStateFlow(readStyle())
    internal val style = styleState.asStateFlow()

    internal fun setStyle(style: RelayStyle) {
        if (MmkvManager.encodeSettings(AppConfig.PREF_RELAY_STYLE, style.name)) styleState.value = style
    }

    private fun readOpacity() = relayOpacity(MmkvManager.decodeSettingsString(AppConfig.PREF_RELAY_OPACITY)?.toIntOrNull())
    private val opacityState = MutableStateFlow(readOpacity())
    internal val opacity = opacityState.asStateFlow()

    internal fun setOpacity(value: Int, persist: Boolean) {
        val next = relayOpacity(value)
        if (next == opacityState.value) return
        opacityState.value = next
        if (persist) MmkvManager.encodeSettings(AppConfig.PREF_RELAY_OPACITY, next.toString())
    }

    fun refresh() {
        opacityState.value = readOpacity()
        styleState.value = readStyle()
        fontSizeState.value = readFontSize()
        accentState.value = readAccent()
        _themeMode.value =
            MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
        _dynamicColorEnabled.value =
            MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, true)
    }
}

@Composable
fun resolveDarkTheme(): Boolean {
    val mode by ThemeManager.themeMode.collectAsState()
    return when (mode) {
        "1" -> false
        "2" -> true
        else -> isSystemInDarkTheme()
    }
}

val LocalDarkTheme = compositionLocalOf { false }

@Composable
fun AppTheme(
    darkTheme: Boolean = resolveDarkTheme(),
    showNotices: Boolean = true,
    content: @Composable () -> Unit
) {
    val accent by ThemeManager.accent.collectAsState()
    val opacity by ThemeManager.opacity.collectAsState()
    val style by ThemeManager.style.collectAsState()
    val fontSize by ThemeManager.fontSize.collectAsState()
    val systemDensity = LocalDensity.current
    val typographyDensity = remember(systemDensity, fontSize) { systemDensity.withRelayFontSize(fontSize) }
    val colorScheme = remember(darkTheme, accent, style, if (style == RelayStyle.Liquid) opacity else 70) {
        val base = if (style == RelayStyle.Classic) {
            if (darkTheme) DarkColor else LightColor
        } else {
            val palette = styledGlassPalette(darkTheme, style, accent, opacity)
            relayScheme(darkTheme, palette.copy(
                surfaceTop = palette.materialSurface(palette.surfaceTop),
                surfaceBottom = palette.materialSurface(palette.surfaceBottom),
            ))
        }
        base.copy(primary = accent.readableColor(darkTheme), surfaceTint = accent.color(darkTheme),
            background = if (style == RelayStyle.Liquid) Color.Transparent else base.background)
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    var noticeClearance by remember { mutableIntStateOf(0) }
    val reserveNoticeSpace: (Int) -> Unit = remember { { noticeClearance = it } }
    CompositionLocalProvider(
        LocalDensity provides typographyDensity,
        LocalRelaySystemDensity provides systemDensity,
        LocalDarkTheme provides darkTheme,
        LocalRelayAccent provides accent,
        LocalRelayStyle provides style,
        LocalRelayOpacity provides opacity,
        LocalRelayNoticeClearance provides reserveNoticeSpace
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = if (RelayInterface.modern) MaterialTheme.typography.run {
                copy(bodyLarge = bodyMedium, titleLarge = titleMedium, titleMedium = titleSmall)
            } else MaterialTheme.typography
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                LiquidGlassHost(style == RelayStyle.Liquid, darkTheme, accent.readableColor(darkTheme), content = content)
                if (showNotices) AppNotificationBridge(noticeClearance)
            }
        }
    }
}
