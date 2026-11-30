package com.zerok.lighthub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zerok.lighthub.driver.nanlink.BadBulb
import com.zerok.lighthub.driver.nanlink.Explosion
import com.zerok.lighthub.driver.nanlink.Fire
import com.zerok.lighthub.driver.nanlink.Firework
import com.zerok.lighthub.driver.nanlink.Flash
import com.zerok.lighthub.driver.nanlink.HueLoop
import com.zerok.lighthub.driver.nanlink.NanlinkEffect
import com.zerok.lighthub.driver.nanlink.Paparazzi
import com.zerok.lighthub.driver.nanlink.Party
import com.zerok.lighthub.driver.nanlink.Police
import com.zerok.lighthub.driver.nanlink.Pulse
import com.zerok.lighthub.driver.nanlink.Storm
import com.zerok.lighthub.driver.nanlink.Tv
import com.zerok.lighthub.driver.nanlink.WandEffectSettings

private val hueBrush = Brush.horizontalGradient(
    listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red),
)
private val temperatureBrush = Brush.horizontalGradient(
    listOf(Color(0xFFF2A53B), Color(0xFFF6DA9B), Color(0xFFF1EAD0), Color(0xFFF1F0EE), Color(0xFFECEDF2)),
)
private val dimBrush = Brush.horizontalGradient(listOf(Color(0xFF161616), Color(0xFFC4CCDB)))
private val tintBrush = Brush.horizontalGradient(
    listOf(Color(0xFFF36B76), Color(0xFFE4F1FC), Color(0xFF63E182)),
)

/** Grid with 12 line-style effect icons, like the NANLINK effect picker. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WandEffectGrid(
    selected: NanlinkEffect?,
    enabled: Boolean,
    onSelect: (NanlinkEffect) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 4,
    ) {
        NanlinkEffect.entries.forEach { effect ->
            val active = selected == effect
            val shape = RoundedCornerShape(12.dp)
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(shape)
                    .background(
                        if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    )
                    .border(
                        if (active) 2.dp else 1.dp,
                        if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                        shape,
                    )
                    .clickable(enabled = enabled) { onSelect(effect) }
                    .padding(vertical = 10.dp, horizontal = 4.dp)
                    .semantics { contentDescription = effect.label },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                    WandEffectIcon(
                        effect,
                        Modifier.size(26.dp),
                    )
                }
                Text(
                    effect.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** Renders only the controls relevant to the selected effect. */
@Composable
internal fun WandEffectSettingsPanel(
    effect: NanlinkEffect,
    settings: WandEffectSettings,
    enabled: Boolean,
    onApply: (WandEffectSettings) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (settings) {
            is HueLoop -> HueLoopControls(settings, enabled, onApply)
            is Flash -> FlashControls(settings, enabled, onApply)
            is Pulse -> PulseControls(settings, enabled, onApply)
            is Storm -> StormControls(settings, enabled, onApply)
            is Police -> PoliceControls(settings, enabled, onApply)
            is Tv -> TvControls(settings, enabled, onApply)
            is Paparazzi -> PaparazziControls(settings, enabled, onApply)
            is Fire -> FireControls(settings, enabled, onApply)
            is Party -> PartyControls(settings, enabled, onApply)
            is BadBulb -> BadBulbControls(settings, enabled, onApply)
            is Firework -> FireworkControls(settings, enabled, onApply)
            is Explosion -> ExplosionControls(settings, enabled, onApply)
        }
    }
}

@Composable
private fun HueLoopControls(value: HueLoop, enabled: Boolean, apply: (WandEffectSettings) -> Unit) {
    EffectRange("色相范围", value.hues[0]..value.hues[1], 0f..360f, hueBrush, enabled) {
        apply(value.copy(hues = listOf(it.first, it.last)))
    }
    EffectSlider("饱和度", value.saturation, 0..100, "%", dimBrush, enabled) { apply(value.copy(saturation = it)) }
    EffectSlider("速度", value.seconds, 1..30, "秒", null, enabled) { apply(value.copy(seconds = it)) }
    EffectSegments("循环方向", listOf(1 to "单向循环", 2 to "双向循环", 3 to "反向循环"), value.direction, enabled) {
        apply(value.copy(direction = it))
    }
    EffectSegments(
        "附加效果",
        listOf(1 to "关闭", 2 to "闪烁", 3 to "随机闪烁", 4 to "脉冲"),
        value.addOn,
        enabled,
    ) { apply(value.copy(addOn = it)) }
}

@Composable
private fun FlashControls(value: Flash, enabled: Boolean, apply: (WandEffectSettings) -> Unit) {
    EffectSlider("时间间隔", value.intervalMs, 100..5000, "毫秒", null, enabled) { apply(value.copy(intervalMs = it)) }
    EffectSlider("亮暗比例", value.ratio, 0..100, "%", dimBrush, enabled) { apply(value.copy(ratio = it)) }
    EffectSegments("暂停", listOf(1 to "关闭", 2 to "开启"), value.pause, enabled) { apply(value.copy(pause = it)) }
    ColorModeTabs(value.colorMode, enabled) { mode ->
        apply(value.copy(colorMode = mode))
    }
    if (value.colorMode == 1) {
        EffectSlider("色温", value.kelvin, 2700..7500, "K", temperatureBrush, enabled) { apply(value.copy(kelvin = it)) }
    } else {
        EffectSlider("色相", value.hue, 0..359, "°", hueBrush, enabled) { apply(value.copy(hue = it)) }
        EffectSlider("饱和度", value.saturation, 0..100, "%", dimBrush, enabled) { apply(value.copy(saturation = it)) }
    }
}

@Composable
private fun PulseControls(value: Pulse, enabled: Boolean, apply: (WandEffectSettings) -> Unit) {
    EffectSlider("脉冲数/分钟", value.rate, 1..120, "", null, enabled) { apply(value.copy(rate = it)) }
    ColorModeTabs(value.colorMode, enabled) { apply(value.copy(colorMode = it)) }
    if (value.colorMode == 1) {
        EffectSlider("色温", value.kelvin, 2700..7500, "K", temperatureBrush, enabled) { apply(value.copy(kelvin = it)) }
        EffectSlider("红绿平衡", value.greenMagenta, -150..150, "", tintBrush, enabled) {
            apply(value.copy(greenMagenta = it))
        }
    } else {
        EffectSlider("色相", value.hue, 0..359, "°", hueBrush, enabled) { apply(value.copy(hue = it)) }
        EffectSlider("饱和度", value.saturation, 0..100, "%", dimBrush, enabled) { apply(value.copy(saturation = it)) }
    }
}

@Composable
private fun StormControls(value: Storm, enabled: Boolean, apply: (WandEffectSettings) -> Unit) {
    EffectSlider("色温", value.kelvin, 2700..7500, "K", temperatureBrush, enabled) { apply(value.copy(kelvin = it)) }
    EffectSegments("触发", listOf(1 to "自动", 2 to "手动"), value.trigger, enabled) { apply(value.copy(trigger = it)) }
    EffectRange("间隔范围", value.interval, 1f..10f, null, enabled) { apply(value.copy(interval = it)) }
    EffectRange("闪烁次数", value.flashes, 1f..10f, null, enabled) { apply(value.copy(flashes = it)) }
    EffectSegments("暂停", listOf(1 to "关闭", 2 to "开启"), value.pause, enabled) { apply(value.copy(pause = it)) }
}

@Composable
private fun PoliceControls(value: Police, enabled: Boolean, apply: (WandEffectSettings) -> Unit) {
    EffectSlider("速度", value.speed, 0..100, "", null, enabled) { apply(value.copy(speed = it)) }
    EffectSegments(
        "选色",
        listOf(4 to "红蓝", 1 to "蓝", 2 to "蓝白", 3 to "红蓝白"),
        value.color,
        enabled,
    ) { apply(value.copy(color = it)) }
    EffectSegments(
        "模式",
        listOf(1 to "单次闪烁", 2 to "两次闪烁", 3 to "三次闪烁", 4 to "四次闪烁"),
        value.flashes,
        enabled,
    ) { apply(value.copy(flashes = it)) }
}

@Composable
private fun TvControls(value: Tv, enabled: Boolean, apply: (WandEffectSettings) -> Unit) {
    EffectRange("亮度范围", value.brightness, 0f..100f, dimBrush, enabled) { apply(value.copy(brightness = it)) }
    EffectSlider("速度", value.speed, 0..100, "", null, enabled) { apply(value.copy(speed = it)) }
    ColorModeTabs(value.colorMode, enabled) { apply(value.copy(colorMode = it)) }
    if (value.colorMode == 1) {
        EffectSlider("色温", value.kelvin, 2700..7500, "K", temperatureBrush, enabled) { apply(value.copy(kelvin = it)) }
        EffectSlider("红绿平衡", value.greenMagenta, -150..150, "", tintBrush, enabled) {
            apply(value.copy(greenMagenta = it))
        }
        EffectSlider("色温偏移", value.kelvinOffset, 0..2000, "K", null, enabled) { apply(value.copy(kelvinOffset = it)) }
    } else {
        EffectSlider("色相", value.hue, 0..359, "°", hueBrush, enabled) { apply(value.copy(hue = it)) }
        EffectSlider("饱和度", value.saturation, 0..100, "%", dimBrush, enabled) { apply(value.copy(saturation = it)) }
        EffectSlider("色相偏移", value.hueOffset, 0..359, "°", hueBrush, enabled) { apply(value.copy(hueOffset = it)) }
    }
}

@Composable
private fun PaparazziControls(value: Paparazzi, enabled: Boolean, apply: (WandEffectSettings) -> Unit) {
    EffectSlider("色温", value.kelvin, 2700..7500, "K", temperatureBrush, enabled) { apply(value.copy(kelvin = it)) }
    EffectSlider("红绿平衡", value.greenMagenta, -150..150, "", tintBrush, enabled) {
        apply(value.copy(greenMagenta = it))
    }
    EffectSlider("速度", value.speed, 0..100, "", null, enabled) { apply(value.copy(speed = it)) }
}

@Composable
private fun FireControls(value: Fire, enabled: Boolean, apply: (WandEffectSettings) -> Unit) {
    EffectRange("亮度范围", value.brightness, 0f..100f, dimBrush, enabled) { apply(value.copy(brightness = it)) }
    EffectSlider("速度", value.speed, 0..100, "", null, enabled) { apply(value.copy(speed = it)) }
    EffectSegments("闪烁", listOf(1 to "关闭", 2 to "开启"), value.flicker, enabled) { apply(value.copy(flicker = it)) }
    ColorModeTabs(value.colorMode, enabled) { apply(value.copy(colorMode = it)) }
    if (value.colorMode == 1) {
        EffectSlider("色温", value.kelvin, 2700..7500, "K", temperatureBrush, enabled) { apply(value.copy(kelvin = it)) }
        EffectSlider("红绿平衡", value.greenMagenta, -150..150, "", tintBrush, enabled) {
            apply(value.copy(greenMagenta = it))
        }
    } else {
        EffectSlider("色相", value.hue, 0..359, "°", hueBrush, enabled) { apply(value.copy(hue = it)) }
        EffectSlider("饱和度", value.saturation, 0..100, "%", dimBrush, enabled) { apply(value.copy(saturation = it)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartyControls(value: Party, enabled: Boolean, apply: (WandEffectSettings) -> Unit) {
    EffectSlider("速度", value.speed, 0..100, "", null, enabled) { apply(value.copy(speed = it)) }
    EffectSegments("选色", listOf(7 to "预设选色", 8 to "手动选色"), value.source, enabled) {
        apply(value.copy(source = it))
    }
    EffectSlider("颜色数量", value.count, 1..9, "", null, enabled) { apply(value.copy(count = it)) }
    EffectSlider("饱和度", value.saturation, 0..100, "%", dimBrush, enabled) { apply(value.copy(saturation = it)) }
    if (value.source == 7) {
        PresetSwatches(value.count, enabled)
    } else {
        repeat(value.count.coerceAtMost(6)) { index ->
            val hue = value.hues.getOrElse(index) { 0 }
            EffectSlider("色相${index + 1}", hue, 0..359, "°", hueBrush, enabled) { updated ->
                apply(value.copy(hues = value.hues.toMutableList().also { it[index] = updated }))
            }
        }
    }
}

@Composable
private fun BadBulbControls(value: BadBulb, enabled: Boolean, apply: (WandEffectSettings) -> Unit) {
    EffectSlider("强度", value.intensity, 0..100, "", null, enabled) { apply(value.copy(intensity = it)) }
    EffectSlider("速度", value.speed, 0..100, "", null, enabled) { apply(value.copy(speed = it)) }
    ColorModeTabs(value.colorMode, enabled) { apply(value.copy(colorMode = it)) }
    if (value.colorMode == 1) {
        EffectSlider("色温", value.kelvin, 2700..7500, "K", temperatureBrush, enabled) { apply(value.copy(kelvin = it)) }
        EffectSlider("红绿平衡", value.greenMagenta, -150..150, "", tintBrush, enabled) {
            apply(value.copy(greenMagenta = it))
        }
    } else {
        EffectSlider("色相", value.hue, 0..359, "°", hueBrush, enabled) { apply(value.copy(hue = it)) }
        EffectSlider("饱和度", value.saturation, 0..100, "%", dimBrush, enabled) { apply(value.copy(saturation = it)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FireworkControls(value: Firework, enabled: Boolean, apply: (WandEffectSettings) -> Unit) {
    EffectSlider("速度", value.speed, 0..100, "", null, enabled) { apply(value.copy(speed = it)) }
    EffectSlider("余烬", value.afterglow, 0..100, "", null, enabled) { apply(value.copy(afterglow = it)) }
    EffectSegments(
        "选色",
        listOf(7 to "预设选色", 8 to "手动选色", 9 to "色温"),
        value.source,
        enabled,
    ) { apply(value.copy(source = it)) }
    when (value.source) {
        9 -> {
            EffectSlider("色温", value.kelvin, 2700..7500, "K", temperatureBrush, enabled) {
                apply(value.copy(kelvin = it))
            }
            EffectSlider("红绿平衡", value.greenMagenta, -150..150, "", tintBrush, enabled) {
                apply(value.copy(greenMagenta = it))
            }
            EffectSlider("色温偏移", value.kelvinOffset, 0..2000, "K", null, enabled) {
                apply(value.copy(kelvinOffset = it))
            }
        }
        else -> {
            EffectSlider("颜色数量", value.count, 1..9, "", null, enabled) { apply(value.copy(count = it)) }
            EffectSlider("饱和度", value.saturation, 0..100, "%", dimBrush, enabled) {
                apply(value.copy(saturation = it))
            }
            if (value.source == 7) {
                PresetSwatches(value.count, enabled)
            } else {
                repeat(value.count.coerceAtMost(6)) { index ->
                    val hue = value.hues.getOrElse(index) { 0 }
                    EffectSlider("色相${index + 1}", hue, 0..359, "°", hueBrush, enabled) { updated ->
                        apply(value.copy(hues = value.hues.toMutableList().also { it[index] = updated }))
                    }
                }
            }
        }
    }
}

@Composable
private fun ExplosionControls(value: Explosion, enabled: Boolean, apply: (WandEffectSettings) -> Unit) {
    EffectSegments("触发", listOf(1 to "自动", 2 to "手动"), value.trigger, enabled) { apply(value.copy(trigger = it)) }
    EffectSlider("速度", value.speed, 0..100, "", null, enabled) { apply(value.copy(speed = it)) }
    EffectSlider("余烬", value.afterglow, 0..100, "", null, enabled) { apply(value.copy(afterglow = it)) }
    ColorModeTabs(value.colorMode, enabled) { apply(value.copy(colorMode = it)) }
    if (value.colorMode == 1) {
        EffectSlider("色温", value.kelvin, 2700..7500, "K", temperatureBrush, enabled) { apply(value.copy(kelvin = it)) }
        EffectSlider("红绿平衡", value.greenMagenta, -150..150, "", tintBrush, enabled) {
            apply(value.copy(greenMagenta = it))
        }
    } else {
        EffectSlider("色相", value.hue, 0..359, "°", hueBrush, enabled) { apply(value.copy(hue = it)) }
        EffectSlider("饱和度", value.saturation, 0..100, "%", dimBrush, enabled) { apply(value.copy(saturation = it)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorModeTabs(current: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1 to "色温", 2 to "彩色").forEach { (value, label) ->
            FilterChip(
                selected = current == value,
                enabled = enabled,
                onClick = { onSelect(value) },
                label = { Text(label) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EffectSegments(
    title: String,
    options: List<Pair<Int, String>>,
    selected: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = selected == value,
                enabled = enabled,
                onClick = { onSelect(value) },
                label = { Text(label) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EffectRange(
    title: String,
    value: IntRange,
    range: ClosedFloatingPointRange<Float>,
    gradient: Brush?,
    enabled: Boolean,
    onCommit: (IntRange) -> Unit,
) {
    var local by remember(value) { mutableStateOf(value.first.toFloat()..value.last.toFloat()) }
    Text(
        "$title ${value.first} - ${value.last}",
        style = MaterialTheme.typography.titleSmall,
    )
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .then(if (gradient != null) Modifier.clip(CircleShape).background(gradient) else Modifier),
    ) {
        RangeSlider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = {
                onCommit(local.start.toInt().coerceIn(range.start.toInt(), range.endInclusive.toInt())..
                    local.endInclusive.toInt().coerceIn(range.start.toInt(), range.endInclusive.toInt()))
            },
            valueRange = range,
            enabled = enabled,
        )
    }
}

@Composable
private fun EffectSlider(
    title: String,
    value: Int,
    range: IntRange,
    unit: String,
    gradient: Brush?,
    enabled: Boolean,
    onCommit: (Int) -> Unit,
) {
    SliderRow(
        title = title,
        valueText = "$value$unit",
        value = value.toFloat(),
        range = range.first.toFloat()..range.last.toFloat(),
        enabled = enabled,
        steps = (range.last - range.first).coerceAtLeast(0),
        gradient = gradient,
        adjustment = 1f,
        onCommit = { onCommit(it.toInt().coerceIn(range)) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetSwatches(count: Int, enabled: Boolean) {
    val colors = listOf(
        Color.Red, Color.Green, Color.Blue, Color.Yellow, Color.Cyan, Color.Magenta,
        Color(0xFFFF8000), Color(0xFF00FF80), Color(0xFF8000FF),
    )
    Text("预设颜色", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        colors.take(count.coerceIn(1, 9)).forEach { color ->
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    .semantics { contentDescription = "预设颜色" },
            )
        }
    }
}
