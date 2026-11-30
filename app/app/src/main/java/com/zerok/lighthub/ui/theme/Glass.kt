package com.zerok.lighthub.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Glass without backdrop blur or refraction: translucent fill + specular rim, drawn with static brushes (cheap).

val Ember = Color(0xFFFF5233)
val EmberDeep = Color(0xFFE0301E)
val GlassShape = RoundedCornerShape(24.dp)

private val GlassFill = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.045f)))
private val GlassRim = Brush.linearGradient(
    listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.16f)),
)
private val SelectedFill = Brush.verticalGradient(listOf(Ember.copy(alpha = 0.95f), EmberDeep.copy(alpha = 0.9f)))
private val SelectedRim = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.08f)))
private val ThumbRim = Brush.verticalGradient(listOf(Color.White, Color(0xFFD9D9DE)))

/** Translucent glass fill with a light rim; [selected] switches to the ember accent. */
fun Modifier.glass(shape: Shape = GlassShape, selected: Boolean = false): Modifier =
    background(if (selected) SelectedFill else GlassFill, shape)
        .border(1.dp, if (selected) SelectedRim else GlassRim, shape)

/** Clickable with an iOS-like squish instead of a ripple. */
@Composable
fun Modifier.pressable(enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.96f else 1f,
        spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(source, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/** App-wide backdrop: near-black with soft ember and blue glows, cached per size. */
@Composable
fun GlassBackground(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().drawWithCache {
            val w = size.width
            val h = size.height
            // Radius from the short side so tablets/landscape don't wash the whole screen in colour.
            val r = minOf(w, h)
            val ember = Brush.radialGradient(
                listOf(Ember.copy(alpha = 0.22f), Color.Transparent),
                center = Offset(0f, 0f),
                radius = r * 0.85f,
            )
            val amber = Brush.radialGradient(
                listOf(Color(0xFFFF9F43).copy(alpha = 0.07f), Color.Transparent),
                center = Offset(w, h * 0.45f),
                radius = r * 0.7f,
            )
            val blue = Brush.radialGradient(
                listOf(Color(0xFF3A6BFF).copy(alpha = 0.14f), Color.Transparent),
                center = Offset(0f, h),
                radius = r * 0.9f,
            )
            onDrawBehind {
                drawRect(Color(0xFF08090C))
                drawRect(ember)
                drawRect(amber)
                drawRect(blue)
            }
        },
    ) {
        // Transparent Scaffolds inherit this instead of the default black content colour.
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    selected: Boolean = false,
    glow: Color? = null,
    shape: Shape = GlassShape,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .then(if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier)
            .clip(shape)
            .then(
                if (glow != null) {
                    Modifier.drawBehind {
                        drawRect(
                            Brush.radialGradient(
                                listOf(glow.copy(alpha = 0.32f), Color.Transparent),
                                center = Offset.Zero,
                                radius = size.maxDimension,
                            ),
                        )
                    }
                } else Modifier,
            )
            .glass(shape)
            .then(if (selected) Modifier.border(1.5.dp, Ember, shape) else Modifier)
            .padding(contentPadding),
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

@Composable
fun GlassChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .pressable(enabled) { onClick() }
            .semantics { this.selected = selected }
            .clip(CircleShape)
            .glass(CircleShape, selected)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/** iOS-style segmented control with a sliding glass pill. */
@Composable
fun GlassSegmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, GlassRim, CircleShape)
            .padding(3.dp),
    ) {
        val itemWidth = maxWidth / options.size.coerceAtLeast(1)
        val x by animateDpAsState(
            itemWidth * selected.coerceIn(0, options.lastIndex.coerceAtLeast(0)),
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
            label = "segment",
        )
        if (selected in options.indices) {
            Box(
                Modifier.offset(x = x).width(itemWidth).fillMaxHeight()
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.18f))
                    .border(1.dp, SelectedRim, CircleShape),
            )
        }
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { index, label ->
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .clip(CircleShape)
                        .clickable(enabled = enabled, role = Role.Tab) { onSelect(index) }
                        .semantics { this.selected = index == selected },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (index == selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.4f)
            .pressable(enabled, onClick = onClick)
            .clip(CircleShape)
            .glass(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, Modifier.size(size * 0.48f), tint = Color.White)
    }
}

/** Thick capsule slider track: [brush] paints the whole track, otherwise an ember fill up to [end]. */
@Composable
fun GlassTrack(brush: Brush?, start: Float, end: Float, enabled: Boolean) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(10.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(brush ?: Brush.linearGradient(listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.12f))))
            .then(
                if (brush == null) {
                    Modifier.drawBehind {
                        drawRect(
                            Brush.horizontalGradient(listOf(EmberDeep, Ember)),
                            topLeft = Offset(size.width * start, 0f),
                            size = size.copy(width = size.width * (end - start).coerceAtLeast(0f)),
                        )
                    }
                } else Modifier,
            )
            .border(0.5.dp, Color.White.copy(alpha = 0.12f), CircleShape),
    )
}

@Composable
fun GlassThumb(color: Color, enabled: Boolean) {
    Box(
        Modifier
            .size(26.dp)
            .shadow(if (enabled) 6.dp else 0.dp, CircleShape)
            .background(color, CircleShape)
            .border(3.dp, if (enabled) ThumbRim else Brush.linearGradient(listOf(Color.Gray, Color.Gray)), CircleShape),
    )
}

/** Material slider with the glass capsule track and white thumb. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    steps: Int = 0,
    brush: Brush? = null,
    thumbColor: Color = Color.White,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    Slider(
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        steps = steps,
        enabled = enabled,
        modifier = modifier,
        thumb = { GlassThumb(thumbColor, enabled) },
        track = { GlassTrack(brush, 0f, fraction, enabled) },
    )
}

/** Floating capsule tab bar. Opaque enough to read over scrolling content without a blur pass. */
@Composable
fun GlassTabBar(
    items: List<Pair<ImageVector, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val itemWidth = 92.dp
    val x by animateDpAsState(
        itemWidth * selected,
        spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow),
        label = "tab",
    )
    Box(
        modifier
            .shadow(24.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(CircleShape)
            .background(Color(0xE6141519))
            .glass(CircleShape)
            .padding(4.dp),
    ) {
        Box(
            Modifier.offset(x = x).width(itemWidth).height(56.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
                .border(1.dp, SelectedRim, CircleShape),
        )
        Row {
            items.forEachIndexed { index, (icon, label) ->
                val active = index == selected
                val tint = if (active) Ember else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    Modifier.width(itemWidth).height(56.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Tab) { onSelect(index) }
                        .semantics { this.selected = active },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(icon, null, Modifier.size(22.dp), tint = tint)
                    Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun glassTopBarColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = Color.Transparent,
    scrolledContainerColor = Color.Transparent,
)
