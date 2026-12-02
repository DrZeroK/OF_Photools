package com.zerok.lighthub.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.max
import kotlin.math.roundToInt
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Apple dark-mode layering (HIG system colours): black canvas, grey grouped surfaces, no borders or glows.

val Accent: Color @Composable get() = MaterialTheme.colorScheme.primary
val IosGreen: Color @Composable get() =
    if (LocalDarkAppearance.current) Color(0xFF30D158) else Color(0xFF187741)
val Fill1: Color @Composable get() = MaterialTheme.colorScheme.surface
val Fill2: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainer
val Fill3: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainerHighest
val Separator: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
val SecondaryLabel: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val CardShape = RoundedCornerShape(22.dp)
val Capsule = RoundedCornerShape(50)

@Composable
fun Modifier.subtleFill(shape: Shape = CardShape, selected: Boolean = false): Modifier =
    background(if (selected) Accent else Fill2, shape)

/** Glass rim after Glisse: light catches the top edge. */
@Composable
private fun glassRim(): Brush = Brush.verticalGradient(
    if (LocalDarkAppearance.current) listOf(Color.White.copy(alpha = 0.27f), Color.White.copy(alpha = 0.08f))
    else listOf(Color.White, Color.Black.copy(alpha = 0.10f)),
)

/**
 * Liquid Glass chrome after Glisse: translucent tint, a rim lit from above, and (light mode) a soft drop.
 * Over a background picture it also frosts what is behind it (see [frosted]); there is no refraction.
 */
@Composable
fun Modifier.glass(shape: Shape = Capsule): Modifier {
    val dark = LocalDarkAppearance.current
    val overPhoto = LocalBackdrop.current != null
    val tint = when {
        dark -> Color(0x596E6E6E)
        overPhoto -> Color.White.copy(alpha = 0.55f)
        else -> Color(0xD9FFFFFF)
    }
    return (if (dark) this else shadow(6.dp, shape, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.14f)))
        .frosted(shape)
        .background(tint, shape)
        .border(1.dp, glassRim(), shape)
}

/**
 * Grouped-surface fill: opaque [Fill1] normally; translucent frosted glass with a lit rim over a background picture.
 */
@Composable
fun Modifier.glassSurface(shape: Shape = RectangleShape): Modifier =
    if (LocalBackdrop.current == null) {
        background(Fill1, shape)
    } else {
        frosted(shape)
            .background(Fill1.copy(alpha = if (LocalDarkAppearance.current) 0.5f else 0.6f), shape)
            .border(1.dp, glassRim(), shape)
    }

/**
 * Draws this node's own patch of the frosted background picture, lined up with the picture on screen,
 * so the surface looks like blurred glass. The blur was done once in [Wallpaper]; each frame only
 * draws a bitmap, which keeps the map's per-frame budget intact.
 */
@Composable
fun Modifier.frosted(shape: Shape): Modifier {
    val backdrop = LocalBackdrop.current ?: return this
    var position by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { position = it.positionOnScreen() }.drawWithCache {
        val clip = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        val image = backdrop.frosted
        onDrawBehind {
            val screen = backdrop.size
            if (screen.width == 0) return@onDrawBehind
            // Same centre-crop as the full-screen photo, in this node's coordinates.
            val scale = max(screen.width.toFloat() / image.width, screen.height.toFloat() / image.height)
            val drawn = IntSize((image.width * scale).roundToInt(), (image.height * scale).roundToInt())
            val topLeft = backdrop.origin + Offset((screen.width - drawn.width) / 2f, (screen.height - drawn.height) / 2f) - position
            clipPath(clip) {
                drawImage(image, dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()), dstSize = drawn, filterQuality = FilterQuality.Low)
            }
        }
    }
}

/** Clickable with iOS-style press feedback (soft dim + spring shrink) instead of a ripple. */
@Composable
fun Modifier.pressable(enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val dim by animateFloatAsState(if (pressed) 0.7f else 1f, tween(if (pressed) 90 else 220), label = "pressDim")
    val scale by animateFloatAsState(
        if (pressed) 0.97f else 1f,
        spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "pressScale",
    )
    return graphicsLayer {
        alpha = dim
        scaleX = scale
        scaleY = scale
    }.clickable(source, indication = null, enabled = enabled, role = role, onClick = onClick)
}

@Composable
fun AppBackground(content: @Composable () -> Unit) {
    val backdrop = LocalBackdrop.current
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (backdrop != null) {
            Image(
                backdrop.photo,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().onGloballyPositioned {
                    backdrop.origin = it.positionOnScreen()
                    backdrop.size = it.size
                },
            )
            // Keeps headings that sit straight on the picture readable.
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.35f)))
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
    }
}

@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: Shape = CardShape,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .then(if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier)
            .clip(shape)
            .glassSurface(shape)
            .padding(contentPadding),
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

/** Preset / option button: grey capsule, accent fill when selected. */
@Composable
fun ChoiceChip(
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
            .clip(Capsule)
            .background(if (selected) Accent else Fill2)
            .heightIn(min = 34.dp)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/** Liquid Glass segmented control: grey capsule track, glass capsule thumb that slides. */
@Composable
fun SegmentedControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val outer = Capsule
    val inner = Capsule
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(34.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(outer)
            .background(Fill2)
            .padding(2.dp),
    ) {
        val itemWidth = maxWidth / options.size.coerceAtLeast(1)
        val x by animateDpAsState(
            itemWidth * selected.coerceIn(0, options.lastIndex.coerceAtLeast(0)),
            spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium),
            label = "segment",
        )
        if (selected in options.indices) {
            Box(
                Modifier.offset(x = x).width(itemWidth).fillMaxHeight().glass(inner),
            )
        }
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { index, label ->
                val active = index == selected
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .clickable(
                            remember { MutableInteractionSource() },
                            indication = null,
                            enabled = enabled,
                            role = Role.Tab,
                        ) { onSelect(index) }
                        .semantics { this.selected = active },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Navigation-bar button: an icon on a glass disc (Liquid Glass toolbar), [size] is the touch target. */
@Composable
fun NavIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    enabled: Boolean = true,
    tint: Color = Accent,
    glass: Boolean = true,
) {
    Box(
        modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.35f)
            .pressable(enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (glass) Box(Modifier.size(size - 8.dp).glass(CircleShape))
        Icon(icon, contentDescription, Modifier.size(22.dp), tint = tint)
    }
}

/** Brightness bar with a live percentage. Commits on release. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LevelBar(percent: Int, active: Boolean, enabled: Boolean, onCommit: (Int) -> Unit, modifier: Modifier = Modifier) {
    var local by remember(percent) { mutableFloatStateOf(percent.toFloat()) }
    val track = MaterialTheme.colorScheme.surfaceContainerLow
    val fill = if (active) Accent.copy(alpha = 0.20f).compositeOver(track) else Separator
    Slider(
        value = local,
        onValueChange = { local = it },
        onValueChangeFinished = { onCommit(local.roundToInt()) },
        valueRange = 0f..100f,
        enabled = enabled,
        modifier = modifier,
        thumb = { Box(Modifier.size(1.dp, 32.dp)) },
        track = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .clip(Capsule)
                    .background(track)
                    .drawBehind { drawRect(fill, size = size.copy(width = size.width * local / 100f)) },
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    "${local.roundToInt()}%",
                    Modifier.padding(start = 12.dp),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else SecondaryLabel,
                )
            }
        },
    )
}

/** Read-only brightness ring for the grid layout. */
@Composable
fun LevelRing(percent: Int, active: Boolean, modifier: Modifier = Modifier) {
    val track = Fill2
    val progress = if (active) Accent else Fill3
    Box(modifier.size(54.dp), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize().padding(3.dp)) {
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawArc(track, 0f, 360f, false, style = stroke)
            drawArc(progress, -90f, 3.6f * percent.coerceIn(0, 100), false, style = stroke)
        }
        Text(
            "$percent%",
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = if (active) MaterialTheme.colorScheme.onSurface else SecondaryLabel,
        )
    }
}

private val TrackShape = Capsule
private val TrackHeight = 30.dp

/** Default scale for amount sliders (brightness, speed…): dark on the left, bright on the right. */
private val DarkToBright = Brush.horizontalGradient(listOf(Color(0xFF26262A), Color.White))

/**
 * Thick bar track (amaran style) painted with [brush], or [DarkToBright] when null.
 * Outside [start]..[end] is dimmed, which a range slider uses to show its span.
 */
@Composable
fun BarTrack(brush: Brush?, start: Float, end: Float, enabled: Boolean) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(TrackHeight)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(TrackShape)
            .background(brush ?: DarkToBright)
            .drawBehind {
                val dim = Color.Black.copy(alpha = 0.6f)
                if (start > 0f) drawRect(dim, size = size.copy(width = size.width * start))
                if (end < 1f) {
                    drawRect(dim, topLeft = Offset(size.width * end, 0f), size = size.copy(width = size.width * (1f - end)))
                }
            },
    )
}

/** Slim white handle with a faint dark edge so it stays visible on the bright end of a scale. */
@Composable
fun BarThumb(enabled: Boolean) {
    Box(
        Modifier
            .width(6.dp)
            .height(TrackHeight + 8.dp)
            .shadow(if (enabled) 3.dp else 0.dp, CircleShape)
            .background(if (enabled) Color.White else Color.Gray, CircleShape)
            .border(1.dp, Color.Black.copy(alpha = 0.3f), CircleShape),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    steps: Int = 0,
    brush: Brush? = null,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    Slider(
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        steps = steps,
        enabled = enabled,
        modifier = modifier,
        thumb = { BarThumb(enabled) },
        track = { BarTrack(brush, 0f, 1f, enabled) },
    )
}

/** iOS 26 / Glisse switch: 64×28 capsule track, 38×24 white capsule knob. */
@Composable
fun IosSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    // 开关「开」用主题强调色（元火红），与分段控件 / 按钮的选中态保持同一个视觉语言；
    // 系统绿只在状态指示（如「已连接」）里用，避免和可操作控件的强调色混淆。
    val track by animateColorAsState(if (checked) Accent else Fill3, tween(250), label = "switchTrack")
    val knob by animateDpAsState(
        if (checked) 24.dp else 2.dp,
        spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium),
        label = "switchKnob",
    )
    Box(
        modifier
            .size(64.dp, 28.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onValueChange = onCheckedChange,
            )
            .background(track, CircleShape),
    ) {
        Box(
            Modifier
                .offset(x = knob, y = 2.dp)
                .size(38.dp, 24.dp)
                .shadow(2.dp, Capsule)
                .background(Color.White, Capsule),
        )
    }
}

/** Filled (accent) or grey large capsule button, 50dp tall. */
@Composable
fun IosButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    secondary: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .heightIn(min = 50.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .pressable(enabled, onClick = onClick)
            .clip(Capsule)
            .background(if (secondary) Fill2 else Accent)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (secondary) Accent else MaterialTheme.colorScheme.onPrimary) {
            ProvideTextStyle(MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)) { content() }
        }
    }
}

@Composable
fun IosSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) = IosButton(onClick, modifier, enabled, secondary = true, content = content)

/** Grouped-form text field: caption above, filled grey box, no outline. */
@Composable
fun IosTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    singleLine: Boolean = true,
    isError: Boolean = false,
) {
    val shape = if (singleLine) Capsule else RoundedCornerShape(18.dp)
    Column(modifier) {
        if (label != null) {
            Box(Modifier.padding(start = 4.dp, bottom = 6.dp)) {
                CompositionLocalProvider(LocalContentColor provides if (isError) MaterialTheme.colorScheme.error else SecondaryLabel) {
                    ProvideTextStyle(MaterialTheme.typography.labelMedium, label)
                }
            }
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Fill1)
                .then(if (isError) Modifier.border(1.dp, MaterialTheme.colorScheme.error, shape) else Modifier)
                .padding(horizontal = 14.dp, vertical = 13.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun transparentTopBarColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = Color.Transparent,
    scrolledContainerColor = Color.Transparent,
    navigationIconContentColor = Accent,
    actionIconContentColor = Accent,
)
