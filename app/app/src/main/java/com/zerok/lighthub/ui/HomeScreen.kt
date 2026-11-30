package com.zerok.lighthub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.DiscoveredDevice
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.core.model.LightState
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.core.model.ProductCatalog
import com.zerok.lighthub.core.model.ProductOption
import com.zerok.lighthub.data.DeviceAction
import com.zerok.lighthub.data.DeviceGroup
import com.zerok.lighthub.data.HomeRepository
import com.zerok.lighthub.data.Scene
import com.zerok.lighthub.data.Shortcut
import com.zerok.lighthub.driver.gcsync.GcsyncDriver
import com.zerok.lighthub.mesh.nordic.NordicMeshStack
import com.zerok.lighthub.ui.theme.Ember
import com.zerok.lighthub.ui.theme.GlassCard
import com.zerok.lighthub.ui.theme.GlassChip
import com.zerok.lighthub.ui.theme.GlassIconButton
import com.zerok.lighthub.ui.theme.GlassSlider
import com.zerok.lighthub.ui.theme.GlassTabBar
import com.zerok.lighthub.ui.theme.glass
import com.zerok.lighthub.ui.theme.glassTopBarColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TITLE_DEVICES = "设备"
private const val TITLE_SCENES = "场景"
private const val TITLE_SHORTCUTS = "快捷操作"

private sealed interface Overlay {
    data object NewGroup : Overlay
    data object NewScene : Overlay
    data object NewShortcut : Overlay
    data object AddDevice : Overlay
    data object ManageDevices : Overlay
    /** 品牌已选定（[product] 可为空 = 该品牌没有型号表），进入配网 / 扫描。 */
    data class AddBrand(val option: BrandOption, val product: ProductOption? = null) : Overlay
    /** 品牌已选定、还没选产品（只有该品牌有多个型号时才走这一步）。 */
    data class AddProduct(val option: BrandOption) : Overlay
}

private data class BrandOption(val label: String, val brand: Brand, val hint: String)

private val BRAND_OPTIONS = listOf(
    BrandOption("南光", Brand.NANLINK, "NANLINK · SIG Mesh"),
    BrandOption("轻装时代/利亚迪", Brand.LTF, "LTF / LYD · 蓝牙直连"),
    BrandOption("过曝", Brand.SJTY, "BSC Link · 蓝牙直连"),
    BrandOption("amaran", Brand.AMARAN, "Sidus Mesh"),
    BrandOption("影器", Brand.GCSYNC, "INKEE GC · 广播遥控"),
    BrandOption("神牛", Brand.GODOX, "Godox · SIG Mesh"),
    BrandOption("印迹", Brand.LUMIN, "Lumin · SIG Mesh"),
    BrandOption("金贝", Brand.JINBEI, "Jinbei · SIG Mesh"),
    BrandOption("唯卓仕", Brand.VILTROX, "Viltrox · SIG Mesh"),
    BrandOption("智云", Brand.ZHIYUN, "MOLUS G60 / X100 · 蓝牙直连"),
    BrandOption("优篮子", Brand.ULANZI, "Ulanzi · 蓝牙直连"),
    BrandOption("永诺", Brand.YONGNUO, "Yongnuo · 蓝牙直连"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    drivers: List<LightDriver>,
    home: HomeRepository,
    onOpen: (LightDriver) -> Unit,
    onAddDevice: (LightDevice) -> Unit,
    onRemoveDevice: (LightDevice) -> Unit,
) {
    val groups by home.groups.collectAsState()
    val scenes by home.scenes.collectAsState()
    val shortcuts by home.shortcuts.collectAsState()
    val scope = rememberCoroutineScope()

    var tab by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(message) {
        if (message != null) {
            delay(2_000)
            message = null
        }
    }

    val current = overlay
    if (current != null) {
        val back = { overlay = null }
        when (current) {
            Overlay.NewGroup -> NewGroupScreen(
                drivers = drivers,
                onBack = back,
                onSave = { name, ids ->
                    home.addGroup(DeviceGroup(name = name, deviceIds = ids))
                    overlay = null
                },
            )

            Overlay.NewScene -> NewSceneScreen(
                drivers = drivers,
                groups = groups,
                onBack = back,
                onSave = { name, ids ->
                    val actions = drivers.filter { it.device.id in ids }.map { d ->
                        val s = d.state.value
                        DeviceAction(
                            deviceId = d.device.id,
                            power = s.power == PowerState.ON,
                            brightness = s.brightness,
                            kelvin = s.kelvin,
                            effect = s.effect,
                        )
                    }
                    home.addScene(Scene(name = name, actions = actions))
                    overlay = null
                },
            )

            Overlay.NewShortcut -> NewShortcutScreen(
                drivers = drivers,
                onBack = back,
                onSave = { name, actions ->
                    home.addShortcut(Shortcut(name = name, actions = actions))
                    overlay = null
                },
            )

            Overlay.ManageDevices -> ManageDevicesScreen(
                drivers = drivers,
                onBack = back,
                onRemove = { device ->
                    onRemoveDevice(device)
                    message = "已删除 ${device.name}"
                },
            )

            Overlay.AddDevice -> BrandPickerScreen(
                onBack = back,
                onPick = { option ->
                    overlay = if (ProductCatalog.of(option.brand).size > 1) {
                        Overlay.AddProduct(option)
                    } else {
                        Overlay.AddBrand(option, ProductCatalog.single(option.brand))
                    }
                },
            )

            is Overlay.AddProduct -> ProductPickerScreen(
                option = current.option,
                onBack = { overlay = Overlay.AddDevice },
                onPick = { product -> overlay = Overlay.AddBrand(current.option, product) },
            )

            is Overlay.AddBrand -> when (current.option.brand) {
                Brand.LTF, Brand.SJTY, Brand.ULANZI, Brand.YONGNUO, Brand.ZHIYUN -> ScanAddScreen(
                    option = current.option,
                    product = current.product,
                    existing = drivers.map { it.device },
                    onBack = { overlay = if (ProductCatalog.of(current.option.brand).size > 1) Overlay.AddProduct(current.option) else Overlay.AddDevice },
                    onAdd = { device ->
                        onAddDevice(device)
                        message = "已添加 ${device.name}"
                        overlay = null
                    },
                )

                Brand.GCSYNC -> AddGcsyncScreen(
                    product = current.product,
                    existing = drivers.map { it.device },
                    onBack = { overlay = if (ProductCatalog.of(current.option.brand).size > 1) Overlay.AddProduct(current.option) else Overlay.AddDevice },
                    onAdd = { device ->
                        onAddDevice(device)
                        message = "已添加 ${device.name}"
                        overlay = null
                    },
                )

                Brand.NANLINK -> NanlinkProvisionScreen(
                    product = current.product,
                    drivers = drivers,
                    onBack = { overlay = if (ProductCatalog.of(current.option.brand).size > 1) Overlay.AddProduct(current.option) else Overlay.AddDevice },
                    onAdd = { device ->
                        onAddDevice(device)
                        message = "已配网并添加 ${device.name}"
                        overlay = null
                    },
                )

                Brand.GODOX -> VendorProvisionScreen(
                    label = "神牛（配网到 元火摄影箱）",
                    profile = NordicMeshStack.VendorProfile.GODOX,
                    brand = Brand.GODOX,
                    namePrefix = "神牛",
                    capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.GM),
                    onBack = { overlay = Overlay.AddDevice },
                    onAdd = { device ->
                        onAddDevice(device)
                        message = "已配网并添加 ${device.name}"
                        overlay = null
                    },
                )

                Brand.AMARAN -> VendorProvisionScreen(
                    label = "amaran（配网到 元火摄影箱）",
                    profile = NordicMeshStack.VendorProfile.AMARAN,
                    brand = Brand.AMARAN,
                    namePrefix = "amaran",
                    capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.GM, Capability.HSI),
                    onBack = { overlay = Overlay.AddDevice },
                    onAdd = { device ->
                        onAddDevice(device)
                        message = "已配网并添加 ${device.name}"
                        overlay = null
                    },
                )

                Brand.LUMIN -> VendorProvisionScreen(
                    label = "印迹（配网到 元火摄影箱）",
                    profile = NordicMeshStack.VendorProfile.LUMIN,
                    brand = Brand.LUMIN,
                    namePrefix = "印迹",
                    capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.GM, Capability.HSI),
                    onBack = { overlay = Overlay.AddDevice },
                    onAdd = { device ->
                        onAddDevice(device)
                        message = "已配网并添加 ${device.name}"
                        overlay = null
                    },
                )

                Brand.JINBEI -> VendorProvisionScreen(
                    label = "金贝（配网到 元火摄影箱）",
                    profile = NordicMeshStack.VendorProfile.JINBEI,
                    brand = Brand.JINBEI,
                    namePrefix = "金贝",
                    capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.GM, Capability.HSI),
                    onBack = { overlay = Overlay.AddDevice },
                    onAdd = { device ->
                        onAddDevice(device)
                        message = "已配网并添加 ${device.name}"
                        overlay = null
                    },
                )

                Brand.VILTROX -> VendorProvisionScreen(
                    label = "唯卓仕（配网到 元火摄影箱）",
                    profile = NordicMeshStack.VendorProfile.VILTROX,
                    brand = Brand.VILTROX,
                    namePrefix = "唯卓仕",
                    capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.GM),
                    onBack = { overlay = Overlay.AddDevice },
                    onAdd = { device ->
                        onAddDevice(device)
                        message = "已配网并添加 ${device.name}"
                        overlay = null
                    },
                )

                else -> MeshAddInfoScreen(
                    option = current.option,
                    onBack = { overlay = Overlay.AddDevice },
                )
            }
        }
        return
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            Column {
                TopAppBar(
                    colors = glassTopBarColors(),
                    title = {
                        Column {
                            Text("元火摄影箱", style = MaterialTheme.typography.headlineMedium)
                            Text(
                                listOf(TITLE_DEVICES, TITLE_SCENES, TITLE_SHORTCUTS)[tab],
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        Box(Modifier.padding(end = 12.dp)) {
                            GlassIconButton(Icons.Rounded.Add, "添加", onClick = {
                                when (tab) {
                                    0 -> menuOpen = true
                                    1 -> overlay = Overlay.NewScene
                                    else -> overlay = Overlay.NewShortcut
                                }
                            })
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                                shape = RoundedCornerShape(20.dp),
                                containerColor = Color(0xF2202126),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                            ) {
                                DropdownMenuItem(
                                    text = { Text("添加新设备") },
                                    leadingIcon = { Icon(Icons.Default.Add, null) },
                                    onClick = { menuOpen = false; overlay = Overlay.AddDevice },
                                )
                                DropdownMenuItem(
                                    text = { Text("新增控制器") },
                                    leadingIcon = { Icon(Icons.Default.SettingsRemote, null) },
                                    onClick = { menuOpen = false; message = "控制器导入暂未实现" },
                                )
                                DropdownMenuItem(
                                    text = { Text("设备管理") },
                                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                                    onClick = { menuOpen = false; overlay = Overlay.ManageDevices },
                                )
                                DropdownMenuItem(
                                    text = { Text("NFC 添加设备") },
                                    leadingIcon = { Icon(Icons.Default.Nfc, null) },
                                    onClick = { menuOpen = false; message = "NFC 配对暂未实现" },
                                )
                                DropdownMenuItem(
                                    text = { Text("创建群组") },
                                    leadingIcon = { Icon(Icons.Default.GroupAdd, null) },
                                    onClick = { menuOpen = false; overlay = Overlay.NewGroup },
                                )
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                0 -> DevicesTab(
                    drivers = drivers,
                    groups = groups,
                    onOpen = onOpen,
                    onToggleGroup = { group, on ->
                        scope.launch {
                            home.apply(group.deviceIds.map { DeviceAction(it, power = on) }, drivers)
                        }
                    },
                )

                1 -> PlansTab(
                    icon = Icons.Rounded.AutoAwesome,
                    empty = "还没有场景，点右上角 + 新建",
                    plans = scenes.map { it.name to it.actions.size },
                    onApply = { index ->
                        scope.launch {
                            val applied = home.apply(scenes[index].actions, drivers)
                            message = "已应用场景：${scenes[index].name}（$applied 台）"
                        }
                    },
                    onDelete = { index -> home.removeScene(scenes[index].id) },
                )

                else -> PlansTab(
                    icon = Icons.Rounded.Bolt,
                    empty = "还没有快捷操作，点右上角 + 新建",
                    plans = shortcuts.map { it.name to it.actions.size },
                    onApply = { index ->
                        scope.launch {
                            val applied = home.apply(shortcuts[index].actions, drivers)
                            message = "已执行：${shortcuts[index].name}（$applied 台）"
                        }
                    },
                    onDelete = { index -> home.removeShortcut(shortcuts[index].id) },
                )
            }

            GlassTabBar(
                items = listOf(
                    Icons.Rounded.Lightbulb to TITLE_DEVICES,
                    Icons.Rounded.AutoAwesome to TITLE_SCENES,
                    Icons.Rounded.Bolt to TITLE_SHORTCUTS,
                ),
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            )

            message?.let {
                Text(
                    text = it,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 92.dp, start = 16.dp, end = 16.dp)
                        .clip(CircleShape)
                        .background(Color(0xF2202126))
                        .glass(CircleShape)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun DevicesTab(
    drivers: List<LightDriver>,
    groups: List<DeviceGroup>,
    onOpen: (LightDriver) -> Unit,
    onToggleGroup: (DeviceGroup, Boolean) -> Unit,
) {
    if (drivers.isEmpty() && groups.isEmpty()) {
        EmptyState(Icons.Rounded.Lightbulb, "还没有设备，点右上角 + 添加")
        return
    }
    val visible = drivers.filterNot {
        it.device.brand == Brand.NANLINK && it.device.meshAddress == null
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 168.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(visible, key = { it.device.id }) { driver -> DeviceCard(driver, onOpen) }
        items(groups, key = { "group:" + it.id }) { group ->
            GroupCard(group, drivers, onToggle = { on -> onToggleGroup(group, on) })
        }
    }
}

@Composable
private fun DeviceCard(driver: LightDriver, onOpen: (LightDriver) -> Unit) {
    val state by driver.state.collectAsState()
    val connection by driver.connectionState.collectAsState()
    val scope = rememberCoroutineScope()
    val online = connection is ConnectionState.Connected

    val on = state.power == PowerState.ON
    val light = lightColor(state)

    GlassCard(
        onClick = {
            // 先开控制页、后台连灯：页面上马上就能看到「连接中…」，
            // 不用等 GATT 建链 + 服务发现全走完才响应点击（片场灯光台就是这个手感）。
            if (online) {
                onOpen(driver)
            } else if (driver.device.address.isBlank()) {
                // 没地址的 GCSYNC 预设连不上，也没有控制页可进，保留卡面上的失败提示。
                scope.launch { driver.connect() }
            } else {
                onOpen(driver)
                scope.launch { runCatching { driver.connect() } }
            }
        },
        glow = if (on) light else null,
        contentPadding = PaddingValues(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LightBadge(Icons.Rounded.Lightbulb, if (on) light else null)
            Spacer(Modifier.weight(1f))
            Switch(
                checked = on,
                enabled = online,
                onCheckedChange = { checked -> scope.launch { runCatching { driver.setPower(checked) } } },
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            driver.device.name,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(6.dp).clip(CircleShape).background(
                    when (connection) {
                        is ConnectionState.Connected -> Color(0xFF30D158)
                        is ConnectionState.Connecting -> Color(0xFFFFD60A)
                        is ConnectionState.Failed -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.outline
                    },
                ),
            )
            Text(
                when (connection) {
                    is ConnectionState.Connected -> driver.device.brand.displayName
                    is ConnectionState.Connecting -> "连接中…"
                    is ConnectionState.Failed -> "失败：${(connection as ConnectionState.Failed).message}"
                    else -> "${driver.device.brand.displayName} · 未连接"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (connection is ConnectionState.Failed) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                "${(state.brightness ?: 0) / 10}",
                style = MaterialTheme.typography.headlineSmall,
                color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "%",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp, bottom = 4.dp).weight(1f),
            )
            GlassChip(
                selected = false,
                enabled = connection !is ConnectionState.Connecting,
                onClick = { scope.launch { if (online) driver.disconnect() else driver.connect() } },
                label = if (online) "断开" else "连接",
            )
        }
    }
}

/** Approximate on-screen colour of the light's output, for the card glow. */
internal fun lightColor(state: LightState): Color =
    if (state.mode == LightMode.HSI && state.hue != null) {
        Color.hsv(state.hue.toFloat().mod(360f), (state.saturation ?: 100) / 100f, 1f)
    } else {
        val t = (((state.kelvin ?: 5600) - 2700) / 3800f).coerceIn(0f, 1f)
        lerp(Color(0xFFFFA04A), Color(0xFFD6E4FF), t)
    }

@Composable
private fun LightBadge(icon: ImageVector, light: Color?) {
    Box(
        Modifier.size(38.dp).clip(CircleShape)
            .background(light?.copy(alpha = 0.9f) ?: Color.White.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            null,
            Modifier.size(20.dp),
            tint = if (light != null) Color(0xFF1A1206) else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptyState(icon: ImageVector, text: String) {
    Column(
        Modifier.fillMaxSize().padding(bottom = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(72.dp).clip(CircleShape).glass(CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(14.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GroupCard(group: DeviceGroup, drivers: List<LightDriver>, onToggle: (Boolean) -> Unit) {
    val members = remember(group, drivers) { drivers.filter { it.device.id in group.deviceIds } }
    val states = members.map { it.state.collectAsState() }
    val anyOn = states.any { it.value.power == PowerState.ON }
    val scope = rememberCoroutineScope()

    GlassCard(glow = if (anyOn) Ember else null, contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LightBadge(Icons.Rounded.Workspaces, if (anyOn) Color(0xFFFFB37A) else null)
            Spacer(Modifier.weight(1f))
            Switch(checked = anyOn, onCheckedChange = { on -> scope.launch { onToggle(on) } })
        }
        Spacer(Modifier.height(12.dp))
        Text(group.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("群组 · ${group.deviceIds.size} 设备", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PlansTab(
    icon: ImageVector,
    empty: String,
    plans: List<Pair<String, Int>>,
    onApply: (Int) -> Unit,
    onDelete: (Int) -> Unit,
) {
    if (plans.isEmpty()) {
        EmptyState(icon, empty)
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(plans.indices.toList(), key = { plans[it].first + it }) { index ->
            val (name, count) = plans[index]
            GlassCard(onClick = { onApply(index) }) {
                Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    LightBadge(icon, Color(0xFFFFB37A))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(name, style = MaterialTheme.typography.titleMedium)
                        Text("$count 台设备 · 轻点执行", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onDelete(index) }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OverlayScaffold(title: String, onBack: () -> Unit, content: @Composable (Modifier) -> Unit) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = glassTopBarColors(),
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    GlassIconButton(Icons.Rounded.ArrowBackIosNew, "返回", onBack, Modifier.padding(horizontal = 12.dp))
                },
            )
        },
    ) { padding ->
        content(Modifier.fillMaxSize().padding(padding))
    }
}

@Composable
private fun SelectableDeviceCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    GlassCard(onClick = onToggle, selected = selected) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.1f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewGroupScreen(drivers: List<LightDriver>, onBack: () -> Unit, onSave: (String, List<String>) -> Unit) {
    var name by remember { mutableStateOf("") }
    val selected = remember { mutableStateOf(setOf<String>()) }

    OverlayScaffold("创建群组", onBack) { modifier ->
        Column(modifier.padding(16.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("群组名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Text("选择设备（${selected.value.size}/${drivers.size}）", style = MaterialTheme.typography.titleMedium)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(drivers, key = { it.device.id }) { driver ->
                    SelectableDeviceCard(
                        title = driver.device.name,
                        subtitle = driver.device.brand.displayName,
                        selected = driver.device.id in selected.value,
                        onToggle = {
                            selected.value = if (driver.device.id in selected.value) {
                                selected.value - driver.device.id
                            } else {
                                selected.value + driver.device.id
                            }
                        },
                    )
                }
            }
            Button(
                onClick = { onSave(name.trim(), selected.value.toList()) },
                enabled = name.isNotBlank() && selected.value.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("保存") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewSceneScreen(
    drivers: List<LightDriver>,
    groups: List<DeviceGroup>,
    onBack: () -> Unit,
    onSave: (String, Set<String>) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<String>()) }
    val total = drivers.size

    OverlayScaffold("新场景", onBack) { modifier ->
        Column(modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("已选择（${selected.size}/$total）", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Checkbox(
                    checked = selected.size == total && total > 0,
                    onCheckedChange = { checked -> selected = if (checked) drivers.map { it.device.id }.toSet() else emptySet() },
                )
                Text("全选")
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(drivers, key = { it.device.id }) { driver ->
                    SelectableDeviceCard(
                        title = driver.device.name,
                        subtitle = driver.device.brand.displayName,
                        selected = driver.device.id in selected,
                        onToggle = {
                            selected = if (driver.device.id in selected) selected - driver.device.id
                            else selected + driver.device.id
                        },
                    )
                }
                items(groups, key = { "group:" + it.id }) { group ->
                    val allSelected = group.deviceIds.isNotEmpty() && group.deviceIds.all { it in selected }
                    SelectableDeviceCard(
                        title = group.name,
                        subtitle = "群组 · ${group.deviceIds.size} 设备",
                        selected = allSelected,
                        onToggle = {
                            selected = if (allSelected) selected - group.deviceIds.toSet()
                            else selected + group.deviceIds.toSet()
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { onSave(name.ifBlank { "场景 ${System.currentTimeMillis() % 1000}" }, selected) },
                enabled = selected.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("保存") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewShortcutScreen(
    drivers: List<LightDriver>,
    onBack: () -> Unit,
    onSave: (String, List<DeviceAction>) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val actions = remember { mutableStateMapOf<String, DeviceAction>() }

    OverlayScaffold("添加快捷操作", onBack) { modifier ->
        Column(modifier.padding(16.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("快捷操作名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("选择设备（${actions.size}/${drivers.size}）", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Checkbox(
                    checked = actions.size == drivers.size && drivers.isNotEmpty(),
                    onCheckedChange = { checked ->
                        if (checked) {
                            drivers.forEach { d ->
                                val s = d.state.value
                                actions[d.device.id] = DeviceAction(
                                    d.device.id,
                                    power = true,
                                    brightness = s.brightness,
                                    kelvin = s.kelvin,
                                    effect = s.effect,
                                )
                            }
                        } else {
                            actions.clear()
                        }
                    },
                )
                Text("全选")
            }
            Text("仅选择的设备执行相应参数", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(drivers, key = { it.device.id }) { driver ->
                    val action = actions[driver.device.id]
                    Column {
                        SelectableDeviceCard(
                            title = driver.device.name,
                            subtitle = if (action == null) driver.device.brand.displayName
                            else "${(action.brightness ?: 0) / 10}% · ${action.effect?.label ?: "${action.kelvin ?: driver.device.minKelvin}K"}",
                            selected = action != null,
                            onToggle = {
                                if (action != null) {
                                    actions.remove(driver.device.id)
                                } else {
                                    val s = driver.state.value
                                    actions[driver.device.id] = DeviceAction(
                                        driver.device.id,
                                        power = true,
                                        brightness = s.brightness,
                                        kelvin = s.kelvin,
                                        effect = null,
                                    )
                                }
                            },
                        )
                        if (action != null) {
                            ParamEditor(driver, action) { actions[driver.device.id] = it }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { onSave(name.ifBlank { "快捷操作 ${System.currentTimeMillis() % 1000}" }, actions.values.toList()) },
                enabled = actions.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("确认") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParamEditor(driver: LightDriver, action: DeviceAction, onChange: (DeviceAction) -> Unit) {
    Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
        Row {
            Text("亮度", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text("${(action.brightness ?: 0) / 10}%", style = MaterialTheme.typography.labelMedium)
        }
        GlassSlider(
            value = (action.brightness ?: 0) / 10f,
            onValueChange = { onChange(action.copy(brightness = (it * 10).toInt())) },
            valueRange = 0f..100f,
        )
        if (driver.device.supports(Capability.CCT)) {
            Row {
                Text("色温", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text("${action.kelvin ?: driver.device.minKelvin}K", style = MaterialTheme.typography.labelMedium)
            }
            GlassSlider(
                value = (action.kelvin ?: driver.device.minKelvin).toFloat(),
                onValueChange = { onChange(action.copy(kelvin = (it / 100).toInt() * 100)) },
                valueRange = driver.device.minKelvin.toFloat()..driver.device.maxKelvin.toFloat(),
                steps = ((driver.device.maxKelvin - driver.device.minKelvin) / 100 - 1).coerceAtLeast(0),
            )
        }
        if (driver.device.supports(Capability.EFFECTS)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EffectType.entries.forEach { effect ->
                    GlassChip(
                        selected = action.effect == effect,
                        onClick = { onChange(action.copy(effect = if (action.effect == effect) null else effect)) },
                        label = effect.label,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrandPickerScreen(onBack: () -> Unit, onPick: (BrandOption) -> Unit) {
    OverlayScaffold("添加新设备", onBack) { modifier ->
        LazyColumn(
            modifier = modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    "选择灯具品牌",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            items(BRAND_OPTIONS, key = { it.brand.name }) { option ->
                GlassCard(onClick = { onPick(option) }) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        BrandLogo(option.brand, height = 38.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(option.label, style = MaterialTheme.typography.titleMedium)
                            Text(option.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProductPickerScreen(
    option: BrandOption,
    onBack: () -> Unit,
    onPick: (ProductOption) -> Unit,
) {
    val products = ProductCatalog.of(option.brand)
    OverlayScaffold(option.label, onBack) { modifier ->
        LazyColumn(
            modifier = modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                    BrandLogo(option.brand, height = 32.dp)
                    Text(
                        "选择产品型号",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
            items(products, key = { it.model }) { product ->
                GlassCard(onClick = { onPick(product) }) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(product.model, style = MaterialTheme.typography.titleMedium)
                            Text(
                                product.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanAddScreen(
    option: BrandOption,
    product: ProductOption?,
    existing: List<LightDevice>,
    onBack: () -> Unit,
    onAdd: (LightDevice) -> Unit,
) {
    val context = LocalContext.current
    val ble = remember { BleClient(context) }
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<DiscoveredDevice>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }

    val brandHint = when (option.brand) {
        Brand.LTF -> "扫描名称为 LTF_MWRGB / LYD_MWRGB 的灯具"
        Brand.ULANZI -> "扫描名称含 Ulanzi 的灯具（先开机，别被官方 App 占用）"
        Brand.YONGNUO -> "扫描名称以 YN 或 YONGNUO 开头的灯具"
        Brand.ZHIYUN -> "扫描名称含 PL103 / PL105 / MOLUS 的智云灯（先在 ZY Vega 里配过网）"
        else -> "扫描名称以 BF / BSC 开头的灯具"
    }
    /** 产品只决定建库时的能力与色温范围，扫描与配网流程和品牌一致。 */
    val hint = product?.let { "${it.model}（${it.detail}）\n$brandHint" } ?: brandHint
    val covered = remember(existing, option.brand) {
        existing.any { it.brand == option.brand && it.address.isBlank() }
    }

    OverlayScaffold(option.label, onBack) { modifier ->
        Column(modifier.padding(16.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        scanning = true
                        error = null
                        try {
                            results = ble.scanCandidates(8_000).filter { matchesBrand(it.name, option.brand) }
                        } catch (e: Exception) {
                            error = e.message
                        } finally {
                            scanning = false
                        }
                    }
                },
                enabled = !scanning,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (scanning) "扫描中…（8 秒）" else "扫描附近灯具") }
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(results, key = { it.address }) { found ->
                    val already = covered || existing.any { it.address.equals(found.address, true) }
                    GlassCard {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(found.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${found.address} · ${found.rssi} dBm",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (already) {
                                Text("已在清单", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                TextButton(onClick = { onAdd(scanDeviceFor(found, option.brand, product)) }) { Text("添加") }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun matchesBrand(name: String, brand: Brand): Boolean = when (brand) {
    Brand.LTF -> name.startsWith("LTF_MWRGB") || name.startsWith("LYD_MWRGB")
    Brand.SJTY -> name.startsWith("BF") || name.startsWith("BSC")
    Brand.ULANZI -> name.contains("ulanzi", ignoreCase = true)
    Brand.YONGNUO -> name.startsWith("YN") || name.contains("yongnuo", ignoreCase = true)
    Brand.ZHIYUN -> listOf("PL103", "PL105", "MOLUS", "ZHIYUN").any { name.uppercase().contains(it) }
    else -> false
}

private fun scanDeviceFor(
    found: DiscoveredDevice,
    brand: Brand,
    product: ProductOption? = null,
): LightDevice = LightDevice(
    id = "custom:" + brand.name.lowercase() + ":" + found.address,
    name = product?.namePrefix?.let { it + found.name } ?: found.name,
    brand = brand,
    address = found.address,
    capabilities = product?.capabilities ?: when (brand) {
        Brand.LTF -> setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS)
        Brand.ULANZI, Brand.YONGNUO -> setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.GM, Capability.HSI)
        Brand.ZHIYUN -> setOf(Capability.BRIGHTNESS, Capability.CCT)
        else -> setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.GM)
    },
    minKelvin = product?.minKelvin ?: 2700,
    maxKelvin = product?.maxKelvin ?: 6500,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddGcsyncScreen(
    product: ProductOption?,
    existing: List<LightDevice>,
    onBack: () -> Unit,
    onAdd: (LightDevice) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember(product) {
        mutableStateOf(product?.let { "影器 ${it.model}" } ?: "影器 GC")
    }
    var address by remember { mutableStateOf(randomGcsyncAddress()) }
    // 灯型决定特效上限：双色温/单色温只到 M12，彩色灯开放第二组 M21..M24。
    var colorCapable by remember(product) {
        mutableStateOf(product?.capabilities?.contains(Capability.HSI) ?: true)
    }
    var pairing by remember { mutableStateOf(false) }
    var pairMessage by remember { mutableStateOf<String?>(null) }
    val valid = address.replace(":", "").length == 6 && address.replace(":", "").all { it.isLetterOrDigit() }
    val duplicate = existing.any { it.address.equals(address.replace(":", ""), true) && it.address.isNotBlank() }

    OverlayScaffold(product?.let { "影器 " + it.model } ?: "影器（INKEE GC）", onBack) { modifier ->
        Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "影器用 BLE 广播单向遥控，灯不回读状态。配对流程：点「配对」开始广播 → 给灯断电再上电 → 10 秒内灯屏出现手机图标即成功（灯只认配对时写入的地址）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = address,
                onValueChange = { address = it.uppercase().filter { c -> c.isLetterOrDigit() || c == ':' }.take(7) },
                label = { Text("控制地址（3 字节，自动生成）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                isError = address.isNotEmpty() && !valid,
            )
            TextButton(onClick = { address = randomGcsyncAddress() }) { Text("重新生成") }
            // 型号表已经决定了特效应组和色温能力，只有老路径（没选型号）才需要手动指定。
            if (product == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = colorCapable, onCheckedChange = { colorCapable = it })
                    Text(
                        if (colorCapable) "彩色灯 · 全部 16 个特效" else "双色温/单色温 · 只到 M12",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            fun driverFor(clean: String): GcsyncDriver {
                val probe = LightDevice(
                    id = "pair:$clean",
                    name = name.ifBlank { "影器 GC $clean" },
                    brand = Brand.GCSYNC,
                    address = clean,
                    capabilities = setOf(Capability.BRIGHTNESS),
                )
                return GcsyncDriver(context, probe)
            }

            fun shot(label: String, block: suspend (GcsyncDriver) -> Unit) {
                val clean = address.replace(":", "").uppercase()
                pairMessage = null
                pairing = true
                scope.launch {
                    val driver = driverFor(clean)
                    try {
                        driver.connect()
                        block(driver)
                    } catch (e: Exception) {
                        pairMessage = "$label 失败：${e.message}"
                    } finally {
                        runCatching { driver.disconnect() }
                        pairing = false
                    }
                }
            }

            var bindDriver by remember { mutableStateOf<GcsyncDriver?>(null) }

            DisposableEffect(Unit) {
                onDispose {
                    bindDriver?.let { runCatching { it.shutdown() } }
                }
            }

            OutlinedButton(
                onClick = {
                    val clean = address.replace(":", "").uppercase()
                    val live = bindDriver
                    if (live != null) {
                        runCatching { live.shutdown() }
                        bindDriver = null
                        pairing = false
                        pairMessage = "已停止绑定广播"
                    } else {
                        pairing = true
                        pairMessage = null
                        scope.launch {
                            val driver = driverFor(clean)
                            try {
                                driver.connect()
                                driver.bindStart()
                                bindDriver = driver
                                pairMessage = "正在广播绑定帧（100ms 间隔）。现在把灯断电再上电，" +
                                    "灯屏出现手机图标即成功；60 秒后自动停。"
                                kotlinx.coroutines.delay(60_000)
                                if (bindDriver === driver) {
                                    runCatching { driver.shutdown() }
                                    bindDriver = null
                                    pairing = false
                                    pairMessage = "已自动停止广播。灯没反应就再点一次配对重试。"
                                }
                            } catch (e: Exception) {
                                pairMessage = "配对失败：${e.message}"
                                pairing = false
                                runCatching { driver.disconnect() }
                            }
                        }
                    }
                },
                enabled = valid && !duplicate,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (pairing) "停止广播（配对中…）" else "配对：开始广播，再给灯上电")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        shot("测试开灯") { driver ->
                            driver.setPower(true)
                            kotlinx.coroutines.delay(1_600)
                            pairMessage = "已发「开灯」帧，灯有反应说明地址正确"
                        }
                    },
                    enabled = valid && !pairing,
                    modifier = Modifier.weight(1f),
                ) { Text("测试开灯") }
                OutlinedButton(
                    onClick = {
                        shot("测试关灯") { driver ->
                            driver.setPower(false)
                            kotlinx.coroutines.delay(1_600)
                            pairMessage = "已发「关灯」帧，灯有反应说明地址正确"
                        }
                    },
                    enabled = valid && !pairing,
                    modifier = Modifier.weight(1f),
                ) { Text("测试关灯") }
            }
            pairMessage?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (duplicate) {
                Text("该地址已在清单", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = {
                    val clean = address.replace(":", "").uppercase()
                    onAdd(
                        LightDevice(
                            id = "custom:gcsync:$clean",
                            name = name.ifBlank { "影器 GC $clean" },
                            brand = Brand.GCSYNC,
                            address = clean,
                            // 选了产品型号就完全按型号表建（单色温没有 CCT），
                            // 没走型号表的老路径才用「彩色灯」开关判断。
                            capabilities = product?.capabilities ?: if (colorCapable) {
                                setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS)
                            } else {
                                setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS)
                            },
                            minKelvin = product?.minKelvin ?: 2700,
                            maxKelvin = product?.maxKelvin ?: 6500,
                        ),
                    )
                },
                enabled = valid && !duplicate,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("添加") }
        }
    }
}

/** 生成一个 3 字节控制地址（6 位 hex）。灯只认这个地址，不需要从灯上读。 */
private fun randomGcsyncAddress(): String {
    val bytes = ByteArray(3) { kotlin.random.Random.nextInt(256).toByte() }
    return bytes.joinToString("") { "%02X".format(it) }
}

/**
 * 设备管理：删除设备。
 *
 * 影器（GCSYNC）删除前必须先广播解绑帧（cmd 0x11）：灯里存着手机地址，
 * 只删 App 记录会让灯屏一直留着手机图标、且不再接受别的手机配对。
 * 解绑帧和绑定帧一样只在灯通电后 10 秒窗口内被接收，所以弹窗会提示用户先上电。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManageDevicesScreen(
    drivers: List<LightDriver>,
    onBack: () -> Unit,
    onRemove: (LightDevice) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<LightDevice?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }

    OverlayScaffold("设备管理", onBack) { modifier ->
        Column(modifier.padding(16.dp)) {
            Text(
                "删除设备会同时从群组、场景和快捷操作里移除它。影器（INKEE GC）删除前会先向灯广播解绑帧。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            note?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(10.dp))
            if (drivers.isEmpty()) {
                EmptyState(Icons.Rounded.Lightbulb, "清单里还没有设备")
            } else {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(drivers, key = { it.device.id }) { driver ->
                        val device = driver.device
                        val busy = busyId == device.id
                        GlassCard {
                            Row(
                                Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        device.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        device.brand.displayName +
                                            if (device.address.isNotBlank()) " · ${device.address}" else " · 未填写地址",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (busy) {
                                    Text(
                                        "解绑中…",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                    )
                                } else {
                                    IconButton(onClick = { note = null; pending = device }) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            "删除",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val target = pending
    if (target != null) {
        val isGcsync = target.brand == Brand.GCSYNC
        val hasAddress = target.address.isNotBlank()
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("删除 ${target.name}？") },
            text = {
                Text(
                    when {
                        isGcsync && hasAddress ->
                            "影器灯只在通电后 10 秒内接收解绑帧。请先把灯断电再上电，" +
                                "然后点「解绑并删除」：App 会广播解绑帧（cmd 0x11）约 2.5 秒，" +
                                "再删除本机记录。若灯不在上电窗口内，解绑不会被接收，" +
                                "可重新上电后再试或用官方 App 解绑。"
                        isGcsync ->
                            "这是内置预设，没有绑定地址，无法发送解绑帧。" +
                                "若灯上仍显示手机图标，请重新配对覆盖或用官方 App 解绑。仍要删除本机记录吗？"
                        else -> "将把这台设备从清单、群组、场景和快捷操作中移除。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = busyId == null,
                    onClick = {
                        pending = null
                        scope.launch {
                            busyId = target.id
                            note = null
                            var result: String? = null
                            if (isGcsync && hasAddress) {
                                val gc = drivers.filterIsInstance<GcsyncDriver>()
                                    .firstOrNull { it.device.id == target.id }
                                    ?: GcsyncDriver(context, target)
                                try {
                                    if (gc.connectionState.value !is ConnectionState.Connected) gc.connect()
                                    val state = gc.connectionState.value
                                    if (state is ConnectionState.Connected) {
                                        gc.unbind()
                                        result = "已广播解绑帧，${target.name} 已从清单删除"
                                    } else {
                                        val reason = (state as? ConnectionState.Failed)?.message ?: "蓝牙不可用"
                                        result = "无法启动广播（$reason），仅删除本机记录"
                                    }
                                } catch (e: Exception) {
                                    result = "解绑失败：${e.message ?: "未知错误"}，仅删除本机记录"
                                } finally {
                                    runCatching { gc.disconnect() }
                                }
                            }
                            onRemove(target)
                            note = result ?: "已删除 ${target.name}"
                            busyId = null
                        }
                    },
                ) { Text(if (isGcsync && hasAddress) "解绑并删除" else "删除") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NanlinkProvisionScreen(
    product: ProductOption?,
    drivers: List<LightDriver>,
    onBack: () -> Unit,
    onAdd: (LightDevice) -> Unit,
) {
    val context = LocalContext.current
    val stack = remember { NordicMeshStack.get(context) }
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var beacons by remember { mutableStateOf<List<NordicMeshStack.Beacon>>(emptyList()) }
    var known by remember { mutableStateOf<List<NordicMeshStack.Provisioned>>(emptyList()) }
    var provisioning by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun configure(address: String, name: String, uuid: java.util.UUID? = null, unicast: Int? = null) {
        scope.launch {
            provisioning = true
            error = null
            try {
                val remote = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
                    ?.getRemoteDevice(address)
                    ?: throw IllegalStateException("无法获取蓝牙设备")
                val node = if (uuid != null) {
                    stack.provision(remote, uuid)
                } else {
                    stack.configureNanlink(remote, requireNotNull(unicast))
                }
                onAdd(
                    LightDevice(
                        id = "custom:nanlink:" + node.unicastAddress,
                        name = product?.let { "南光 ${it.model}" } ?: "南光 $name",
                        brand = Brand.NANLINK,
                        address = address,
                        meshAddress = node.unicastAddress,
                        capabilities = product?.capabilities
                            ?: setOf(Capability.BRIGHTNESS, Capability.CCT),
                        minKelvin = product?.minKelvin ?: 2700,
                        maxKelvin = product?.maxKelvin ?: 6500,
                    ),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            } finally {
                provisioning = false
            }
        }
    }

    LaunchedEffect(provisioning) {
        while (provisioning) {
            step = stack.provisionStep
            delay(300)
        }
    }

    OverlayScaffold(product?.let { "南光 · ${it.model}" } ?: "南光（配网到 元火摄影箱）", onBack) { modifier ->
        Column(modifier.padding(16.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        scanning = true
                        error = null
                        try {
                            val scan = stack.scan(8_000)
                            beacons = scan.unprovisioned
                            known = scan.provisioned
                        } catch (e: Exception) {
                            error = e.message
                        } finally {
                            scanning = false
                        }
                    }
                },
                enabled = !scanning && !provisioning,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (scanning) "扫描中…（8 秒）" else "扫描南光灯具") }
            Text(
                "灯会加入元火摄影箱自己的 mesh 网络；加入后南光官方 App 将无法再控制它（除非重置重配）。" +
                    if (drivers.any { it.device.brand == Brand.NANLINK && it.device.meshAddress != null }) {
                        " 已配网设备可在设备页直接连接。"
                    } else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (provisioning) {
                Text("配网中：$step", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (known.isNotEmpty()) {
                    item { Text("已入网灯具", style = MaterialTheme.typography.titleSmall) }
                }
                items(known, key = { "k:" + it.address }) { node ->
                    GlassCard {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(node.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${node.address} · ${node.rssi} dBm · mesh 0x%04X".format(node.unicast),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                enabled = !scanning && !provisioning,
                                onClick = { configure(node.address, node.name, unicast = node.unicast) },
                            ) { Text("继续配置") }
                        }
                    }
                }
                if (beacons.isNotEmpty()) {
                    item { Text("未配网灯具", style = MaterialTheme.typography.titleSmall) }
                }
                items(beacons, key = { it.address }) { beacon ->
                    GlassCard {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(beacon.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${beacon.address} · ${beacon.rssi} dBm",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    beacon.uuid.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(
                                enabled = !scanning && !provisioning,
                                onClick = { configure(beacon.address, beacon.name, uuid = beacon.uuid) },
                            ) { Text("配网") }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VendorProvisionScreen(
    label: String,
    profile: NordicMeshStack.VendorProfile,
    brand: Brand,
    namePrefix: String,
    capabilities: Set<Capability>,
    onBack: () -> Unit,
    onAdd: (LightDevice) -> Unit,
) {
    val context = LocalContext.current
    val stack = remember { NordicMeshStack.get(context) }
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var beacons by remember { mutableStateOf<List<NordicMeshStack.Beacon>>(emptyList()) }
    var known by remember { mutableStateOf<List<NordicMeshStack.Provisioned>>(emptyList()) }
    var provisioning by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun configure(address: String, name: String, uuid: java.util.UUID? = null, unicast: Int? = null) {
        scope.launch {
            provisioning = true
            error = null
            try {
                val remote = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
                    ?.getRemoteDevice(address)
                    ?: throw IllegalStateException("无法获取蓝牙设备")
                val node = if (uuid != null) {
                    stack.provisionVendor(remote, uuid, profile)
                } else {
                    stack.configureVendor(remote, requireNotNull(unicast), profile)
                }
                onAdd(
                    LightDevice(
                        id = "custom:" + brand.name.lowercase() + ":" + node.unicastAddress,
                        name = "$namePrefix ${name.trim().ifEmpty { "灯具" }}".trim(),
                        brand = brand,
                        address = address,
                        meshAddress = node.unicastAddress,
                        capabilities = capabilities,
                        minKelvin = 2700,
                        maxKelvin = 6500,
                    ),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            } finally {
                provisioning = false
            }
        }
    }

    LaunchedEffect(provisioning) {
        while (provisioning) {
            step = stack.provisionStep
            delay(300)
        }
    }

    OverlayScaffold(label, onBack) { modifier ->
        Column(modifier.padding(16.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        scanning = true
                        error = null
                        try {
                            val scan = stack.scan(8_000)
                            beacons = scan.unprovisioned
                            known = scan.provisioned
                        } catch (e: Exception) {
                            error = e.message
                        } finally {
                            scanning = false
                        }
                    }
                },
                enabled = !scanning && !provisioning,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (scanning) "扫描中…（8 秒）" else "扫描附近 Mesh 灯具") }
            Text(
                "灯具会加入元火摄影箱自己的 mesh 网络（不导入厂商密钥）；加入后官方 App 将无法再控制它，除非重置重配。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (provisioning) {
                Text("配网中：$step", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (known.isNotEmpty()) {
                    item { Text("已入网灯具", style = MaterialTheme.typography.titleSmall) }
                }
                items(known, key = { "k:" + it.address }) { node ->
                    GlassCard {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(node.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${node.address} · ${node.rssi} dBm · mesh 0x%04X".format(node.unicast),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                enabled = !scanning && !provisioning,
                                onClick = { configure(node.address, node.name, unicast = node.unicast) },
                            ) { Text("继续配置") }
                        }
                    }
                }
                if (beacons.isNotEmpty()) {
                    item { Text("未配网灯具", style = MaterialTheme.typography.titleSmall) }
                }
                items(beacons, key = { it.address }) { beacon ->
                    GlassCard {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(beacon.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${beacon.address} · ${beacon.rssi} dBm",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                enabled = !scanning && !provisioning,
                                onClick = { configure(beacon.address, beacon.name, uuid = beacon.uuid) },
                            ) { Text("配网") }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MeshAddInfoScreen(option: BrandOption, onBack: () -> Unit) {
    OverlayScaffold(option.label, onBack) { modifier ->
        Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(option.label, style = MaterialTheme.typography.titleLarge)
            Text(option.hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "该品牌使用 SIG Mesh，添加设备需要配网或导入网络密钥/节点信息，这部分还没有移植。" +
                    "协议帧已经实现（见元火摄影箱驱动），等补上配网流程后即可在这里添加。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

