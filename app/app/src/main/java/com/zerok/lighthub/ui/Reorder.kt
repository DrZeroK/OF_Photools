package com.zerok.lighthub.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex

/**
 * Long-press-and-drag reordering of one list inside a [LazyGridState].
 * Several lists can share a grid (devices + groups); a card only swaps with cards of its own list.
 * shortcut: no auto-scroll at the grid edges, add it if lists outgrow one screen.
 */
internal class Reorder<T>(private val grid: LazyGridState, private val keyOf: (T) -> Any) {
    internal var source: List<T> = emptyList()
    internal var onCommit: (List<T>) -> Unit = {}
    private var local by mutableStateOf<List<T>?>(null)
    // Source the last commit was made against: keep showing [local] until the repository's new list arrives.
    private var committedFrom: List<T>? = null
    var dragging by mutableStateOf<Any?>(null)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    val items: List<T>
        get() = local?.takeIf { dragging != null || source === committedFrom } ?: source

    fun start(key: Any) {
        local = source
        committedFrom = null
        dragging = key
        offset = Offset.Zero
    }

    fun drag(delta: Offset) {
        offset += delta
        val list = local ?: return
        val visible = grid.layoutInfo.visibleItemsInfo
        val current = visible.firstOrNull { it.key == dragging } ?: return
        val center = current.offset.toOffset() + offset +
            Offset(current.size.width / 2f, current.size.height / 2f)
        val target = visible.firstOrNull {
            it.key != dragging &&
                center.x >= it.offset.x && center.x <= it.offset.x + it.size.width &&
                center.y >= it.offset.y && center.y <= it.offset.y + it.size.height
        } ?: return
        val from = list.indexOfFirst { keyOf(it) == dragging }
        val to = list.indexOfFirst { keyOf(it) == target.key }
        if (from < 0 || to < 0) return
        local = list.toMutableList().apply { add(to, removeAt(from)) }
        // The card is laid out in the target's slot next frame; shift the drag offset so it stays under the finger.
        offset += (current.offset - target.offset).toOffset()
    }

    fun end() {
        val list = local
        if (list != null && list != source) {
            committedFrom = source
            onCommit(list)
        } else {
            local = null
        }
        dragging = null
        offset = Offset.Zero
    }
}

@Composable
internal fun <T> rememberReorder(
    grid: LazyGridState,
    source: List<T>,
    keyOf: (T) -> Any,
    onCommit: (List<T>) -> Unit,
): Reorder<T> {
    val reorder = remember(grid) { Reorder(grid, keyOf) }
    reorder.source = source
    reorder.onCommit = onCommit
    return reorder
}

/** Put on the root of each lazy item; [key] must equal the item's lazy key. */
@Composable
internal fun Modifier.reorderable(reorder: Reorder<*>, key: Any): Modifier {
    val haptic = LocalHapticFeedback.current
    return zIndex(if (reorder.dragging == key) 1f else 0f)
        .graphicsLayer {
            if (reorder.dragging == key) {
                translationX = reorder.offset.x
                translationY = reorder.offset.y
                scaleX = 1.03f
                scaleY = 1.03f
                alpha = 0.92f
            }
        }
        .pointerInput(reorder, key) {
            detectDragGesturesAfterLongPress(
                onDragStart = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    reorder.start(key)
                },
                onDrag = { change, delta ->
                    change.consume()
                    reorder.drag(delta)
                },
                onDragEnd = reorder::end,
                onDragCancel = reorder::end,
            )
        }
}
