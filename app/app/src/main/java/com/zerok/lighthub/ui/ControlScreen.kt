package com.zerok.lighthub.ui

import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.Ellipsis
import com.composables.icons.lucide.Fan
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Unlink
import com.composables.icons.lucide.Zap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Text
import com.zerok.lighthub.ui.theme.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import com.zerok.lighthub.ui.theme.iosSpring
import com.zerok.lighthub.ui.theme.IosGreen
import com.zerok.lighthub.ui.theme.Fill2
import com.zerok.lighthub.ui.theme.MenuShape
import com.zerok.lighthub.ui.theme.MenuContainer
import com.zerok.lighthub.ui.theme.Fill3
import com.zerok.lighthub.ui.theme.IosSwitch
import com.zerok.lighthub.ui.theme.SurfaceCard
import com.zerok.lighthub.ui.theme.ChoiceChip
import com.zerok.lighthub.ui.theme.NavIconButton
import com.zerok.lighthub.ui.theme.SegmentedControl
import com.zerok.lighthub.ui.theme.BarSlider
import com.zerok.lighthub.ui.theme.subtleFill
import com.zerok.lighthub.ui.theme.transparentTopBarColors
import com.zerok.lighthub.ui.theme.pressable
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.availableEffects
import com.zerok.lighthub.core.model.fxParams
import com.zerok.lighthub.core.model.FanMode
import com.zerok.lighthub.core.model.FxParam
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.core.model.POLICE_TYPES
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.core.model.ProductCatalog
import com.zerok.lighthub.core.model.ProductOption
import com.zerok.lighthub.core.model.currentLydModel
import com.zerok.lighthub.driver.gcsync.GcsyncDriver
import com.zerok.lighthub.driver.nanlink.NanlinkMeshDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val KELVIN_PRESETS = listOf(2700, 3200, 4000, 4300, 5000, 5600, 6500)
private val KELVIN_TRACK = listOf(Color(0xFFF2A53B), Color(0xFFF6DA9B), Color(0xFFF1EAD0), Color(0xFFF1F0EE), Color(0xFFDDE6F5))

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
fun ControlScreen(
    driver: LightDriver,
    onBack: () -> Unit,
    /** 非 null 且设备是 MODE2 时，三点菜单里出现「切换设备型号」；影器始终显示绑定 / 解绑 / 风扇 / 超频。 */
    onChangeModel: ((ProductOption) -> Unit)? = null,
) {
    val device = driver.device
    val state by driver.state.collectAsState()
    val connection by driver.connectionState.collectAsState()
    val wand = (driver as? NanlinkMeshDriver)?.takeIf { it.wandChannel != null }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }

    var menuOpen by remember { mutableStateOf(false) }
    var modelDialog by remember { mutableStateOf(false) }
    // 影器（GCSYNC）三点菜单：绑定 / 解绑 / 风扇控制 / 超频。
    val gcsync = driver as? GcsyncDriver
    var bindDialog by remember { mutableStateOf(false) }
    var unbindDialog by remember { mutableStateOf(false) }
    var fanDialog by remember { mutableStateOf(false) }
    var turboDialog by remember { mutableStateOf(false) }
    var binding by remember { mutableStateOf(false) }
    var bindJob by remember { mutableStateOf<Job?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val showModelMenu = onChangeModel != null && device.lydAddress != null
    val showMenu = showModelMenu || gcsync != null
    val models = ProductCatalog.lydMode2()
    val currentModel = device.currentLydModel()

    fun stopBind() {
        bindJob?.cancel()
        bindJob = null
        if (binding) {
            binding = false
            gcsync?.bindStop()
        }
    }

    // 离开详情页时绑定的常开广播必须停掉，否则会一直占用广播集。
    DisposableEffect(driver) { onDispose { stopBind() } }

    LaunchedEffect(note) {
        if (note != null) {
            delay(2_000)
            note = null
        }
    }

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
        // 单色温灯（如影器 GC60 单色温）也要有「色温」页：页里只有亮度和固定 5600K 的只读行，
        // 这样它和双色温灯的界面一致，都有「色温 / 特效」两个切换按钮。
        if (device.supports(Capability.CCT) || device.minKelvin == device.maxKelvin) {
            add(LightMode.CCT)
        }
        if (device.supports(Capability.HSI)) add(LightMode.HSI)
        if (device.supports(Capability.EFFECTS)) add(LightMode.EFFECTS)
    }
    var tab by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.mode) {
        val index = tabs.indexOf(state.mode)
        if (index >= 0) tab = index
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            CenterAlignedTopAppBar(
                colors = transparentTopBarColors(),
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(device.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // 单向广播设备（影器 / MODE2）没有可观测的链路，不显示「已连接 / 已断开」，
                        // 只留一句「单向广播」+ 通道 / 型号，避免把本地广播器状态当成灯的在线状态。
                        val meta = buildList {
                            if (device.hasStateFeedback) {
                                add(
                                    when (connection) {
                                        is ConnectionState.Connected -> "已连接"
                                        is ConnectionState.Connecting -> "正在连接…"
                                        else -> "已断开，自动重连中…"
                                    },
                                )
                            } else {
                                add("单向广播")
                            }
                            wand?.wandChannel?.let { add("wand CH $it") }
                            device.lydAddress?.let { add("MODE2 ${it.label}") }
                            device.model?.let { add(it) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (device.hasStateFeedback) {
                                Box(
                                    Modifier.size(6.dp).clip(CircleShape).background(
                                        when (connection) {
                                            is ConnectionState.Connected -> IosGreen
                                            is ConnectionState.Connecting -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.error
                                        },
                                    ),
                                )
                            }
                            Text(
                                meta.joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = if (device.hasStateFeedback) 6.dp else 0.dp),
                            )
                        }
                    }
                },
                navigationIcon = {
                    NavIconButton(Lucide.ChevronLeft, "返回", onBack, Modifier.padding(start = 4.dp))
                },
                actions = {
                    if (showMenu) {
                        Box(Modifier.padding(end = 4.dp)) {
                            NavIconButton(Lucide.Ellipsis, "更多", onClick = { menuOpen = true })
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                                shape = MenuShape,
                                containerColor = MenuContainer,
                            ) {
                                if (gcsync != null) {
                                    DropdownMenuItem(
                                        text = { Text("绑定") },
                                        leadingIcon = { Icon(Lucide.Link, null) },
                                        onClick = { menuOpen = false; bindDialog = true },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("解绑") },
                                        leadingIcon = { Icon(Lucide.Unlink, null) },
                                        onClick = { menuOpen = false; unbindDialog = true },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("风扇控制") },
                                        leadingIcon = { Icon(Lucide.Fan, null) },
                                        onClick = { menuOpen = false; fanDialog = true },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("超频") },
                                        leadingIcon = { Icon(Lucide.Zap, null) },
                                        onClick = { menuOpen = false; turboDialog = true },
                                    )
                                }
                                if (showModelMenu) {
                                    DropdownMenuItem(
                                        text = { Text("切换设备型号") },
                                        leadingIcon = { Icon(Lucide.SlidersHorizontal, null) },
                                        onClick = { menuOpen = false; modelDialog = true },
                                    )
                                }
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val online = connection is ConnectionState.Connected
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            note?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }

            if (wand != null) {
                WandControls(wand, online, run)
                return@Column
            }

            PowerRow(
                on = state.power == PowerState.ON,
                enabled = online,
                light = lightColor(state),
                brightness = state.brightness,
                onChange = { on -> run { driver.setPower(on) } },
            )

            if (tabs.size > 1) {
                SegmentedControl(
                    glass = true,
                    options = tabs.map(::modeLabel),
                    selected = tab,
                    onSelect = { index ->
                        val target = tabs.getOrNull(index)
                        val changed = index != tab
                        tab = index
                        // 单向协议（影器最典型）切页不会自己改变灯的状态：从特效切回色温页
                        // 必须补一帧「常亮」，否则界面已到色温页，灯还在跑特效。
                        if (changed && target != null && online && state.mode != target) {
                            run { driver.setMode(target) }
                        }
                    },
                )
            }

            SurfaceCard(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // tabs 可能为空（只有亮度的灯），此时仍显示亮度滑杆。
                // Like a UISegmentedControl-driven view: contents cross-fade while the card resizes on a spring.
                AnimatedContent(
                    targetState = tabs.getOrNull(tab),
                    transitionSpec = {
                        (fadeIn(iosSpring()) togetherWith fadeOut(iosSpring()))
                            .using(SizeTransform(clip = false) { _, _ -> iosSpring(IntSize.VisibilityThreshold) })
                    },
                    label = "controlMode",
                ) { mode ->
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        when (mode) {
                            null, LightMode.CCT -> CctSection(driver, online, run)
                            LightMode.HSI -> HsiSection(driver, online, run)
                            LightMode.EFFECTS -> EffectSection(driver, online, run)
                        }
                    }
                }
            }

            if (device.supports(Capability.FAN)) {
                FanRow(state.fanMode, online) { mode -> run { driver.setFan(mode) } }
            }
        }
    }

    val onModelChange = onChangeModel
    if (modelDialog && onModelChange != null) {
        AlertDialog(
            onDismissRequest = { modelDialog = false },
            title = { Text("切换设备型号") },
            text = {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "型号只决定这里开放的控制项与色温范围；MODE2 的 CH / 分组和广播帧不变。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    models.forEach { product ->
                        val selected = product.model == currentModel.model
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent
                                )
                                .clickable {
                                    onModelChange(product)
                                    modelDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(product.model, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    product.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (selected) {
                                Icon(
                                    Lucide.Check,
                                    "当前型号",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { modelDialog = false }) { Text("关闭") }
            },
        )
    }

    if (bindDialog && gcsync != null) {
        AlertDialog(
            onDismissRequest = { stopBind(); bindDialog = false },
            title = { Text("绑定") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "影器只在通电后 10 秒内接收绑定帧。请先把灯断电再上电，然后点「开始广播」；" +
                            "灯屏出现手机图标即绑定成功。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (binding) {
                        Text(
                            "正在广播绑定帧（100ms 间隔），60 秒后自动停止。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = device.address.isNotBlank(),
                    onClick = {
                        if (binding) {
                            stopBind()
                        } else {
                            binding = true
                            bindJob = scope.launch {
                                try {
                                    gcsync.ensureReady()
                                    gcsync.bindStart()
                                    delay(60_000)
                                    if (binding) {
                                        runCatching { gcsync.bindStopAndWait() }
                                        binding = false
                                        note = "已停止绑定广播"
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    error = "绑定失败：${e.message ?: "未知错误"}"
                                    binding = false
                                }
                            }
                        }
                    },
                ) { Text(if (binding) "停止广播" else "开始广播") }
            },
            dismissButton = { TextButton(onClick = { stopBind(); bindDialog = false }) { Text("关闭") } },
        )
    }

    if (unbindDialog && gcsync != null) {
        var unbinding by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!unbinding) unbindDialog = false },
            title = { Text("解绑") },
            text = {
                Text(
                    "影器只在通电后 10 秒内接收解绑帧。请先把灯断电再上电，然后点「解绑」：" +
                        "App 会广播解绑帧约 2.5 秒，灯屏手机图标消失即解绑成功。" +
                        "解绑只让灯忘掉本机地址，设备仍保留在清单里。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !unbinding && device.address.isNotBlank(),
                    onClick = {
                        unbinding = true
                        scope.launch {
                            try {
                                gcsync.ensureReady()
                                gcsync.unbind()
                                note = "已广播解绑帧"
                                unbindDialog = false
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = "解绑失败：${e.message ?: "未知错误"}"
                            } finally {
                                unbinding = false
                            }
                        }
                    },
                ) { Text(if (unbinding) "解绑中…" else "解绑") }
            },
            dismissButton = {
                TextButton(onClick = { if (!unbinding) unbindDialog = false }) { Text("取消") }
            },
        )
    }

    if (fanDialog && gcsync != null) {
        AlertDialog(
            onDismissRequest = { fanDialog = false },
            title = { Text("风扇控制") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("影器风扇只有自动 / 手动两档。", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(FanMode.SMART to "自动", FanMode.MANUAL to "手动").forEach { (mode, label) ->
                            ChoiceChip(
                                selected = state.fanMode == mode,
                                enabled = connection is ConnectionState.Connected,
                                onClick = { run { gcsync.ensureReady(); gcsync.setFan(mode) } },
                                label = label,
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { fanDialog = false }) { Text("关闭") } },
        )
    }

    if (turboDialog && gcsync != null) {
        AlertDialog(
            onDismissRequest = { turboDialog = false },
            title = { Text("超频") },
            text = {
                Text(
                    "超频会让灯以更高功率输出，发热与耗电都会增加，建议短时使用。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            gcsync.ensureReady()
                            gcsync.turbo()
                            note = "已发送超频帧"
                            turboDialog = false
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = "超频失败：${e.message ?: "未知错误"}"
                        }
                    }
                }) { Text("启动超频") }
            },
            dismissButton = { TextButton(onClick = { turboDialog = false }) { Text("取消") } },
        )
    }
}

/** 影器发帧前确保蓝牙广播可用：connect() 失败只改状态不抛异常，这里统一转成可展示的错误。 */
private suspend fun GcsyncDriver.ensureReady() {
    if (connectionState.value is ConnectionState.Connected) return
    connect()
    val state = connectionState.value
    if (state !is ConnectionState.Connected) {
        throw IllegalStateException((state as? ConnectionState.Failed)?.message ?: "蓝牙不可用")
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
    if (!driver.device.supports(Capability.CCT)) {
        // 单色温灯（如影器 GC60 单色温）：色温不可调，只标出固定值。
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(
                "色温",
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("${min}K 固定", style = MaterialTheme.typography.titleMedium)
        }
        return
    }
    SliderRow(
        title = "色温",
        format = { "${it.toInt() / 100 * 100}K" },
        value = (state.kelvin ?: min).toFloat(),
        range = min.toFloat()..max.toFloat(),
        steps = ((max - min) / 100 - 1).coerceAtLeast(0),
        enabled = online,
        trackColors = KELVIN_TRACK,
        onCommit = { v -> run { driver.setCct(v.toInt() / 100 * 100, state.greenMagenta ?: 100) } },
    )
    Text("色温预设", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    // One swipeable line instead of a ragged wrap; presets are short and ordered.
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KELVIN_PRESETS.filter { it in min..max }.forEach { kelvin ->
            ChoiceChip(
                selected = state.kelvin == kelvin,
                enabled = online,
                onClick = { run { driver.setCct(kelvin, state.greenMagenta ?: 100) } },
                label = "${kelvin}K",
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

    Text("常用颜色", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        COLOR_PRESETS.forEach { (label, color) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .padding(top = 4.dp)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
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
        format = { "${it.toInt()}°" },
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
        format = { "${it.toInt()}%" },
        value = saturation.toFloat(),
        range = 0f..100f,
        enabled = online,
        trackColors = listOf(Color(0xFF3A3A3C), Color.hsv(hue.toFloat().mod(360f), 1f, 1f)),
        onCommit = { v -> run { driver.setHsi(hue, v.toInt()) } },
    )
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun EffectSection(driver: LightDriver, online: Boolean, run: (suspend () -> Unit) -> Unit) {
    val state by driver.state.collectAsState()
    val device = driver.device
    val effects = remember(device) { device.availableEffects() }
    val isGcsync = device.brand == Brand.GCSYNC
    val selected = state.effect
    // 官方 App 每个特效只露它自己那几个旋钮：白光组＝亮度+色温，循环/心跳＝亮度+速度，
    // HSI 循环＝亮度+饱和度+色相，警车＝亮度+类型。
    // 没选特效时只留亮度，免得先露出一个跟当前特效无关的「速度」；
    // 固定色温灯（GC60 单色温）即使选白光特效也不出可调的色温滑杆。
    val params = remember(selected, isGcsync, device) {
        val base = selected?.fxParams() ?: listOf(FxParam.BRIGHTNESS)
        if (device.supports(Capability.CCT)) base else base - FxParam.KELVIN
    }
    var speed by remember(device) { mutableFloatStateOf(100f) }
    var policeType by remember(device) { mutableIntStateOf(0) }
    // 影器特效帧里的亮度是 0..100，统一状态是 0..1000
    val brightness = (state.brightness ?: 1000) / 10
    val kelvin = state.kelvin ?: device.maxKelvin
    val hue = state.hue ?: 0
    val saturation = state.saturation ?: 100
    val gcsync = driver as? GcsyncDriver

    fun apply(
        effect: EffectType,
        b: Int = brightness,
        sp: Int = speed.toInt(),
        k: Int = kelvin,
        h: Int = hue,
        st: Int = saturation,
        type: Int = policeType,
    ) {
        if (gcsync != null) {
            run { gcsync.setFxParams(effect, b, if (effect.gcsyncIndex == 23) type else sp, k, h, st) }
        } else {
            run { driver.setEffect(effect, b, sp) }
        }
    }

    if (FxParam.BRIGHTNESS in params) {
        BrightnessSlider(state.brightness, online) { run { driver.setBrightness(it) } }
    }

    if (isGcsync) {
        EffectGrid("白光特效 · M1..M12", effects.filter { !it.colorOnly }, selected, online) { apply(it) }
        val color = effects.filter { it.colorOnly }
        if (color.isNotEmpty()) {
            EffectGrid("彩色特效 · M21..M24（仅彩色灯）", color, selected, online) { apply(it) }
        } else {
            Text(
                "双色温 / 单色温灯只支持到 M12；换成彩色灯可开放 M21..M24。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        EffectGrid("特效", effects, selected, online) { apply(it) }
    }

    if (selected == null && isGcsync) {
        Text(
            "先选一个特效，这里会出现它自己的可调参数。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (FxParam.KELVIN in params) {
        SliderRow(
            title = "色温",
            format = { "${it.toInt()}K" },
            value = kelvin.toFloat(),
            range = device.minKelvin.toFloat()..device.maxKelvin.toFloat(),
            enabled = online,
            trackColors = KELVIN_TRACK,
            // 影器的色温是特效帧里的一个参数，单独发色温命令会退出特效，所以只重发特效帧。
            onCommit = { v -> selected?.let { apply(it, k = v.toInt()) } },
        )
    }

    if (FxParam.SPEED in params) {
        SliderRow(
            title = "特效速度",
            format = { "${it.toInt()}%" },
            value = speed,
            range = 0f..100f,
            enabled = online,
            onCommit = { v ->
                speed = v
                selected?.let { apply(it, sp = v.toInt()) }
            },
        )
    }

    if (FxParam.SATURATION in params) {
        SliderRow(
            title = "饱和度",
            format = { "${it.toInt()}%" },
            value = saturation.toFloat(),
            range = 0f..100f,
            enabled = online,
            onCommit = { v -> selected?.let { apply(it, st = v.toInt()) } },
        )
    }

    if (FxParam.HUE in params) {
        SliderRow(
            title = "色相",
            format = { "${it.toInt()}°" },
            value = hue.toFloat(),
            range = 0f..359f,
            enabled = online,
            onCommit = { v -> selected?.let { apply(it, h = v.toInt()) } },
        )
    }

    if (FxParam.POLICE_TYPE in params) {
        PresetFlow(title = "类型") {
            POLICE_TYPES.forEachIndexed { index, label ->
                ChoiceChip(
                    selected = policeType == index,
                    enabled = online,
                    onClick = {
                        policeType = index
                        selected?.let { apply(it, type = index) }
                    },
                    label = label,
                )
            }
        }
    }
}

@Composable
private fun BrightnessSlider(brightness: Int?, enabled: Boolean, onCommit: (Int) -> Unit) {
    SliderRow(
        title = "亮度",
        format = { "${it.toInt()}%" },
        value = (brightness ?: 0) / 10f,
        range = 0f..100f,
        enabled = enabled,
        onCommit = { v -> onCommit((v * 10).toInt()) },
    )
}

/** Effects as an equal-width two-column grid, so long lists scan like a table instead of a ragged wrap. */
@Composable
private fun EffectGrid(
    title: String,
    effects: List<EffectType>,
    selected: EffectType?,
    online: Boolean,
    onPick: (EffectType) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        effects.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { effect ->
                    ChoiceChip(
                        selected = selected == effect,
                        enabled = online,
                        onClick = { onPick(effect) },
                        label = effect.label,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetFlow(title: String, content: @Composable FlowRowScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/** Hero row: big brightness readout tinted by the light's colour, plus the power switch. */
@Composable
private fun PowerRow(on: Boolean, enabled: Boolean, light: Color, brightness: Int?, onChange: (Boolean) -> Unit) {
    SurfaceCard(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Swatch of the current output colour, so CCT/HSI state reads at a glance.
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(if (on) light else Fill3))
                    Text(
                        "电源",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        if (on) "${(brightness ?: 0) / 10}" else "关",
                        style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                        color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (on) {
                        Text(
                            "%",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
                        )
                    }
                }
            }
            IosSwitch(checked = on, enabled = enabled, onCheckedChange = onChange)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SliderRow(
    title: String,
    /** Formats the live slider position, so the number tracks the finger while dragging. */
    format: (Float) -> String,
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
    val brush = trackColors?.let { Brush.horizontalGradient(it) } ?: gradient
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(
                title,
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(format(local), style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (adjustment != null) {
                StepButton("−", "降低$title", enabled && local > range.start) {
                    onCommit((local - adjustment).coerceAtLeast(range.start))
                }
            }
            BarSlider(
                value = local,
                onValueChange = { local = it },
                onValueChangeFinished = { onCommit(local) },
                valueRange = range,
                steps = steps,
                enabled = enabled,
                brush = brush,
                modifier = Modifier.weight(1f).padding(horizontal = if (adjustment != null) 8.dp else 0.dp),
            )
            if (adjustment != null) {
                StepButton("+", "提高$title", enabled && local < range.endInclusive) {
                    onCommit((local + adjustment).coerceAtMost(range.endInclusive))
                }
            }
        }
    }
}

@Composable
private fun StepButton(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .pressable(enabled, onClick = onClick)
            .semantics { contentDescription = description }
            .clip(CircleShape)
            .subtleFill(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FanRow(current: FanMode?, enabled: Boolean, onSelect: (FanMode) -> Unit) {
    SurfaceCard(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("风扇", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(FanMode.OFF, FanMode.LOW, FanMode.MEDIUM, FanMode.HIGH, FanMode.MAX).forEach { mode ->
                ChoiceChip(
                    selected = current == mode,
                    enabled = enabled,
                    onClick = { onSelect(mode) },
                    label = mode.name,
                )
            }
        }
    }
}
