package com.zerok.lighthub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.FanMode
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.driver.nanlink.NanlinkMeshDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val KELVIN_PRESETS = listOf(2700, 3200, 4000, 4300, 5000, 5600, 6500)

private val COLOR_PRESETS = listOf(
    "白" to Color(0xFFFFFFFF),
    "红" to Color(0xFFFF0000),
    "橙" to Color(0xFFFF8000),
    "黄" to Color(0xFFFFFF00),
    "绿" to Color(0xFF00FF00),
    "青" to Color(0xFF00FFFF),
    "蓝" to Color(0xFF0000FF),
    "紫" to Color(0xFF8000FF),
    "品红" to Color(0xFFFF00FF),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlScreen(driver: LightDriver, onBack: () -> Unit) {
    val device = driver.device
    val state by driver.state.collectAsState()
    val connection by driver.connectionState.collectAsState()
    val wand = (driver as? NanlinkMeshDriver)?.takeIf { it.wandChannel != null }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }

    val run: (suspend () -> Unit) -> Unit = { block ->
        scope.launch {
            try {
                block()
                error = null
            } catch (e: Exception) {
                error = e.message
            }
        }
    }

    // 详情页停留期间自动重连：灯因供电不足重启等原因掉线时，无需退回设备列表重连。
    // 连接正常时挂起等待状态变化；断开后按退避延时重试，避免灯长期离线时频繁扫描耗电。
    // 该协程随页面离开而取消，不会在返回列表后继续重连。
    LaunchedEffect(driver) {
        var retryDelay = 800L
        while (isActive) {
            when (driver.connectionState.value) {
                is ConnectionState.Connected, is ConnectionState.Connecting -> {
                    retryDelay = 800L
                    driver.connectionState.first {
                        it is ConnectionState.Disconnected || it is ConnectionState.Failed
                    }
                }
                else -> {
                    delay(retryDelay)
                    if (!isActive) break
                    retryDelay = (retryDelay * 2).coerceAtMost(10_000L)
                    try {
                        driver.connect()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // 连接失败由下一轮循环按退避延时重试
                    }
                }
            }
        }
    }

    val tabs = buildList {
        add(LightMode.CCT)
        if (device.supports(Capability.HSI)) add(LightMode.HSI)
        if (device.supports(Capability.EFFECTS)) add(LightMode.EFFECTS)
    }
    var tab by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.mode) {
        val index = tabs.indexOf(state.mode)
        if (index >= 0) tab = index
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(device.name)
                        wand?.wandChannel?.let {
                            Text("wand · CH $it", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val online = connection is ConnectionState.Connected
            Text(
                text = when (connection) {
                    is ConnectionState.Connected -> "已连接"
                    is ConnectionState.Connecting -> "正在连接…"
                    else -> "连接已断开，正在自动重连…"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            if (wand != null) {
                WandControls(wand, online, run)
                return@Column
            }

            PowerRow(
                on = state.power == PowerState.ON,
                enabled = online,
                onChange = { on -> run { driver.setPower(on) } },
            )

            if (tabs.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tabs.forEachIndexed { index, mode ->
                        FilterChip(
                            selected = tab == index,
                            onClick = { tab = index },
                            label = { Text(modeLabel(mode)) },
                        )
                    }
                }
            }

            when (tabs[tab]) {
                LightMode.CCT -> CctSection(driver, online, run)
                LightMode.HSI -> HsiSection(driver, online, run)
                LightMode.EFFECTS -> EffectSection(driver, online, run)
            }

            if (device.supports(Capability.FAN)) {
                FanRow(state.fanMode, online) { mode -> run { driver.setFan(mode) } }
            }
        }
    }
}

private fun modeLabel(mode: LightMode): String = when (mode) {
    LightMode.CCT -> "色温"
    LightMode.HSI -> "彩色"
    LightMode.EFFECTS -> "特效"
}

@Composable
private fun CctSection(driver: LightDriver, online: Boolean, run: (suspend () -> Unit) -> Unit) {
    val state by driver.state.collectAsState()
    val min = driver.device.minKelvin
    val max = driver.device.maxKelvin

    BrightnessSlider(state.brightness, online) { run { driver.setBrightness(it) } }
    SliderRow(
        title = "色温",
        valueText = "${state.kelvin ?: min}K",
        value = (state.kelvin ?: min).toFloat(),
        range = min.toFloat()..max.toFloat(),
        steps = ((max - min) / 100 - 1).coerceAtLeast(0),
        enabled = online,
        onCommit = { v -> run { driver.setCct(v.toInt() / 100 * 100, state.greenMagenta ?: 100) } },
    )
    PresetFlow(title = "色温预设") {
        KELVIN_PRESETS.filter { it in min..max }.forEach { kelvin ->
            FilterChip(
                selected = state.kelvin == kelvin,
                enabled = online,
                onClick = { run { driver.setCct(kelvin, state.greenMagenta ?: 100) } },
                label = { Text("${kelvin}K") },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HsiSection(driver: LightDriver, online: Boolean, run: (suspend () -> Unit) -> Unit) {
    val state by driver.state.collectAsState()
    val hue = state.hue ?: 0
    val saturation = state.saturation ?: 100

    BrightnessSlider(state.brightness, online) { run { driver.setBrightness(it) } }

    Text("常用颜色", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        COLOR_PRESETS.forEach { (label, color) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .padding(top = 4.dp)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(color)
                        .clickable(enabled = online) {
                            val hsv = FloatArray(3)
                            android.graphics.Color.RGBToHSV(
                                (color.red * 255).toInt(),
                                (color.green * 255).toInt(),
                                (color.blue * 255).toInt(),
                                hsv,
                            )
                            run { driver.setHsi(hsv[0].toInt(), (hsv[1] * 100).toInt()) }
                        },
                )
                Text(label, style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    SliderRow(
        title = "色相",
        valueText = "$hue°",
        value = hue.toFloat(),
        range = 0f..359f,
        enabled = online,
        gradient = Brush.horizontalGradient(
            listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red),
        ),
        onCommit = { v -> run { driver.setHsi(v.toInt(), saturation) } },
    )
    SliderRow(
        title = "饱和度",
        valueText = "$saturation%",
        value = saturation.toFloat(),
        range = 0f..100f,
        enabled = online,
        onCommit = { v -> run { driver.setHsi(hue, v.toInt()) } },
    )
}

@Composable
private fun EffectSection(driver: LightDriver, online: Boolean, run: (suspend () -> Unit) -> Unit) {
    val state by driver.state.collectAsState()

    BrightnessSlider(state.brightness, online) { run { driver.setBrightness(it) } }

    Text("特效", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        EffectType.entries.forEach { effect ->
            FilterChip(
                selected = state.effect == effect,
                enabled = online,
                onClick = { run { driver.setEffect(effect) } },
                label = { Text(effect.label) },
            )
        }
    }
}

@Composable
private fun BrightnessSlider(brightness: Int?, enabled: Boolean, onCommit: (Int) -> Unit) {
    SliderRow(
        title = "亮度",
        valueText = "${(brightness ?: 0) / 10}%",
        value = (brightness ?: 0) / 10f,
        range = 0f..100f,
        enabled = enabled,
        onCommit = { v -> onCommit((v * 10).toInt()) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetFlow(title: String, content: @Composable FlowRowScope.() -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
private fun PowerRow(on: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("电源", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(checked = on, enabled = enabled, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SliderRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    steps: Int = 0,
    gradient: Brush? = null,
    adjustment: Float? = null,
    trackColors: List<Color>? = null,
    onCommit: (Float) -> Unit,
) {
    var local by remember(value) { mutableFloatStateOf(value) }
    LaunchedEffect(value) { local = value }
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(valueText, style = MaterialTheme.typography.bodyMedium)
        }
        if (trackColors != null) {
            val fraction = ((local - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
            val stop = fraction * trackColors.lastIndex
            val index = stop.toInt().coerceAtMost(trackColors.lastIndex - 1)
            val thumbColor = lerp(trackColors[index], trackColors[index + 1], stop - index)
            Slider(
                value = local.coerceIn(range.start, range.endInclusive),
                onValueChange = { local = it },
                onValueChangeFinished = { onCommit(local) },
                valueRange = range,
                enabled = enabled,
                thumb = {
                    Box(
                        Modifier.size(22.dp)
                            .background(thumbColor, CircleShape)
                            .border(2.dp, if (enabled) Color.White else Color.Gray, CircleShape),
                    )
                },
                track = {
                    Box(
                        Modifier.fillMaxWidth().height(12.dp).clip(CircleShape)
                            .background(Brush.horizontalGradient(trackColors)),
                    )
                },
            )
        } else if (gradient == null) {
            Slider(
                value = local.coerceIn(range.start, range.endInclusive),
                onValueChange = { local = it },
                onValueChangeFinished = { onCommit(local) },
                valueRange = range,
                steps = steps,
                enabled = enabled,
            )
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .clip(CircleShape)
                    .background(gradient),
            ) {
                Slider(
                    value = local.coerceIn(range.start, range.endInclusive),
                    onValueChange = { local = it },
                    onValueChangeFinished = { onCommit(local) },
                    valueRange = range,
                    enabled = enabled,
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.Transparent,
                        inactiveTrackColor = Color.Transparent,
                    ),
                )
            }
        }
        if (adjustment != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    enabled = enabled && local > range.start,
                    onClick = { onCommit((local - adjustment).coerceAtLeast(range.start)) },
                    modifier = Modifier.semantics { contentDescription = "降低$title" },
                ) { Text("−") }
                TextButton(
                    enabled = enabled && local < range.endInclusive,
                    onClick = { onCommit((local + adjustment).coerceAtMost(range.endInclusive)) },
                    modifier = Modifier.semantics { contentDescription = "提高$title" },
                ) { Text("+") }
            }
        }
    }
}

@Composable
private fun FanRow(current: FanMode?, enabled: Boolean, onSelect: (FanMode) -> Unit) {
    Column {
        Text("风扇", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(FanMode.OFF, FanMode.LOW, FanMode.MEDIUM, FanMode.HIGH, FanMode.MAX).forEach { mode ->
                FilterChip(
                    selected = current == mode,
                    enabled = enabled,
                    onClick = { onSelect(mode) },
                    label = { Text(mode.name) },
                )
            }
        }
    }
}
