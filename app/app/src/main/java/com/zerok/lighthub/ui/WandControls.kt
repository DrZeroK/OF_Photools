package com.zerok.lighthub.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.driver.nanlink.NanlinkEffect
import com.zerok.lighthub.driver.nanlink.NanlinkMeshDriver
import com.zerok.lighthub.driver.nanlink.WandEffectSettings
import com.zerok.lighthub.ui.theme.GlassCard
import com.zerok.lighthub.ui.theme.GlassChip
import com.zerok.lighthub.ui.theme.GlassSegmented
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val dimTrack = listOf(Color(0xFF161616), Color(0xFFC4CCDB))
private val temperatureTrack = listOf(
    Color(0xFFF2A53B), Color(0xFFF2BB56), Color(0xFFF3CE7D), Color(0xFFF6DA9B),
    Color(0xFFF3E1B9), Color(0xFFF1EAD0), Color(0xFFF2EEE3), Color(0xFFF1F0EE),
    Color(0xFFF2F0F3), Color(0xFFEFF0F4), Color(0xFFECEDF2),
)
private val tintTrack = listOf(Color(0xFFF36B76), Color(0xFFE4F1FC), Color(0xFF63E182))
private val hueTrack = (0..6).map { Color.hsv((it % 6) * 60f, 0.6f, 1f) }
private val saturationTrack = listOf(Color(0xFF1C1F28), Color(0xFFCECFD1))

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WandControls(driver: NanlinkMeshDriver, online: Boolean, run: (suspend () -> Unit) -> Unit) {
    val state by driver.state.collectAsState()
    val tint by driver.tint.collectAsState()
    val effect by driver.effect.collectAsState()
    var pane by remember { mutableStateOf(state.mode ?: LightMode.CCT) }
    var fade by remember { mutableStateOf(true) }
    val effectSettings = remember {
        mutableStateMapOf<NanlinkEffect, WandEffectSettings>()
    }
    LaunchedEffect(state.mode) { state.mode?.let { pane = it } }

    val on = state.power == PowerState.ON
    GlassCard(
        glow = if (on) lightColor(state) else null,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("灯光输出", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            GlassChip(
                selected = fade,
                enabled = online,
                onClick = { fade = !fade },
                label = if (fade) "渐变 2 秒" else "即时",
                modifier = Modifier.padding(end = 10.dp),
            )
            Switch(
                checked = on,
                enabled = online,
                modifier = Modifier.semantics { contentDescription = "灯光输出" },
                onCheckedChange = { checked ->
                    run { if (fade) driver.fadePower(checked) else driver.setPower(checked) }
                },
            )
        }

        WandSlider("亮度", (state.brightness ?: 0) / 10, 0..100, 1, "%", online, dimTrack) {
            run { driver.setBrightness(it * 10) }
        }
    }

    val panes = listOf(LightMode.CCT to "色温", LightMode.HSI to "彩色", LightMode.EFFECTS to "特效")
    GlassSegmented(panes.map { it.second }, panes.indexOfFirst { it.first == pane }, { pane = panes[it].first })

    GlassCard(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    when (pane) {
        LightMode.CCT -> {
            WandSlider("色温", state.kelvin ?: 5600, 2700..7500, 100, "K", online, temperatureTrack) {
                run { driver.setCct(it) }
            }
            WandSlider("红绿平衡", tint, -150..150, 1, "", online, tintTrack) {
                run { driver.setTint(it) }
            }
        }
        LightMode.HSI -> WandColorControls(
            state.hue ?: 0, state.saturation ?: 100, online, driver.device.id, driver.wandChannel,
        ) { hue, saturation ->
            run { driver.setHsi(hue, saturation) }
        }
        LightMode.EFFECTS -> {
            val active = effect ?: NanlinkEffect.HUE_LOOP
            val settings = effectSettings[active] ?: WandEffectSettings.defaults(active)
            WandEffectGrid(
                selected = if (state.mode == LightMode.EFFECTS) active else null,
                enabled = online,
                onSelect = { item ->
                    val next = effectSettings[item] ?: WandEffectSettings.defaults(item)
                    effectSettings[item] = next
                    run { driver.setWandEffect(item, next) }
                },
            )
            WandEffectSettingsPanel(
                effect = active,
                settings = settings,
                enabled = online,
                onApply = { updated ->
                    effectSettings[active] = updated
                    run { driver.setWandEffect(active, updated) }
                },
            )
        }
    }
    }
}

@Composable
private fun WandSlider(
    title: String,
    value: Int,
    range: IntRange,
    step: Int,
    unit: String,
    enabled: Boolean,
    trackColors: List<Color>,
    onCommit: (Int) -> Unit,
) {
    SliderRow(
        title = title,
        valueText = "$value$unit",
        value = value.toFloat(),
        range = range.first.toFloat()..range.last.toFloat(),
        enabled = enabled,
        adjustment = step.toFloat(),
        trackColors = trackColors,
        onCommit = { value ->
            val snapped = range.first + ((value - range.first) / step).roundToInt() * step
            onCommit(snapped.coerceIn(range))
        },
    )
}

@Composable
private fun WandColorControls(
    hue: Int,
    saturation: Int,
    online: Boolean,
    deviceId: String,
    channel: Int?,
    apply: (Int, Int) -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("wand_color_presets", Context.MODE_PRIVATE) }
    val defaults = remember { listOf(0, 60, 120, 180, 240, 300).map { WandPresetColor(it, 100) } }
    var presets by remember(prefs, deviceId) {
        mutableStateOf(defaults.mapIndexed { index, fallback ->
            WandPresetColor.unpack(prefs.getInt("$deviceId:$index", -1)) ?: fallback
        })
    }
    val current = WandPresetColor(hue, saturation)
    var wheel by remember { mutableStateOf(true) }
    var picking by remember { mutableStateOf(false) }
    var pending by remember(deviceId) { mutableStateOf<WandPresetColor?>(null) }
    val saving = pending != null
    BackHandler(enabled = saving) { pending = null }

    if (picking) {
        WandColorPicker(channel, online, onDismiss = { picking = false }) { h, s -> apply(h, s) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        GlassSegmented(listOf("色轮", "数值"), if (wheel) 0 else 1, { wheel = it == 0 }, Modifier.weight(1f))
        TextButton(enabled = !saving, onClick = { picking = true }) { Text("拍照取色") }
    }
    WandPresetPalette(current, pending, presets, online, onAdd = {
        pending = if (saving) null else current
    }, onPick = { index ->
        val color = pending
        if (color != null) {
            prefs.edit().putInt("$deviceId:$index", color.packed).apply()
            presets = presets.toMutableList().apply { this[index] = color }
            pending = null
        } else {
            val preset = presets[index]
            apply(preset.hue, preset.saturation)
        }
    })
    if (wheel) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ColorWheel(hue, saturation, online && !saving, apply)
        }
    } else {
        WandSlider("色相", hue, 0..359, 1, "°", online && !saving, hueTrack) { apply(it, saturation) }
        WandSlider("饱和度", saturation, 0..100, 1, "%", online && !saving, saturationTrack) { apply(hue, it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WandPresetPalette(
    current: WandPresetColor,
    pending: WandPresetColor?,
    presets: List<WandPresetColor>,
    online: Boolean,
    onAdd: () -> Unit,
    onPick: (Int) -> Unit,
) {
    val saving = pending != null
    val preview = pending ?: current
    val angle = if (saving) {
        val transition = rememberInfiniteTransition(label = "色块抖动")
        transition.animateFloat(
            initialValue = -6f,
            targetValue = 6f,
            animationSpec = infiniteRepeatable(tween(155, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "色块角度",
        )
    } else null

    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(32.dp).background(preview.asColor(), RoundedCornerShape(10.dp)))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text("当前颜色", style = MaterialTheme.typography.labelMedium)
                    Text("H ${preview.hue}° · S ${preview.saturation}%", style = MaterialTheme.typography.bodyMedium)
                }
                if (saving) {
                    TextButton(onClick = onAdd) { Text("取消") }
                } else {
                    IconButton(onClick = onAdd) {
                        Icon(Icons.Default.Add, contentDescription = "添加到颜色预设")
                    }
                }
            }
            if (saving) {
                Text(
                    "点击保存颜色",
                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                presets.forEachIndexed { index, preset ->
                    val active = !saving && preset == current
                    val description = "预设 ${index + 1}，H ${preset.hue}°，S ${preset.saturation}%"
                    Box(
                        Modifier.size(48.dp).clip(CircleShape)
                            .clickable(
                                enabled = online || saving,
                                role = Role.Button,
                                onClickLabel = if (saving) "保存颜色到预设 ${index + 1}" else "应用预设 ${index + 1}",
                                onClick = { onPick(index) },
                            )
                            .semantics {
                                contentDescription = description
                                selected = active
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        val outline = when {
                            saving || active -> MaterialTheme.colorScheme.primary
                            else -> Color.Transparent
                        }
                        val shape = RoundedCornerShape(8.dp)
                        Box(
                            Modifier.size(30.dp)
                                .graphicsLayer {
                                    val degrees = angle?.value ?: 0f
                                    rotationZ = if (index % 2 == 0) degrees else -degrees
                                }
                                .background(preset.asColor(), shape).border(2.dp, outline, shape),
                        )
                    }
                }
            }
        }
    }
}

internal data class WandPresetColor(val hue: Int, val saturation: Int) {
    val packed get() = hue * 101 + saturation

    companion object {
        fun unpack(packed: Int): WandPresetColor? =
            packed.takeIf { it in 0 until 360 * 101 }?.let { WandPresetColor(it / 101, it % 101) }
    }
}

private fun WandPresetColor.asColor() = Color.hsv(hue.toFloat(), saturation / 100f, 1f)

@Composable
private fun ColorWheel(hue: Int, saturation: Int, enabled: Boolean, onPick: (Int, Int) -> Unit) {
    val pick by rememberUpdatedState(onPick)
    var draggingColor by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    Canvas(
        Modifier.size(216.dp)
            .semantics { contentDescription = "色轮。也可在数值页调色相和饱和度" }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = minOf(size.width, size.height) / 2f
                    fun colorAt(position: Offset): Pair<Int, Int> {
                        val delta = position - center
                        val angle = (atan2(delta.y, delta.x) * 180 / PI).roundToInt().mod(360)
                        val saturation = (hypot(delta.x, delta.y) * 100 / radius).roundToInt().coerceIn(0, 100)
                        return angle to saturation
                    }
                    if ((down.position - center).getDistance() > radius) return@awaitEachGesture
                    down.consume()
                    draggingColor = colorAt(down.position)
                    try {
                        do {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            draggingColor = colorAt(change.position)
                            change.consume()
                            if (!change.pressed) {
                                draggingColor?.let { (h, s) -> pick(h, s) }
                                break
                            }
                        } while (true)
                    } finally {
                        draggingColor = null
                    }
                }
            },
    ) {
        val radius = size.minDimension / 2
        drawCircle(Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)), radius)
        drawCircle(Brush.radialGradient(listOf(Color.White, Color.Transparent), center, radius), radius)
        val (h, s) = draggingColor ?: (hue to saturation)
        val theta = h * PI / 180
        val distance = (radius - 8.dp.toPx()) * s / 100
        val target = center + Offset(cos(theta).toFloat() * distance, sin(theta).toFloat() * distance)
        drawCircle(Color.Black, 7.dp.toPx(), target, style = Stroke(4.dp.toPx()))
        drawCircle(Color.White, 7.dp.toPx(), target, style = Stroke(2.dp.toPx()))
    }
}
