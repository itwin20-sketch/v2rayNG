package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.lerp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RelayBottomSheet(
    palette: GlassPalette,
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit,
) {
    // The modal owns its position, shape and clipping. A glass clip on its outer
    // modifier clips the translated sheet during layout and drag.
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = if (palette.liquidOpacity != null)
            lerp(palette.backdropBottom, palette.surfaceTop, palette.liquidOpacity) else palette.surfaceTop,
        contentColor = palette.foreground,
        dragHandle = dragHandle,
        content = content,
    )
}
