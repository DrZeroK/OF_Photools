package com.zerok.lighthub.ui.theme

import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * iOS rubber-band overscroll for every scrolling list (provided through LocalOverscrollFactory).
 *
 * It moves the content in the layout phase rather than stretching it while drawing, as Android's
 * default does, so glass inside the list is told it moved and keeps its patch of the picture lined up
 * through the bounce.
 */
object IosOverscrollFactory : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = IosOverscroll()
    override fun hashCode(): Int = 0x105
    override fun equals(other: Any?): Boolean = other === this
}

/** UIScrollView's rubber band: the further past the edge, the less the content follows the finger. */
internal fun rubberBand(travel: Float, dimension: Float): Float {
    if (dimension <= 0f) return 0f
    return sign(travel) * (1f - 1f / (abs(travel) * 0.55f / dimension + 1f)) * dimension
}

private class IosOverscroll : OverscrollEffect {
    /** Where the content is drawn, relative to where scrolling put it. */
    private var offset by mutableStateOf(Offset.Zero)
    /** Finger travel past the edge; [offset] is its rubber-banded image. */
    private var travel = Offset.Zero
    private var extent = Size.Zero

    override val isInProgress: Boolean get() = offset != Offset.Zero

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        if (source != NestedScrollSource.UserInput) return performScroll(delta)
        // Pulling back towards the content first undoes the stretch.
        val relief = Offset(unwind(travel.x, delta.x), unwind(travel.y, delta.y))
        travel += relief
        val scrolled = performScroll(delta - relief)
        val past = delta - relief - scrolled
        travel += past
        offset = Offset(rubberBand(travel.x, extent.width), rubberBand(travel.y, extent.height))
        return delta
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        if (offset != Offset.Zero) {
            // Let go while stretched: spring back; the content itself does not fling.
            performFling(Velocity.Zero)
            settle(Offset(velocity.x, velocity.y))
            return
        }
        val left = velocity - performFling(velocity)
        if (left != Velocity.Zero) {
            // A fling that hits the edge carries on past it and springs back.
            settle(Offset(left.x, left.y) * 0.4f)
        }
    }

    private suspend fun settle(initialVelocity: Offset) {
        travel = Offset.Zero
        animate(
            Offset.VectorConverter,
            initialValue = offset,
            targetValue = Offset.Zero,
            initialVelocity = initialVelocity,
            animationSpec = spring(dampingRatio = 1f, stiffness = 220f),
        ) { value, _ -> offset = value }
        offset = Offset.Zero
    }

    /** How much of [delta] goes to reducing [travel] (only when it points back towards zero). */
    private fun unwind(travel: Float, delta: Float): Float = when {
        travel == 0f || sign(delta) == sign(travel) -> 0f
        abs(delta) >= abs(travel) -> -travel
        else -> delta
    }

    override val node: DelegatableNode = object : Modifier.Node(), LayoutModifierNode {
        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val placeable = measurable.measure(constraints)
            extent = Size(placeable.width.toFloat(), placeable.height.toFloat())
            return layout(placeable.width, placeable.height) {
                placeable.place(offset.x.roundToInt(), offset.y.roundToInt())
            }
        }
    }
}
