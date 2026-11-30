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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.data.DeviceAction
import com.zerok.lighthub.data.DeviceGroup
import com.zerok.lighthub.data.HomeRepository
import com.zerok.lighthub.data.Scene
import com.zerok.lighthub.data.Shortcut
import com.zerok.lighthub.mesh.nordic.NordicMeshStack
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
    data class AddBrand(val option: BrandOption) : Overlay
}

private data class BrandOption(val label: String, val brand: Brand, val hint: String)

private val BRAND_OPTIONS = listOf(
    BrandOption("南光", Brand.NANLINK, "NANLINK · SIG Mesh"),
    BrandOption("轻装时代/利亚迪", Brand.LTF, "LTF / LYD · 蓝牙直连"),
    BrandOption("过曝", Brand.SJTY, "BSC Link · 蓝牙直连"),
    BrandOption("amaran", Brand.AMARAN, "Sidus Mesh"),
    BrandOption("影器", Brand.GCSYNC, "INKEE GC · 广播遥控"),
    BrandOption("神牛", Brand.GODOX, "Godox · SIG Mesh"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    drivers: List<LightDriver>,
    home: HomeRepository,
    onOpen: (LightDriver) -> Unit,
    onAddDevice: (LightDevice) -> Unit,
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

            Overlay.AddDevice -> BrandPickerScreen(
                onBack = back,
                onPick = { option -> overlay = Overlay.AddBrand(option) },
            )

            is Overlay.AddBrand -> when (current.option.brand) {
                Brand.LTF, Brand.SJTY -> ScanAddScreen(
                    option = current.option,
                    existing = drivers.map { it.device },
                    onBack = { overlay = Overlay.AddDevice },
                    onAdd = { device ->
                        onAddDevice(device)
                        message = "已添加 ${device.name}"
                        overlay = null
                    },
                )

                Brand.GCSYNC -> AddGcsyncScreen(
                    existing = drivers.map { it.device },
                    onBack = { overlay = Overlay.AddDevice },
                    onAdd = { device ->
                        onAddDevice(device)
                        message = "已添加 ${device.name}"
                        overlay = null
                    },
                )

                Brand.NANLINK -> NanlinkProvisionScreen(
                    drivers = drivers,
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
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("元火摄影箱", style = MaterialTheme.typography.headlineMedium) },
                    actions = {
                        Box {
                            IconButton(onClick = {
                                when (tab) {
                                    0 -> menuOpen = true
                                    1 -> overlay = Overlay.NewScene
                                    else -> overlay = Overlay.NewShortcut
                                }
                            }) { Icon(Icons.Default.Add, contentDescription = "添加") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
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
                TabRow(selectedTabIndex = tab) {
                    listOf(TITLE_DEVICES, TITLE_SCENES, TITLE_SHORTCUTS).forEachIndexed { index, label ->
                        Tab(selected = tab == index, onClick = { tab = index }, text = { Text(label) })
                    }
                }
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

            message?.let {
                Text(
                    text = it,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.inverseSurface)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.inverseOnSurface,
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
        Text("还没有设备，点右上角 + 添加", Modifier.fillMaxSize().padding(24.dp))
        return
    }
    val visible = drivers.filterNot {
        it.device.brand == Brand.NANLINK && it.device.meshAddress == null
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(12.dp),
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

    Card(onClick = {
        if (online) onOpen(driver) else scope.launch {
            driver.connect()
            if (driver.connectionState.value is ConnectionState.Connected) onOpen(driver)
        }
    }) {
        Column(Modifier.padding(12.dp)) {
            Text(
                driver.device.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                driver.device.brand.displayName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                when (connection) {
                    is ConnectionState.Connected -> "已连接"
                    is ConnectionState.Connecting -> "连接中…"
                    is ConnectionState.Failed -> "失败：${(connection as ConnectionState.Failed).message}"
                    else -> "未连接"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (connection is ConnectionState.Failed) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${(state.brightness ?: 0) / 10}%",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = state.power == PowerState.ON,
                    enabled = online,
                    onCheckedChange = { on -> scope.launch { runCatching { driver.setPower(on) } } },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = connection !is ConnectionState.Connecting,
                    onClick = {
                        scope.launch {
                            if (online) driver.disconnect() else driver.connect()
                        }
                    },
                ) { Text(if (online) "断开" else "连接") }
            }
        }
    }
}

@Composable
private fun GroupCard(group: DeviceGroup, drivers: List<LightDriver>, onToggle: (Boolean) -> Unit) {
    val members = remember(group, drivers) { drivers.filter { it.device.id in group.deviceIds } }
    val states = members.map { it.state.collectAsState() }
    val anyOn = states.any { it.value.power == PowerState.ON }
    val scope = rememberCoroutineScope()

    Card {
        Column(Modifier.padding(12.dp)) {
            Text(group.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${group.deviceIds.size} 设备", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("群组开关", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Switch(checked = anyOn, onCheckedChange = { on -> scope.launch { onToggle(on) } })
            }
        }
    }
}

@Composable
private fun PlansTab(
    empty: String,
    plans: List<Pair<String, Int>>,
    onApply: (Int) -> Unit,
    onDelete: (Int) -> Unit,
) {
    if (plans.isEmpty()) {
        Text(empty, Modifier.fillMaxSize().padding(24.dp))
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(plans.indices.toList(), key = { plans[it].first + it }) { index ->
            val (name, count) = plans[index]
            Card(onClick = { onApply(index) }) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.titleMedium)
                        Text("$count 台设备", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onDelete(index) }) { Icon(Icons.Default.Delete, contentDescription = "删除") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OverlayScaffold(title: String, onBack: () -> Unit, content: @Composable (Modifier) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "返回") } },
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
    Card(onClick = onToggle) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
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
        Slider(
            value = (action.brightness ?: 0) / 10f,
            onValueChange = { onChange(action.copy(brightness = (it * 10).toInt())) },
            valueRange = 0f..100f,
        )
        if (driver.device.supports(Capability.CCT)) {
            Row {
                Text("色温", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text("${action.kelvin ?: driver.device.minKelvin}K", style = MaterialTheme.typography.labelMedium)
            }
            Slider(
                value = (action.kelvin ?: driver.device.minKelvin).toFloat(),
                onValueChange = { onChange(action.copy(kelvin = (it / 100).toInt() * 100)) },
                valueRange = driver.device.minKelvin.toFloat()..driver.device.maxKelvin.toFloat(),
                steps = ((driver.device.maxKelvin - driver.device.minKelvin) / 100 - 1).coerceAtLeast(0),
            )
        }
        if (driver.device.supports(Capability.EFFECTS)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EffectType.entries.forEach { effect ->
                    FilterChip(
                        selected = action.effect == effect,
                        onClick = { onChange(action.copy(effect = if (action.effect == effect) null else effect)) },
                        label = { Text(effect.label, style = MaterialTheme.typography.labelSmall) },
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
                Card(onClick = { onPick(option) }) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(option.label, style = MaterialTheme.typography.titleMedium)
                            Text(option.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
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

    val hint = when (option.brand) {
        Brand.LTF -> "扫描名称为 LTF_MWRGB / LYD_MWRGB 的灯具"
        else -> "扫描名称以 BF / BSC 开头的灯具"
    }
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
                    Card {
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
                                TextButton(onClick = { onAdd(scanDeviceFor(found, option.brand)) }) { Text("添加") }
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
    else -> false
}

private fun scanDeviceFor(found: DiscoveredDevice, brand: Brand): LightDevice = LightDevice(
    id = "custom:" + brand.name.lowercase() + ":" + found.address,
    name = found.name,
    brand = brand,
    address = found.address,
    capabilities = when (brand) {
        Brand.LTF -> setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.EFFECTS)
        else -> setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.GM)
    },
    minKelvin = 2700,
    maxKelvin = 6500,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddGcsyncScreen(existing: List<LightDevice>, onBack: () -> Unit, onAdd: (LightDevice) -> Unit) {
    var name by remember { mutableStateOf("影器 GC") }
    var address by remember { mutableStateOf("") }
    val valid = address.replace(":", "").length == 6 && address.replace(":", "").all { it.isLetterOrDigit() }
    val duplicate = existing.any { it.address.equals(address.replace(":", ""), true) && it.address.isNotBlank() }

    OverlayScaffold("影器（INKEE GC）", onBack) { modifier ->
        Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "影器使用广播遥控，需要在灯上查到 3 字节地址（6 位十六进制，如 1A2B3C）",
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
                label = { Text("地址（6 位 hex）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                isError = address.isNotEmpty() && !valid,
            )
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
                            capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT, Capability.HSI),
                            minKelvin = 2700,
                            maxKelvin = 8500,
                        ),
                    )
                },
                enabled = valid && !duplicate,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("添加") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NanlinkProvisionScreen(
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
                        name = "南光 $name",
                        brand = Brand.NANLINK,
                        address = address,
                        meshAddress = node.unicastAddress,
                        capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT),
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

    OverlayScaffold("南光（配网到 元火摄影箱）", onBack) { modifier ->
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
                    Card {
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
                    Card {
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

