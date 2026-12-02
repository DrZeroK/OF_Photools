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
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.util.lerp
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
import androidx.compose.runtime.staticCompositionLocalOf
import android.os.Build
import androidx.compose.foundation.shape.CornerBasedShape
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.shadow.Shadow
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import androidx.compose.runtime.State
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.ImageBitmap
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
internal fun glassRim(): Brush = Brush.verticalGradient(
    if (LocalDarkAppearance.current) listOf(Color.White.copy(alpha = 0.27f), Color.White.copy(alpha = 0.08f))
    else listOf(Color.White, Color.Black.copy(alpha = 0.10f)),
)

/** The wallpaper layer that Liquid Glass refracts; null where glass has nothing to sample (no picture, the map). */
val LocalGlassLayer = staticCompositionLocalOf<LayerBackdrop?> { null }

/**
 * iOS 26 / Glisse Liquid Glass (Android 12+ with a background picture): the picture behind, blurred
 * per the 透明 … 着色 setting, saturated (vibrancy), bent at the rim by a lens (Android 13+), lit along
 * the edge, with [surface] laid over it. Null when there is nothing to sample, so callers fall back.
 */
@Composable
private fun Modifier.liquid(shape: Shape, surface: Color, depth: Dp, shadow: Boolean): Modifier? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || LocalBackdrop.current == null) return null
    val layer = LocalGlassLayer.current ?: return null
    // Glisse blur: clear 0.5px, default 3px, regular 16px.
    val blurDp = glassCurve(0.5f, 3f, 16f, GlassStyle.tint)
    return drawBackdrop(
        layer,
        shape = { shape },
        effects = {
            vibrancy()
            blur(blurDp.dp.toPx())
            if (shape is CornerBasedShape) {
                val radius = shape.topStart.toPx(size, this).coerceAtMost(size.minDimension / 2f)
                val height = minOf(radius, depth.toPx())
                lens(height, minOf(height * 2f, size.minDimension), chromaticAberration = true)
            }
        },
        shadow = if (shadow) ({ Shadow(radius = 12.dp, color = Color.Black.copy(alpha = 0.08f)) }) else null,
        onDrawSurface = { if (surface.alpha > 0f) drawRect(surface) },
    )
}

/**
 * Liquid Glass chrome after Glisse (bars, buttons, toolbars): clear refracting glass over the picture;
 * without a picture, Glisse's field glass with a lit rim.
 */
@Composable
fun Modifier.glass(shape: Shape = Capsule): Modifier {
    val dark = LocalDarkAppearance.current
    val t = GlassStyle.tint
    val surface = if (dark) Color(0xFF121212).copy(alpha = glassCurve(0.12f, 0.38f, 0.65f, t))
        else Color.White.copy(alpha = glassCurve(0.14f, 0.42f, 0.7f, t))
    liquid(shape, surface, 16.dp, shadow = true)?.let { return it }
    val overPhoto = LocalBackdrop.current != null
    val dropped = if (dark) this else shadow(6.dp, shape, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.14f))
    val tint = when {
        dark && overPhoto -> Color(0xFF6E6E6E).copy(alpha = lerp(0.35f, 0.65f, t))
        dark -> Color(0x596E6E6E)
        overPhoto -> Color.White.copy(alpha = lerp(0.45f, 0.85f, t))
        else -> Color(0xD9FFFFFF)
    }
    return dropped
        .frosted(shape)
        .background(tint, shape)
        .border(1.dp, glassRim(), shape)
}

/** [clear] at 透明 (t = 0), [regular] in the middle, [tinted] at 着色 (t = 1). */
private fun glassCurve(clear: Float, regular: Float, tinted: Float, t: Float) =
    if (t < 0.5f) lerp(clear, regular, t * 2f) else lerp(regular, tinted, t * 2f - 1f)

/**
 * Grouped-surface fill: opaque [Fill1] normally; Liquid Glass over a background picture, a little
 * thicker than chrome so text on cards stays readable.
 */
@Composable
fun Modifier.glassSurface(shape: Shape = RectangleShape): Modifier {
    if (LocalBackdrop.current == null) return background(Fill1, shape)
    val t = GlassStyle.tint
    // Cached frosted backdrop instead of a live lens: pages hold many cards, and the Kyant lens
    // on each one made push/pop transitions stutter. iOS also uses a cached blur for large materials.
    return frosted(shape)
        .background(Fill1.copy(alpha = glassCurve(0.32f, 0.55f, 0.82f, t)), shape)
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
        onDrawBehind {
            clipPath(clip) {
                drawBackdrop(backdrop.frosted, backdrop, position)
                // Clear glass lets some of the sharp picture through, as macOS's Clear setting does.
                val sharp = (0.5f - GlassStyle.tint) * 0.5f
                if (sharp > 0f) drawBackdrop(backdrop.photo, backdrop, position, sharp)
            }
        }
    }
}

/**
 * Whole-page fill for a page that slides: the page colour plus the background picture (scrimmed like
 * [AppBackground]), held still on screen so a pushed page looks like it moves over the same wallpaper.
 */
@Composable
fun Modifier.pageFill(): Modifier {
    val color = MaterialTheme.colorScheme.background
    val backdrop = LocalBackdrop.current ?: return background(color)
    var position by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { position = it.positionOnScreen() }.drawBehind {
        drawRect(color)
        drawBackdrop(backdrop.photo, backdrop, position)
        drawRect(color.copy(alpha = BackdropScrim))
    }
}

/** Draws [image] with the full-screen background's centre-crop, in the coordinates of a node at [position]. */
private fun DrawScope.drawBackdrop(image: ImageBitmap, backdrop: Backdrop, position: Offset, alpha: Float = 1f) {
    val screen = backdrop.size
    if (screen.width == 0) return
    val scale = max(screen.width.toFloat() / image.width, screen.height.toFloat() / image.height)
    val drawn = IntSize((image.width * scale).roundToInt(), (image.height * scale).roundToInt())
    val topLeft = backdrop.origin + Offset((screen.width - drawn.width) / 2f, (screen.height - drawn.height) / 2f) - position
    drawImage(
        image,
        dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
        dstSize = drawn,
        alpha = alpha,
        filterQuality = FilterQuality.Low,
    )
}

/** Glisse menu card: 20dp corners, Glisse's --lg-surface (translucent near-white / near-black). */
val MenuShape = RoundedCornerShape(20.dp)
val MenuContainer: Color @Composable get() =
    if (LocalDarkAppearance.current) Color(0xDB1C1C1F) else Color(0xDBFAFAFC)

/**
 * The thumb of switches and sliders (iOS 26, after Kyant0/AndroidLiquidGlass's catalog): a white capsule
 * at rest; while held it swells and turns into a clear lens that magnifies the [track] under it (and the
 * wallpaper, when there is one). [lift] runs 0 (rest) … 1 (held).
 */
@Composable
private fun LiquidThumb(track: LayerBackdrop, lift: State<Float>, width: Dp, height: Dp, enabled: Boolean = true) {
    val wallpaper = LocalGlassLayer.current
    val source = if (wallpaper != null) rememberCombinedBackdrop(wallpaper, track) else track
    val rest = if (enabled) Color.White else Color(0xFFE5E5EA)
    Box(
        Modifier
            .size(width, height)
            .drawBackdrop(
                source,
                shape = { Capsule },
                effects = {
                    val p = lift.value
                    blur(8.dp.toPx() * (1f - p))
                    lens(minOf(10.dp.toPx(), size.minDimension / 2f) * p, 14.dp.toPx() * p, chromaticAberration = true)
                },
                highlight = {
                    Highlight.Ambient.copy(
                        width = Highlight.Ambient.width / 1.5f,
                        blurRadius = Highlight.Ambient.blurRadius / 1.5f,
                        alpha = lift.value,
                    )
                },
                shadow = { Shadow(radius = 4.dp, color = Color.Black.copy(alpha = 0.12f)) },
                innerShadow = { InnerShadow(radius = 4.dp * lift.value, alpha = lift.value) },
                layerBlock = {
                    val scale = lerp(1f, 1.5f, lift.value)
                    scaleX = scale
                    scaleY = scale
                },
                onDrawSurface = { drawRect(rest.copy(alpha = 1f - lift.value)) },
            ),
    )
}

/** Held (pressed or dragged), animated as 0 … 1 with a soft overshoot. */
@Composable
private fun liftState(source: MutableInteractionSource): State<Float> {
    val pressed by source.collectIsPressedAsState()
    val dragged by source.collectIsDraggedAsState()
    return animateFloatAsState(
        if (pressed || dragged) 1f else 0f,
        spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
        label = "lift",
    )
}

@Composable
private fun liftOf(source: MutableInteractionSource): Float = liftState(source).value

/**
 * Glisse / iOS 26 slider: a 6dp rail, accent fill and a capsule thumb that lifts into glass while dragged.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val lift = liftState(source)
    val trackLayer = rememberLayerBackdrop()
    // iOS 26 track: light 0x787878 @0.2, dark 0x787880 @0.36.
    val rail = if (LocalDarkAppearance.current) Color(0x5C787880) else Color(0x33787878)
    val fill = Accent
    Slider(
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = onValueChange,
        modifier = modifier.alpha(if (enabled) 1f else 0.35f),
        enabled = enabled,
        valueRange = valueRange,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = source,
        thumb = { LiquidThumb(trackLayer, lift, 40.dp, 24.dp, enabled) },
        track = { state ->
            val span = state.valueRange.endInclusive - state.valueRange.start
            val fraction = if (span == 0f) 0f else (state.value - state.valueRange.start) / span
            BoxWithConstraints(Modifier.fillMaxWidth().height(6.dp).layerBackdrop(trackLayer).clip(Capsule).background(rail)) {
                // The thumb's centre travels 20dp in from each end, so the fill follows it (Glisse's formula).
                Box(Modifier.width(20.dp + (maxWidth - 40.dp) * fraction).fillMaxHeight().background(fill))
            }
        },
    )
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

/** Keeps headings that sit straight on the picture readable. */
internal const val BackdropScrim = 0.28f

@Composable
fun AppBackground(content: @Composable () -> Unit) {
    val backdrop = LocalBackdrop.current
    val layer = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (backdrop != null) {
            Image(
                backdrop.photo,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().layerBackdrop(layer).onGloballyPositioned {
                    backdrop.origin = it.positionOnScreen()
                    backdrop.size = it.size
                },
            )
            // Outside the glass layer, so glass shows the picture's true colours rather than a greyed copy.
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = BackdropScrim)))
        }
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onBackground,
            LocalGlassLayer provides layer.takeIf { backdrop != null },
            content = content,
        )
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
            .background(if (selected) Accent else WithinFill)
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
    track: Color? = null,
    /** True when the control sits straight on the wallpaper, so its track is glass (never on a card). */
    glass: Boolean = false,
) {
    val dark = LocalDarkAppearance.current
    // Glisse --lg-segment-track / --lg-segment-thumb; [track] overrides it when the control sits on glass.
    val trackColor = track ?: if (dark) Color(0x3D767680) else Color(0x1F767680)
    val onGlass = glass && LocalGlassLayer.current != null
    val thumbColor = if (dark) Color(0x4DEBEBF5) else Color.White
    // One shared source: any segment held lifts the thumb into glass, as on iOS 26.
    val source = remember { MutableInteractionSource() }
    val lift = liftOf(source)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .then(if (onGlass) Modifier.glass(Capsule) else Modifier.clip(Capsule).background(trackColor))
            .clip(Capsule)
            .padding(3.dp),
    ) {
        val itemWidth = maxWidth / options.size.coerceAtLeast(1)
        val x by animateDpAsState(
            itemWidth * selected.coerceIn(0, options.lastIndex.coerceAtLeast(0)),
            spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
            label = "segment",
        )
        if (selected in options.indices) {
            Box(
                Modifier.offset(x = x).width(itemWidth).fillMaxHeight()
                    .graphicsLayer { scaleX = 1f + 0.08f * lift; scaleY = 1f + 0.18f * lift }
                    .shadow(lerp(3f, 1f, lift).dp, Capsule, ambientColor = Color.Black.copy(alpha = 0.12f), spotColor = Color.Black.copy(alpha = 0.12f))
                    .background(thumbColor.copy(alpha = thumbColor.alpha * (1f - 0.75f * lift)), Capsule)
                    .border(1.dp, Color.White.copy(alpha = 0.6f * lift), Capsule),
            )
        }
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { index, label ->
                val active = index == selected
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .clickable(
                            source,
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
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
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
    val track = WithinFill
    val fill = if (active) Accent.copy(alpha = 0.24f) else WithinFill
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
private val TrackHeight = 32.dp

/** Default scale for amount sliders (brightness, speed…): dark on the left, bright on the right. */
private val DarkToBright = Brush.horizontalGradient(listOf(Color(0xFF26262A), Color.White))

/**
 * Thick bar track (amaran style) painted with [brush], or [DarkToBright] when null.
 * Outside [start]..[end] is dimmed, which a range slider uses to show its span.
 */
@Composable
fun BarTrack(brush: Brush?, start: Float, end: Float, enabled: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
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
    val source = remember { MutableInteractionSource() }
    val lift = liftState(source)
    val trackLayer = rememberLayerBackdrop()
    Slider(
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        steps = steps,
        enabled = enabled,
        modifier = modifier,
        interactionSource = source,
        thumb = { LiquidThumb(trackLayer, lift, 44.dp, TrackHeight - 4.dp, enabled) },
        track = { BarTrack(brush, 0f, 1f, enabled, Modifier.layerBackdrop(trackLayer)) },
    )
}

/** iOS 26 / Glisse switch: 64×28 capsule track, 40×24 thumb that turns into a lens while held. */
@Composable
fun IosSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    // 开关「开」用主题强调色（元火红），与分段控件 / 按钮的选中态保持同一个视觉语言；
    // 系统绿只在状态指示（如「已连接」）里用，避免和可操作控件的强调色混淆。
    val off = if (LocalDarkAppearance.current) Color(0x5C787880) else Color(0x33787878)
    val track by animateColorAsState(if (checked) Accent else off, tween(250), label = "switchTrack")
    val knob by animateDpAsState(
        if (checked) 22.dp else 2.dp,
        spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMediumLow),
        label = "switchKnob",
    )
    val source = remember { MutableInteractionSource() }
    val lift = liftState(source)
    val trackLayer = rememberLayerBackdrop()
    Box(
        modifier
            .size(64.dp, 28.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = source,
                indication = null,
                onValueChange = onCheckedChange,
            ),
    ) {
        Box(Modifier.matchParentSize().layerBackdrop(trackLayer).background(track, CircleShape))
        Box(Modifier.offset(x = knob, y = 2.dp)) { LiquidThumb(trackLayer, lift, 40.dp, 24.dp, enabled) }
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
    // Glisse button: filled (accent capsule, white label) or tinted glass (glass capsule, accent label).
    Row(
        modifier
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .pressable(enabled, onClick = onClick)
            .then(if (secondary) Modifier.glass(Capsule) else Modifier.clip(Capsule).background(Accent))
            .padding(horizontal = 18.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (secondary) Accent else MaterialTheme.colorScheme.onPrimary) {
            ProvideTextStyle(MaterialTheme.typography.bodyLarge.copy(fontWeight = if (secondary) FontWeight.Medium else FontWeight.SemiBold)) { content() }
        }
    }
}

/** Glisse --lg-dialog-action: the fill of a button that sits on a card or in a dialog. */
val WithinFill: Color @Composable get() = if (LocalDarkAppearance.current) Color(0x26FFFFFF) else Color(0x1A000000)

/** Glisse --lg-within: the fill of a field that sits on a card. */
private val WithinField: Color @Composable get() = if (LocalDarkAppearance.current) Color(0x17FFFFFF) else Color(0x0F000000)

/**
 * Glisse button for cards and dialogs, used in place of Material's TextButton (same call shape):
 * a grey capsule with an accent label, 40dp tall.
 */
@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .padding(horizontal = 4.dp)
            .heightIn(min = 40.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .pressable(enabled, onClick = onClick)
            .clip(Capsule)
            .background(WithinFill)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides Accent) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium)) { content() }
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
                .background(WithinField)
                .border(if (isError) 1.dp else 0.5.dp, if (isError) MaterialTheme.colorScheme.error else WithinField, shape)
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
