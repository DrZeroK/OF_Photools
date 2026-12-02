package com.zerok.lighthub.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Long-press-and-drag reordering of one list inside a [LazyGridState].
 * Several lists can share a grid (devices + groups); a card only swaps with cards of its own list.
 * shortcut: no auto-scroll at the grid edges, add it if lists outgrow one screen.
 */
internal class Reorder<T>(
    private val grid: LazyGridState,
    private val scope: CoroutineScope,
    private val keyOf: (T) -> Any,
) {
    // Snapshot-backed: the lazy grid's content DSL reads [items] once per execution, so a plain
    // field would leave renamed/edited rows stale whenever the grid itself skips recomposition.
    internal var source: List<T> by mutableStateOf(emptyList())
    internal var onCommit: (List<T>) -> Unit = {}
    private var local by mutableStateOf<List<T>?>(null)
    // Source the last commit was made against: keep showing [local] until the repository's new list arrives.
    private var committedFrom: List<T>? = null
    private var settle: Job? = null

    var dragging by mutableStateOf<Any?>(null)
        private set

    /** Card that was just dropped and is springing back into its slot. */
    var settling by mutableStateOf<Any?>(null)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    val items: List<T>
        get() = local?.takeIf { dragging != null || source === committedFrom } ?: source

    fun isActive(key: Any) = dragging == key || settling == key

    fun start(key: Any) {
        settle?.cancel()
        settling = null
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
        val key = dragging ?: return
        val list = local
        if (list != null && list != source) {
            committedFrom = source
            onCommit(list)
        } else {
            local = null
        }
        dragging = null
        settling = key
        settle = scope.launch {
            animate(
                typeConverter = Offset.VectorConverter,
                initialValue = offset,
                targetValue = Offset.Zero,
                animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow),
            ) { value, _ -> offset = value }
            settling = null
        }
    }
}

@Composable
internal fun <T> rememberReorder(
    grid: LazyGridState,
    source: List<T>,
    keyOf: (T) -> Any,
    onCommit: (List<T>) -> Unit,
): Reorder<T> {
    val scope = rememberCoroutineScope()
    val reorder = remember(grid) { Reorder(grid, scope, keyOf) }
    reorder.source = source
    reorder.onCommit = onCommit
    return reorder
}

private val LiftShape = RoundedCornerShape(20.dp)

/** Put on the root of each lazy item; [key] must equal the item's lazy key. */
@Composable
internal fun LazyGridItemScope.reorderable(reorder: Reorder<*>, key: Any): Modifier {
    val haptic = LocalHapticFeedback.current
    val lifted = reorder.dragging == key
    val lift by animateFloatAsState(
        if (lifted) 1f else 0f,
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "lift",
    )
    return Modifier
        // Neighbours glide aside; the card under the finger positions itself via [Reorder.offset].
        .animateItem(
            placementSpec = if (reorder.isActive(key)) null
            else spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset(1, 1)),
        )
        .zIndex(if (reorder.isActive(key)) 1f else 0f)
        .graphicsLayer {
            if (reorder.isActive(key)) {
                translationX = reorder.offset.x
                translationY = reorder.offset.y
            }
            val s = 1f + 0.04f * lift
            scaleX = s
            scaleY = s
            shadowElevation = 18.dp.toPx() * lift
            shape = LiftShape
            clip = false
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
