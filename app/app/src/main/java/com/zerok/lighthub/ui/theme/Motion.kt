package com.zerok.lighthub.ui.theme

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/**
 * UIKit-like motion. iOS animates navigation with a critically damped spring of ~0.35 s response;
 * stiffness = (2π / response)² ≈ 320, nudged up a little so it feels as quick on 120 Hz screens.
 */
const val IOS_STIFFNESS = 380f

fun <T> iosSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
    spring(dampingRatio = 1f, stiffness = IOS_STIFFNESS, visibilityThreshold = visibilityThreshold)

/** Bouncier spring for small things that should feel alive (indicators, icons, cards settling). */
fun <T> iosBouncy(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
    spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = visibilityThreshold)

/** How far the page underneath drifts while being covered, as on iOS (≈ 30 % of the width). */
private const val PARALLAX = 0.3f

/**
 * Navigation container with the iOS push / pop transition: the new page slides in over the old one
 * from the right edge, the old page drifts left and dims; popping plays it in reverse with the
 * leaving page on top. Every page gets an opaque background so pages never show through each other.
 */
@Composable
fun <S> PushHost(
    target: S,
    isForward: (from: S, to: S) -> Boolean,
    modifier: Modifier = Modifier,
    label: String = "push",
    /** False for a base page: it must not paint pageFill over the live content underneath during a pop. */
    pageBackground: (S) -> Boolean = { true },
    content: @Composable (S) -> Unit,
) {
    var last by remember { mutableStateOf(target) }
    val forward = remember(target) { isForward(last, target) }
    SideEffect { last = target }

    AnimatedContent(
        targetState = target,
        modifier = modifier,
        transitionSpec = { pushTransform(forward) },
        label = label,
    ) { state ->
        // 0 when settled, 1 at the far end of the transition (off-screen top page / fully covered page).
        val away by transition.animateFloat({ iosSpring() }, label = "pushAway") {
            if (it == EnterExitState.Visible) 0f else 1f
        }
        // The page sliding over the other one: incoming on push, outgoing on pop.
        val onTop = (transition.targetState == EnterExitState.Visible) == forward
        // Opaque only while sliding: at rest the page may be see-through (the places map lives underneath).
        val moving = transition.currentState != transition.targetState
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    if (onTop && away > 0.001f) {
                        val w = 14.dp.toPx()
                        drawRect(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.12f)),
                                startX = -w,
                                endX = 0f,
                            ),
                            topLeft = Offset(-w, 0f),
                            size = Size(w, size.height),
                        )
                    }
                }
                .then(if (moving && pageBackground(state)) Modifier.pageFill() else Modifier)
                .drawWithContent {
                    drawContent()
                    if (!onTop && away > 0.001f) drawRect(Color.Black.copy(alpha = 0.1f * away))
                },
        ) { content(state) }
    }
}

private fun <S> AnimatedContentTransitionScope<S>.pushTransform(forward: Boolean): ContentTransform {
    val slide = iosSpring(IntOffset.VisibilityThreshold)
    return if (forward) {
        slideInHorizontally(slide) { it } togetherWith
            slideOutHorizontally(slide) { -(it * PARALLAX).toInt() }
    } else {
        // Instant pop: the pushed page used to slide away, but the hardware layer culled the live page
        // underneath as fully occluded, so the motion showed only the window wallpaper. Returning at once
        // shows the real previous page without a stall.
        EnterTransition.None togetherWith ExitTransition.None
    }
}

/**
 * Switching between sibling views inside one page (the 设备 / 场景 / 快捷操作 tabs):
 * a short cross-fade with a small shift towards the tab that was picked.
 */
fun <S> siblingTransition(
    isForward: (from: S, to: S) -> Boolean,
): AnimatedContentTransitionScope<S>.() -> ContentTransform = {
    val dir = if (isForward(initialState, targetState)) 1 else -1
    val shift = iosSpring(IntOffset.VisibilityThreshold)
    (fadeIn(iosSpring()) + slideInHorizontally(shift) { dir * it / 14 }) togetherWith
        (fadeOut(iosSpring()) + slideOutHorizontally(shift) { -dir * it / 14 })
}
