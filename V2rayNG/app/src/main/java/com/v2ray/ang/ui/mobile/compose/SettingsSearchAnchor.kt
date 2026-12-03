package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned

internal val LocalSettingsSearchTarget = staticCompositionLocalOf<String?> { null }

@Composable
internal fun Modifier.settingsSearchAnchor(title: String): Modifier {
    if (LocalSettingsSearchTarget.current != title) return this
    val requester = remember { BringIntoViewRequester() }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(placed, title) {
        if (placed) requester.bringIntoView()
    }
    return bringIntoViewRequester(requester)
        .onGloballyPositioned { placed = true }
        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
}
