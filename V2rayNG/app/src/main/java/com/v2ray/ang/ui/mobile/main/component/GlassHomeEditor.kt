package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.GlassCardShape
import com.v2ray.ang.ui.mobile.compose.GlassPalette
import com.v2ray.ang.ui.mobile.compose.glassSurface
import com.v2ray.ang.ui.mobile.compose.reorderableDragHandle
import com.v2ray.ang.ui.mobile.main.HomeBlock
import com.v2ray.ang.ui.mobile.main.HomeLayout
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
internal fun GlassHomeEditor(
    draft: HomeLayout,
    saving: Boolean,
    palette: GlassPalette,
    onChange: (HomeLayout) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val editableBlocks = draft.order.filterNot { it == HomeBlock.Regions }
    val listState = rememberLazyListState()
    val dragState = rememberReorderableLazyListState(listState) { from, to ->
        val fromId = from.key as? String ?: return@rememberReorderableLazyListState
        val toId = to.key as? String ?: return@rememberReorderableLazyListState
        if (!saving) onChange(draft.move(fromId, toId))
    }
    val moveUp = stringResource(R.string.glass_home_move_up)
    val moveDown = stringResource(R.string.glass_home_move_down)
    Column(
        modifier.fillMaxSize().padding(horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LazyColumn(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().weight(1f),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.glass_home_edit),
                    modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
                    color = palette.foreground,
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    stringResource(R.string.glass_home_edit_hint),
                    modifier = Modifier.padding(bottom = 6.dp),
                    color = palette.secondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            item {
                Row(
                    Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.glass_home_compact),
                        Modifier.weight(1f), color = palette.foreground,
                    )
                    Switch(
                        checked = draft.compact,
                        enabled = !saving,
                        onCheckedChange = { onChange(draft.copy(compact = it)) },
                    )
                }
            }
            itemsIndexed(editableBlocks, key = { _, block -> block.id }) { index, block ->
                ReorderableItem(dragState, key = block.id) { isDragging ->
                    val title = stringResource(block.label)
                    val actions = buildList {
                        if (!saving && index > 0) add(CustomAccessibilityAction(moveUp) {
                            onChange(draft.move(block.id, editableBlocks[index - 1].id))
                            true
                        })
                        if (!saving && index < editableBlocks.lastIndex) add(CustomAccessibilityAction(moveDown) {
                            onChange(draft.move(block.id, editableBlocks[index + 1].id))
                            true
                        })
                    }
                    Row(
                        Modifier.fillMaxWidth().glassSurface(palette, GlassCardShape)
                            .heightIn(min = 48.dp)
                            .semantics { customActions = actions }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_menu_24dp),
                            contentDescription = null,
                            tint = if (isDragging) palette.accent else palette.secondary,
                            modifier = (if (saving) Modifier else reorderableDragHandle()).size(34.dp)
                                .padding(7.dp),
                        )
                        Text(title, Modifier.weight(1f), color = palette.foreground)
                        Switch(
                            checked = block !in draft.hidden,
                            enabled = !saving,
                            onCheckedChange = { visible ->
                                onChange(draft.copy(hidden = if (visible) draft.hidden - block else draft.hidden + block))
                            },
                            modifier = Modifier.semantics {
                                contentDescription = title
                            },
                        )
                    }
                }
            }
        }
        Row(
            Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = { onChange(HomeLayout()) }, enabled = !saving) {
                Text(stringResource(R.string.glass_home_reset), color = palette.accent)
            }
            TextButton(onClick = onCancel, enabled = !saving) {
                Text(stringResource(android.R.string.cancel), color = palette.secondary)
            }
            TextButton(onClick = onSave, enabled = !saving) {
                Text(stringResource(R.string.glass_home_save), color = palette.accent)
            }
        }
    }
}
