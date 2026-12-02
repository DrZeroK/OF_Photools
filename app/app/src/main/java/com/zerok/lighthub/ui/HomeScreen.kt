package com.zerok.lighthub.ui

import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import android.os.Build
import android.text.format.Formatter
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.Boxes
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CopyPlus
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Gamepad2
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.LayoutList
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.Nfc
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Unlink
import com.composables.icons.lucide.User
import com.composables.icons.lucide.Zap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import com.zerok.lighthub.R
import com.zerok.lighthub.BuildConfig
import com.zerok.lighthub.ui.theme.AppearanceMode
import com.zerok.lighthub.ui.theme.LocalBackdrop
import androidx.compose.runtime.CompositionLocalProvider
import com.zerok.lighthub.ui.theme.Wallpaper
import com.zerok.lighthub.ui.theme.glassSurface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.zerok.lighthub.ui.theme.LocalDarkAppearance
import com.zerok.lighthub.ui.theme.SegmentedControl
import com.zerok.lighthub.ui.theme.Fill1
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.zerok.lighthub.ui.theme.LevelBar
import com.zerok.lighthub.ui.theme.LevelRing
import com.zerok.lighthub.ui.theme.SecondaryLabel
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import com.zerok.lighthub.ui.theme.TextButton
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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import com.zerok.lighthub.ui.theme.Capsule
import com.zerok.lighthub.ui.theme.glass
import com.zerok.lighthub.ui.theme.GlassSlider
import com.zerok.lighthub.ui.theme.GlassStyle
import com.zerok.lighthub.ui.theme.MenuShape
import com.zerok.lighthub.ui.theme.MenuContainer
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import com.zerok.lighthub.ui.theme.PushHost
import com.zerok.lighthub.ui.theme.iosBouncy
import com.zerok.lighthub.ui.theme.iosSpring
import com.zerok.lighthub.ui.theme.siblingTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zerok.lighthub.ble.BleClient
import com.zerok.lighthub.ble.DiscoveredDevice
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.Capability
import com.zerok.lighthub.core.model.ConnectionState
import com.zerok.lighthub.core.model.LightDevice
import com.zerok.lighthub.core.model.LightMode
import com.zerok.lighthub.core.model.LightState
import com.zerok.lighthub.core.model.LydAddress
import com.zerok.lighthub.core.model.PowerState
import com.zerok.lighthub.core.model.ProductCatalog
import com.zerok.lighthub.core.model.ProductOption
import com.zerok.lighthub.core.model.Spot
import com.zerok.lighthub.core.model.availableEffects
import com.zerok.lighthub.core.model.currentLydModel
import com.zerok.lighthub.map.MapCache
import com.zerok.lighthub.map.PlaceMapSession
import com.zerok.lighthub.data.DeviceAction
import com.zerok.lighthub.data.DeviceGroup
import com.zerok.lighthub.data.HomeRepository
import com.zerok.lighthub.data.Scene
import com.zerok.lighthub.data.Shortcut
import com.zerok.lighthub.data.Plan
import com.zerok.lighthub.data.reorderedBy
import com.zerok.lighthub.data.places.PlaceRepository
import com.zerok.lighthub.ui.places.PlacesScreen
import com.zerok.lighthub.ui.places.SpotEditorScreen
import com.zerok.lighthub.driver.elfin.ElfinBroadcastDriver
import com.zerok.lighthub.driver.elfin.WftxFrame
import com.zerok.lighthub.driver.gcsync.GcsyncDriver
import com.zerok.lighthub.driver.ltf.LydFrame
import com.zerok.lighthub.mesh.nordic.NordicMeshStack
import com.zerok.lighthub.ui.theme.Accent
import com.zerok.lighthub.ui.theme.Fill2
import com.zerok.lighthub.ui.theme.SurfaceCard
import com.zerok.lighthub.ui.theme.ChoiceChip
import com.zerok.lighthub.ui.theme.NavIconButton
import com.zerok.lighthub.ui.theme.BarSlider
import com.zerok.lighthub.ui.theme.IosButton
import com.zerok.lighthub.ui.theme.IosGreen
import com.zerok.lighthub.ui.theme.IosSecondaryButton
import com.zerok.lighthub.ui.theme.IosSwitch
import com.zerok.lighthub.ui.theme.IosTextField
import com.zerok.lighthub.ui.theme.LovelyTokens
import com.zerok.lighthub.ui.theme.transparentTopBarColors
import com.zerok.lighthub.ui.theme.pageFill
import com.zerok.lighthub.ui.theme.pressable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TITLE_DEVICES = "设备"
private val HomeGutter = 16.dp
private val HomeCardShape = RoundedCornerShape(20.dp)
private const val TITLE_SCENES = "场景"
private const val TITLE_SHORTCUTS = "快捷操作"

/** 快捷操作里新建一条动作时用的亮度默认值（0..1000）：单向广播设备读不到当前亮度。 */
private const val DEFAULT_BRIGHTNESS = 1_000

private sealed interface Overlay {
    data object NewGroup : Overlay
    /** [scene] null = 新建。 */
    data class EditScene(val scene: Scene?) : Overlay

    /** [shortcut] null = 新建；[sceneId] 非空时只列该场景的设备，存为该场景的快捷操作。 */
    data class EditShortcut(val shortcut: Shortcut?, val sceneId: String?) : Overlay
    data object AddDevice : Overlay
    data object ManageDevices : Overlay
    data object Settings : Overlay

    /** 新建 / 编辑拍摄点位（地点页长按地图或点 + 进入）。 */
    data class EditSpot(val draft: Spot, val isNew: Boolean) : Overlay

    /** 品牌已选定（[product] 可为空 = 该品牌没有型号表），进入配网 / 扫描。 */
    data class AddBrand(val option: BrandOption, val product: ProductOption? = null) : Overlay

    /** 品牌已选定、还没选产品（只有该品牌有多个型号时才走这一步）。 */
    data class AddProduct(val option: BrandOption) : Overlay
}

/**
 * 打开的场景页。放在 HomeScreen 外面：从场景页点进设备控制页时 HomeScreen 会离开组合，
 * 回来后应仍停在该场景（同 PlaceMapSession 的做法）。
 */
private object SceneSession {
    var sceneId by mutableStateOf<String?>(null)
    var tab by mutableStateOf(0)
}

/** The scene's devices, in the scene's own order. */
private fun sceneDrivers(scene: Scene?, drivers: List<LightDriver>): List<LightDriver> =
    scene?.actions.orEmpty().mapNotNull { a -> drivers.firstOrNull { it.device.id == a.deviceId } }

private fun LightDriver.snapshot(): DeviceAction {
    val s = state.value
    return DeviceAction(
        deviceId = device.id,
        power = s.power == PowerState.ON,
        brightness = s.brightness,
        kelvin = s.kelvin,
        effect = s.effect,
    )
}

/** Navigation depth, so going from 产品型号 back to 品牌 plays as a pop, not a push. */
private val Overlay?.depth: Int
    get() = when (this) {
        null -> 0
        is Overlay.AddProduct -> 2
        is Overlay.AddBrand -> 3
        else -> 1
    }

private data class BrandOption(val label: String, val brand: Brand, val hint: String)

private val BRAND_OPTIONS = listOf(
    BrandOption("南光", Brand.NANLINK, "NANLINK · SIG Mesh"),
    BrandOption("轻装时代/利亚迪", Brand.LTF, "LTF / LYD · MODE1 直连 / MODE2 广播"),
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
    BrandOption("智能精灵", Brand.ELFIN, "ELFIN · WFTX 广播遥控（实验）"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    drivers: List<LightDriver>,
    home: HomeRepository,
    places: PlaceRepository,
    appearance: AppearanceMode,
    onAppearanceChange: (AppearanceMode) -> Unit,
    onOpen: (LightDriver) -> Unit,
    onAddDevice: (LightDevice) -> Unit,
    onRemoveDevice: (LightDevice) -> Unit,
    onRenameDevice: (LightDevice, String) -> Unit,
    onReorderDevices: (List<String>) -> Unit,
) {
    val groups by home.groups.collectAsState()
    val scenes by home.scenes.collectAsState()
    val shortcuts by home.shortcuts.collectAsState()
    val scope = rememberCoroutineScope()

    var tab by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // Bottom bar: 0 灯光控制, 1 地点推荐, 2 我的. Declared before the overlay return so it survives overlays.
    var section by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var placesOpened by remember { mutableStateOf(false) }
    var placesPrewarmed by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val prewarmContext = LocalContext.current

    LaunchedEffect(section, overlay, placesOpened) {
        if (Build.VERSION.SDK_INT >= 34 && BuildConfig.AMAP_KEY.isNotBlank() &&
            section == 0 && overlay == null && !placesOpened && !placesPrewarmed
        ) {
            delay(650)
            PlaceMapSession.restore(prewarmContext)
            placesPrewarmed = PlaceMapSession.camera != null
        }
    }

    LaunchedEffect(message) {
        if (message != null) {
            delay(2_000)
            message = null
        }
    }

    // Measured tab-bar height: the places map lives under every page and must end where the bar starts.
    var barHeight by remember { mutableStateOf(0.dp) }
    Box(Modifier.fillMaxSize()) {
    // The map sits outside the overlay host: inside it, opening a sub-page such as 设置 disposed the map and
    // coming back rebuilt it, black until its first frame.
    if (placesOpened || placesPrewarmed) {
        // Controls keep clear of the status bar and the tab bar; the map itself runs under both, as in 高德地图.
        val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Box(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = barHeight).consumeWindowInsets(WindowInsets.navigationBars)) {
            run {
                // Places pages paint their own opaque background, so glass there has no picture to frost.
                CompositionLocalProvider(LocalBackdrop provides null) {
                    PlacesScreen(
                        places = places,
                        scenes = scenes,
                        active = section == 1,
                        prewarm = placesPrewarmed && !placesOpened && section == 0,
                        bleedTop = statusBar,
                        bleedBottom = barHeight,
                        onNewSpot = { draft -> overlay = Overlay.EditSpot(draft, isNew = true) },
                        onEditSpot = { spot -> overlay = Overlay.EditSpot(spot, isNew = false) },
                        onApplyScene = { scene ->
                            scope.launch {
                                val applied = home.apply(scene.actions, drivers)
                                message = "已按点位布光：${scene.name}（$applied 台）"
                            }
                        },
                    )
                }
            }
        }
    }

    // iOS push / pop between the home page and its sub-pages.

        val context = LocalContext.current
        val prefs = remember(context) { context.getSharedPreferences("home_ui", android.content.Context.MODE_PRIVATE) }
        var sort by remember { mutableStateOf(DeviceSort.entries.getOrElse(prefs.getInt("sort", 0)) { DeviceSort.ADDED }) }
        var grid by remember { mutableStateOf(prefs.getBoolean("grid", false)) }
        var sortOpen by remember { mutableStateOf(false) }
        // Current name + what to do with the new one; shared by devices, scenes and shortcuts.
        var renaming by remember { mutableStateOf<Pair<String, (String) -> Unit>?>(null) }
        var deleting by remember { mutableStateOf<LightDevice?>(null) }
        val applyActions: (List<DeviceAction>) -> Unit = { actions -> scope.launch { home.apply(actions, drivers) } }
        // Back walks to 灯光控制 › 设备 first; from there the activity sends the app to the background.
        BackHandler(enabled = section != 0 || tab != 0) { if (section != 0) section = 0 else tab = 0 }

        val openScene = scenes.firstOrNull { it.id == SceneSession.sceneId }?.takeIf { section == 0 }
        BackHandler(enabled = openScene != null) { SceneSession.sceneId = null }
        val useCustomOrder = {
            if (sort != DeviceSort.ADDED) {
                sort = DeviceSort.ADDED
                prefs.edit().putInt("sort", sort.ordinal).apply()
            }
        }
        val applyScene: (Scene) -> Unit = { scene ->
            scope.launch {
                val applied = home.apply(scene.actions, drivers)
                message = "已应用场景：${scene.name}（$applied 台）"
            }
        }
        val deleteScene: (Scene) -> Unit = { scene ->
            home.removeScene(scene.id)
            places.clearSceneRef(scene.id)
            message = "已删除场景 ${scene.name}"
        }

        val dark = LocalDarkAppearance.current
        // Measured tab-bar height: the places map lives under every page and must end where the bar starts.
        val density = LocalDensity.current
        Box(Modifier.fillMaxSize()) {
        // iOS push into a scene: like hidesBottomBarWhenPushed, the scene page covers the tab bar too.
        PushHost(
            target = openScene?.id,
            isForward = { _, to -> to != null },
            label = "scene",
            pageBackground = { it != null },
        ) { sceneId ->
                    // Re-derived from the animated state so the outgoing page keeps showing what it showed.
                    @Suppress("NAME_SHADOWING")
                    val openScene = scenes.firstOrNull { it.id == sceneId }
                    // 0 设备, 1 场景, 2 快捷操作, 4 我的; the scene page shows only 设备 / 快捷操作.
                    val page = if (openScene != null) (if (SceneSession.tab == 0) 0 else 2) else if (section == 0) tab else section + 2
                    val shownDrivers = remember(openScene, drivers) { if (openScene == null) drivers else sceneDrivers(openScene, drivers) }
                    val shownShortcuts = remember(openScene, shortcuts) { shortcuts.filter { it.sceneId == openScene?.id } }
                    val pageBackground = if ((section == 0 || openScene != null) && LocalBackdrop.current == null) {
                        Modifier.homeBackground(dark)
                    } else {
                        Modifier
                    }
                    Column(Modifier.fillMaxSize().then(pageBackground).statusBarsPadding()) {
                    // The bottom bar owns the navigation-bar inset; screens below must not pad for it again.
                    Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars)) {
                    if (section != 1 || openScene != null) {
                    Column(Modifier.fillMaxSize()) {
                        if (openScene != null) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NavIconButton(Lucide.ChevronLeft, "返回", { SceneSession.sceneId = null })
                                Text(
                                    openScene.name,
                                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 32.sp, lineHeight = 40.sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                                )
                                CardMenu { close ->
                                    DropdownMenuItem(
                                        text = { Text("应用场景") },
                                        leadingIcon = { Icon(Lucide.Sparkles, null) },
                                        onClick = { close(); applyScene(openScene) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("保存当前灯光到场景") },
                                        leadingIcon = { Icon(Lucide.Check, null) },
                                        onClick = {
                                            close()
                                            val now = openScene.actions.map { a ->
                                                drivers.firstOrNull { it.device.id == a.deviceId }?.snapshot() ?: a
                                            }
                                            home.updateScene(openScene.copy(actions = now))
                                            message = "已保存 ${openScene.name} 的当前灯光"
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("重命名") },
                                        leadingIcon = { Icon(Lucide.Pencil, null) },
                                        onClick = {
                                            close()
                                            renaming = openScene.name to { n -> home.updateScene(openScene.copy(name = n)) }
                                        },
                                    )
                                }
                            }
                        }
                        if (section == 0) {
                            if (openScene == null) {
                                Text(
                                    "元火摄影箱",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 32.sp, lineHeight = 40.sp),
                                    modifier = Modifier.padding(start = HomeGutter, end = HomeGutter, top = 16.dp, bottom = 8.dp),
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(start = HomeGutter, end = 12.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (openScene != null) {
                                    TopTabs(
                                        listOf(TITLE_DEVICES, TITLE_SHORTCUTS),
                                        SceneSession.tab,
                                        { SceneSession.tab = it },
                                        Modifier.weight(1f),
                                    )
                                } else {
                                    TopTabs(
                                        listOf(TITLE_DEVICES, TITLE_SCENES, TITLE_SHORTCUTS),
                                        tab,
                                        { tab = it },
                                        Modifier.weight(1f),
                                    )
                                }
                                if (page == 0) {
                                    Box {
                                        NavIconButton(Lucide.ArrowUpDown, "排序", { sortOpen = true }, size = 48.dp, tint = MaterialTheme.colorScheme.onSurface)
                                        DropdownMenu(
                                            expanded = sortOpen,
                                            onDismissRequest = { sortOpen = false },
                                            shape = MenuShape,
                                            containerColor = MenuContainer,
                                        ) {
                                            DeviceSort.entries.forEach { option ->
                                                DropdownMenuItem(
                                                    text = { Text(option.label) },
                                                    trailingIcon = { if (option == sort) Icon(Lucide.Check, null, tint = Accent) },
                                                    onClick = {
                                                        sort = option
                                                        prefs.edit().putInt("sort", option.ordinal).apply()
                                                        sortOpen = false
                                                    },
                                                )
                                            }
                                        }
                                    }
                                    NavIconButton(
                                        if (grid) Lucide.LayoutGrid else Lucide.LayoutList,
                                        if (grid) "切换为列表" else "切换为方块",
                                        {
                                            grid = !grid
                                            prefs.edit().putBoolean("grid", grid).apply()
                                        },
                                        size = 48.dp,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Box {
                                    Box(
                                        Modifier
                                            .size(48.dp)
                                            .pressable {
                                                when {
                                                    openScene != null && page == 0 -> overlay = Overlay.EditScene(openScene)
                                                    page == 0 -> menuOpen = true
                                                    page == 1 -> overlay = Overlay.EditScene(null)
                                                    else -> overlay = Overlay.EditShortcut(null, openScene?.id)
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(Modifier.size(38.dp).background(Accent, CircleShape), contentAlignment = Alignment.Center) {
                                            Icon(Lucide.Plus, "添加", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimary)
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = menuOpen,
                                        onDismissRequest = { menuOpen = false },
                                        shape = MenuShape,
                                        containerColor = MenuContainer,
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("添加新设备") },
                                            leadingIcon = { Icon(Lucide.Plus, null) },
                                            onClick = { menuOpen = false; overlay = Overlay.AddDevice },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("新增控制器") },
                                            leadingIcon = { Icon(Lucide.Gamepad2, null) },
                                            onClick = { menuOpen = false; message = "控制器导入暂未实现" },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("设备管理") },
                                            leadingIcon = { Icon(Lucide.Trash2, null) },
                                            onClick = { menuOpen = false; overlay = Overlay.ManageDevices },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("NFC 添加设备") },
                                            leadingIcon = { Icon(Lucide.Nfc, null) },
                                            onClick = { menuOpen = false; message = "NFC 配对暂未实现" },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("创建群组") },
                                            leadingIcon = { Icon(Lucide.CopyPlus, null) },
                                            onClick = { menuOpen = false; overlay = Overlay.NewGroup },
                                        )
                                    }
                                }
                            }
                        }
                        AnimatedContent(
                            targetState = page,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            transitionSpec = {
                                if (initialState <= 2 && targetState <= 2) {
                                    siblingTransition<Int> { from, to -> to > from }.invoke(this)
                                } else {
                                    EnterTransition.None togetherWith ExitTransition.None
                                }
                            },
                            label = "tab",
                        ) { page ->
                            when (page) {
                                0 -> DevicesTab(
                                    drivers = shownDrivers,
                                    groups = if (openScene == null) groups else emptyList(),
                                    grid = grid,
                                    sort = sort,
                                    empty = if (openScene == null) "还没有设备，点右上角 + 添加" else "场景里还没有设备，点右上角 + 选择",
                                    onOpen = onOpen,
                                    applyActions = applyActions,
                                    onRename = { device -> renaming = device.name to { n -> onRenameDevice(device, n) } },
                                    onDelete = { device ->
                                        // 场景里的「移除」只改该场景的动作列表，不动全局设备清单。
                                        if (openScene == null) {
                                            deleting = device
                                        } else {
                                            home.updateScene(
                                                openScene.copy(actions = openScene.actions.filterNot { it.deviceId == device.id }),
                                            )
                                            message = "已从场景移除 ${device.name}"
                                        }
                                    },
                                    deleteLabel = if (openScene == null) "删除" else "移除",
                                    onDeleteGroup = { group ->
                                        home.removeGroup(group.id)
                                        message = "已删除群组 ${group.name}"
                                    },
                                    onReorderDevices = { ids ->
                                        useCustomOrder()
                                        if (openScene == null) {
                                            onReorderDevices(ids)
                                        } else {
                                            home.updateScene(openScene.copy(actions = openScene.actions.reorderedBy(ids) { it.deviceId }))
                                        }
                                    },
                                    onReorderGroups = { ids -> useCustomOrder(); home.reorderGroups(ids) },
                                )

                                1 -> PlansTab(
                                    icon = Lucide.Sparkles,
                                    empty = "还没有场景，点右上角 + 新建",
                                    hint = "轻点打开",
                                    plans = scenes,
                                    onClick = { scene ->
                                        SceneSession.sceneId = scene.id
                                        SceneSession.tab = 0
                                    },
                                    onApply = applyScene,
                                    onEdit = { overlay = Overlay.EditScene(it) },
                                    onRename = { scene -> renaming = scene.name to { n -> home.updateScene(scene.copy(name = n)) } },
                                    onDelete = deleteScene,
                                    onReorder = home::reorderScenes,
                                )

                                2 -> PlansTab(
                                    icon = Lucide.Zap,
                                    empty = "还没有快捷操作，点右上角 + 新建",
                                    hint = "轻点执行",
                                    plans = shownShortcuts,
                                    onClick = { shortcut ->
                                        scope.launch {
                                            val applied = home.apply(shortcut.actions, drivers)
                                            message = "已执行：${shortcut.name}（$applied 台）"
                                        }
                                    },
                                    onEdit = { overlay = Overlay.EditShortcut(it, it.sceneId) },
                                    onRename = { s -> renaming = s.name to { n -> home.updateShortcut(s.copy(name = n)) } },
                                    onDelete = { home.removeShortcut(it.id) },
                                    onReorder = home::reorderShortcuts,
                                )

                                4 -> MineTab(
                                    devices = drivers.map { it.device },
                                    deviceCount = drivers.size,
                                    onlineCount = drivers.count { it.connectionState.value is ConnectionState.Connected },
                                    appearance = appearance,
                                    onAppearanceChange = onAppearanceChange,
                                    onManageDevices = { overlay = Overlay.ManageDevices },
                                    onSettings = { overlay = Overlay.Settings },
                                )

                                else -> Unit
                            }
                        }
                    }
                    }
                    }
                    if (openScene == null) {
                        // Over the map the bar has no wallpaper behind it to show.
                        CompositionLocalProvider(LocalBackdrop provides LocalBackdrop.current.takeIf { section != 1 }) {
                            BottomBar(
                                selected = section,
                                modifier = Modifier.onSizeChanged { barHeight = with(density) { it.height.toDp() } },
                            ) {
                                if (it == 1) placesOpened = true
                                section = it
                            }
                        }
                    }
                    }
        }

        Toast(
            message = message,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = (if (openScene == null) barHeight else 0.dp) + 24.dp, start = 16.dp, end = 16.dp)
                .navigationBarsPadding(),
        )
        }

        renaming?.let { target ->
            val (name, apply) = target
            var text by remember(target) { mutableStateOf(name) }
            AlertDialog(
                onDismissRequest = { renaming = null },
                title = { Text("重命名") },
                text = { IosTextField(text, { text = it.take(24) }, Modifier.fillMaxWidth()) },
                confirmButton = {
                    TextButton(
                        enabled = text.isNotBlank(),
                        onClick = {
                            apply(text.trim())
                            renaming = null
                        },
                    ) { Text("完成") }
                },
                dismissButton = { TextButton(onClick = { renaming = null }) { Text("取消") } },
            )
        }

        deleting?.let { device ->
            DeleteDeviceDialog(
                target = device,
                onDismiss = { deleting = null },
                onRemove = onRemoveDevice,
                onResult = { message = it },
            )
        }

    PushHost(
        target = overlay,
        isForward = { from, to -> to.depth >= from.depth },
        label = "overlay",
        // The overlay pages carry their own pageFill wrapper; leaving the host background off keeps the
        // page layer translucent enough that the retained home below is never culled.
        pageBackground = { false },
    ) { current ->
        if (current != null) {
            Box(Modifier.fillMaxSize().pageFill()) {
                val back = { overlay = null }
                // Fallback for overlays without OverlayScaffold (spot editor); OverlayScaffold's own handler wins.
                BackHandler(onBack = back)
                when (current) {
                    Overlay.NewGroup -> NewGroupScreen(
                        drivers = drivers,
                        onBack = back,
                        onSave = { name, ids ->
                            home.addGroup(DeviceGroup(name = name, deviceIds = ids))
                            overlay = null
                        },
                    )
    
                    is Overlay.EditScene -> NewSceneScreen(
                        drivers = drivers,
                        groups = groups,
                        initial = current.scene,
                        onBack = back,
                        onSave = { name, ids ->
                            // Kept devices keep their captured settings; newly added ones capture what they show now.
                            val kept = current.scene?.actions.orEmpty().filter { it.deviceId in ids }
                            val added = drivers.filter { d -> d.device.id in ids && kept.none { it.deviceId == d.device.id } }
                            val actions = kept + added.map { it.snapshot() }
                            if (current.scene == null) {
                                home.addScene(Scene(name = name, actions = actions))
                            } else {
                                home.updateScene(current.scene.copy(name = name, actions = actions))
                            }
                            overlay = null
                        },
                    )
    
                    is Overlay.EditShortcut -> NewShortcutScreen(
                        drivers = current.sceneId?.let { id -> sceneDrivers(scenes.firstOrNull { it.id == id }, drivers) } ?: drivers,
                        initial = current.shortcut,
                        onBack = back,
                        onSave = { name, actions ->
                            if (current.shortcut == null) {
                                home.addShortcut(Shortcut(name = name, actions = actions, sceneId = current.sceneId))
                            } else {
                                home.updateShortcut(current.shortcut.copy(name = name, actions = actions))
                            }
                            overlay = null
                        },
                    )
    
                    is Overlay.EditSpot -> SpotEditorScreen(
                        spot = current.draft,
                        places = places,
                        scenes = scenes,
                        isNew = current.isNew,
                        onBack = back,
                        onSave = { spot ->
                            // 存不进去（到上限）就留在编辑页，由编辑页提示，不能报「已标注」
                            places.upsert(spot).also { saved ->
                                if (saved) {
                                    // 回来时直接选中刚存下的点位，省得在地图上再找一遍
                                    PlaceMapSession.selectedId = spot.id
                                    overlay = null
                                    message = if (current.isNew) "已标注 ${spot.name}" else "已更新 ${spot.name}"
                                }
                            }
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
    
                    Overlay.Settings -> SettingsScreen(onBack = back)
    
                    Overlay.AddDevice -> BrandPickerScreen(
                        onBack = back,
                        onPick = { option ->
                            // LTF 必须进「选择产品型号」页：MODE2 的 CH/Gr 入口挂在那里。
                            overlay = if (option.brand == Brand.LTF || ProductCatalog.of(option.brand).size > 1) {
                                Overlay.AddProduct(option)
                            } else {
                                Overlay.AddBrand(option, ProductCatalog.single(option.brand))
                            }
                        },
                    )
    
                    is Overlay.AddProduct -> ProductPickerScreen(
                        option = current.option,
                        existing = drivers.map { it.device },
                        onBack = { overlay = Overlay.AddDevice },
                        onPick = { product -> overlay = Overlay.AddBrand(current.option, product) },
                        onAddMode2 = { addr ->
                            onAddDevice(
                                LightDevice(
                                    id = "custom:ltf:mode2:${addr.label}",
                                    name = "轻装时代 ${addr.label}",
                                    brand = Brand.LTF,
                                    address = "",
                                    lydAddress = addr,
                                    // MODE2 帧支持 CCT / HSI / 特效三种模式，色温 2500–9900K。
                                    capabilities = setOf(
                                        Capability.BRIGHTNESS, Capability.CCT, Capability.HSI, Capability.EFFECTS,
                                    ),
                                    minKelvin = LydFrame.MIN_KELVIN,
                                    maxKelvin = LydFrame.MAX_KELVIN,
                                ),
                            )
                            message = "已添加 轻装时代 ${addr.label}"
                            overlay = null
                        },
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
    
                        Brand.ELFIN -> AddElfinScreen(
                            existing = drivers.map { it.device },
                            onBack = { overlay = Overlay.AddDevice },
                            onAdd = { device ->
                                onAddDevice(device)
                                message = "已添加 ${device.name}"
                                overlay = null
                            },
                        )
    
                        else -> MeshAddInfoScreen(
                            option = current.option,
                            onBack = { overlay = Overlay.AddDevice },
                        )
                    }
                }
            }
        }
    }
    }
}

private fun Modifier.homeBackground(dark: Boolean) = drawWithCache {
    val base = Brush.verticalGradient(
        if (dark) listOf(Color(0xFF261A1D), Color(0xFF121214))
        else listOf(Color(0xFFFAE9E7), Color(0xFFF8F5F4)),
    )
    val leftColor = if (dark) Color(0xFF342025) else Color(0xFFF7DAD7)
    val rightColor = if (dark) Color(0xFF492529) else Color(0xFFF9D3CE)
    val radius = maxOf(size.width * 0.68f, size.height * 0.42f)
    val left = Brush.radialGradient(
        listOf(leftColor, leftColor.copy(alpha = 0f)),
        center = Offset(0f, size.height * 0.32f),
        radius = radius,
    )
    val right = Brush.radialGradient(
        listOf(rightColor, rightColor.copy(alpha = 0f)),
        center = Offset(size.width * 0.93f, 0f),
        radius = radius,
    )
    onDrawBehind {
        drawRect(base)
        drawRect(left)
        drawRect(right)
    }
}

private val BOTTOM_ITEMS = listOf(
    "灯光控制" to Lucide.Lightbulb,
    "地点推荐" to Lucide.MapPin,
    "我的" to Lucide.User,
)

@Composable
private fun BottomBar(selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    // iOS 26 / Glisse tab bar: a floating glass capsule; a selection lens slides between the tabs.
    val lensColor = if (LocalDarkAppearance.current) Color(0x25FFFFFF) else Color(0x1A000000)
    Box(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
    ) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(62.dp).glass(Capsule).padding(4.dp)) {
        val itemWidth = maxWidth / BOTTOM_ITEMS.size
        val lensX by animateDpAsState(
            itemWidth * selected.coerceIn(0, BOTTOM_ITEMS.lastIndex),
            spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
            label = "tabLens",
        )
        Box(Modifier.offset(x = lensX).width(itemWidth).fillMaxHeight().background(lensColor, Capsule))
    Row(Modifier.fillMaxSize()) {
        BOTTOM_ITEMS.forEachIndexed { index, (label, icon) ->
            val active = index == selected
            val color by animateColorAsState(if (active) Accent else MaterialTheme.colorScheme.onSurface, tween(120), label = "barColor")
            // iOS 17+ tab bar: the picked symbol does a quick bounce; nothing else animates.
            val bounce = remember { Animatable(1f) }
            var shown by remember { mutableStateOf(false) }
            LaunchedEffect(active) {
                if (active && shown) {
                    bounce.snapTo(0.8f)
                    bounce.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 700f))
                }
                shown = true
            }
            Column(
                Modifier
                    .weight(1f)
                    .pressable(role = androidx.compose.ui.semantics.Role.Tab) { onSelect(index) }
                    .semantics { this.selected = active }
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
            ) {
                Icon(
                    icon,
                    null,
                    Modifier.size(24.dp).graphicsLayer {
                        scaleX = bounce.value
                        scaleY = bounce.value
                    },
                    tint = color,
                )
                Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium), color = color)
            }
        }
    }
    }
    }
}

/** 「我的」: device overview, device management, app version. */
@Composable
private fun MineTab(
    devices: List<LightDevice>,
    deviceCount: Int,
    onlineCount: Int,
    appearance: AppearanceMode,
    onAppearanceChange: (AppearanceMode) -> Unit,
    onManageDevices: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val relay = (context.applicationContext as? com.zerok.lighthub.LightHubApp)?.consoleRelay
    val relayStatus = relay?.status?.collectAsState()?.value
    val soundStatus = relay?.sound?.collectAsState()?.value
    var showNikonGps by remember { mutableStateOf(false) }
    var showNikonRemote by remember { mutableStateOf(false) }
    var showConsoleDevices by remember { mutableStateOf(false) }
    var consoleSelection by remember(showConsoleDevices) {
        mutableStateOf(relay?.visibleDeviceIds() ?: devices.map { it.id }.toSet())
    }
    val pickSound = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) relay?.sendSound(uri)
    }
    if (showConsoleDevices) {
        AlertDialog(
            onDismissRequest = { showConsoleDevices = false },
            title = { Text("灯控台显示的设备") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "未勾选的设备不会出现在灯控台上。",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryLabel,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    devices.forEach { device ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(device.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            IosSwitch(
                                checked = device.id in consoleSelection,
                                onCheckedChange = { on ->
                                    consoleSelection = if (on) consoleSelection + device.id else consoleSelection - device.id
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    relay?.setVisibleDevices(consoleSelection)
                    showConsoleDevices = false
                }) { Text("完成") }
            },
            dismissButton = { TextButton(onClick = { showConsoleDevices = false }) { Text("取消") } },
        )
    }
    if (showNikonGps) {
        com.zerok.lighthub.nikon.NikonGpsPanel(onClose = { showNikonGps = false })
    }
    if (showNikonRemote) {
        com.zerok.lighthub.nikon.NikonRemotePanel(onClose = { showNikonRemote = false })
    }
    val version = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            "我的",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 16.dp),
        )
        SurfaceCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
            Text("元火摄影箱", style = MaterialTheme.typography.titleMedium)
            Text(
                "$deviceCount 台设备 · $onlineCount 台在线",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryLabel,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        SurfaceCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val iconBackground = if (LocalDarkAppearance.current) R.color.launcher_dark else R.color.launcher_light
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(13.dp)).background(colorResource(iconBackground)),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(painterResource(R.mipmap.ic_launcher_foreground), null, Modifier.size(48.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text("外观", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))
            SegmentedControl(
                options = AppearanceMode.entries.map { it.label },
                selected = appearance.ordinal,
                onSelect = { if (it != appearance.ordinal) onAppearanceChange(AppearanceMode.entries[it]) },
            )
        }
        Spacer(Modifier.height(12.dp))
        SurfaceCard {
            MineRow("设备管理", onManageDevices)
            MineRow("尼康相机定位") { showNikonGps = true }
            MineRow("尼康相机遥控") { showNikonRemote = true }
            if (relayStatus != null) {
                MineRow(relayStatus, relay::toggle)
                MineRow("灯控台显示的设备") { showConsoleDevices = true }
                MineRow("同步时间日期到灯控台") { relay?.syncClock() }
                MineRow("灯控台开机音效") { pickSound.launch("audio/*") }
                soundStatus?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryLabel,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        SurfaceCard {
            MineRow("设置", onSettings)
        }
        Spacer(Modifier.height(12.dp))
        SurfaceCard {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("版本", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Text(version, style = MaterialTheme.typography.bodyLarge, color = SecondaryLabel)
            }
        }
    }
}

@Composable
private fun MineRow(title: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(Lucide.ChevronRight, null, tint = SecondaryLabel)
    }
}

@Composable
private fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableStateOf<Long?>(null) }
    var confirming by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(context) {
        bytes = withContext(Dispatchers.IO) { runCatching { MapCache.bytes(context) }.getOrNull() }
        if (bytes == null) message = "无法读取地图缓存"
    }

    var wallpaperBusy by remember { mutableStateOf(false) }
    val pickWallpaper = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        wallpaperBusy = true
        scope.launch {
            message = runCatching { Wallpaper.set(context, uri) }.fold({ null }, { "无法读取这张图片" })
            wallpaperBusy = false
        }
    }
    val relay = (context as? com.zerok.lighthub.LightHubApp)?.consoleRelay
    val saverStatus = relay?.screensaver?.collectAsState()?.value
    val pickScreensaver = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) relay?.sendScreensaver(uri)
    }
    val imagesOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    OverlayScaffold("设置", onBack = { if (!clearing) onBack() }) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            com.zerok.lighthub.watch.WatchRelaySetting()
            Spacer(Modifier.height(12.dp))
            SurfaceCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                Text("背景图片", style = MaterialTheme.typography.titleMedium)
                Text(
                    "选一张照片作为 App 背景，卡片、按钮和底栏会像磨砂玻璃一样透出它。",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryLabel,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (LocalBackdrop.current != null) {
                    // macOS Tahoe's Liquid Glass Clear / Tinted choice, as a continuous slider.
                    Text("玻璃效果", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("透明", style = MaterialTheme.typography.bodySmall, color = SecondaryLabel)
                        GlassSlider(
                            value = GlassStyle.tint,
                            onValueChange = { GlassStyle.set(context, it) },
                            onValueChangeFinished = { relay?.refreshScreensaver() },
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        )
                        Text("着色", style = MaterialTheme.typography.bodySmall, color = SecondaryLabel)
                    }
                }
                Row(Modifier.align(Alignment.End)) {
                    if (LocalBackdrop.current != null) {
                        TextButton(onClick = { Wallpaper.reset(context) }, enabled = !wallpaperBusy) { Text("恢复默认") }
                    }
                    TextButton(onClick = { pickWallpaper.launch(imagesOnly) }, enabled = !wallpaperBusy) {
                        Text(if (wallpaperBusy) "处理中…" else "选择图片")
                    }
                }
            }
            if (relay != null) {
                Spacer(Modifier.height(12.dp))
                SurfaceCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("灯控台屏保", style = MaterialTheme.typography.titleMedium)
                    Text(
                        saverStatus ?: "先在「我的」连接小灯控台。照片会裁成灯控台屏幕的比例，经蓝牙发送。",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryLabel,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(Modifier.align(Alignment.End)) {
                        TextButton(onClick = { pickScreensaver.launch(imagesOnly) }) { Text("选择图片") }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SurfaceCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("地图缓存", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    bytes?.let { Text(Formatter.formatFileSize(context, it), color = SecondaryLabel) }
                }
                Text(
                    "浏览过的底图会保存在本机，再次打开时可复用。缓存可用范围取决于高德地图。",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryLabel,
                    modifier = Modifier.padding(top = 6.dp),
                )
                TextButton(
                    onClick = { confirming = true },
                    enabled = !clearing && (bytes ?: 0L) > 0L,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(if (clearing) "清除中…" else "清除缓存")
                }
            }
            message?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = SecondaryLabel, modifier = Modifier.padding(12.dp))
            }
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("清除地图缓存？") },
            text = { Text("当前底图缓存会移入本机归档，仍占用存储空间。下次打开地图时，底图将重新加载。") },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    clearing = true
                    message = null
                    scope.launch {
                        val (result, remaining) = withContext(Dispatchers.IO) {
                            val result = runCatching { MapCache.clear(context) }
                            result to runCatching { MapCache.bytes(context) }.getOrNull()
                        }
                        bytes = remaining
                        message = when (result.getOrNull()) {
                            true -> "地图缓存已归档"
                            false -> "没有地图缓存"
                            null -> "无法清除全部地图缓存，请重试"
                        }
                        clearing = false
                    }
                }) { Text("清除缓存") }
            },
        )
    }
}

/** Underlined text tabs (amaran): selected is white and bold, the rest grey. */
@Composable
private fun TopTabs(titles: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    // Where each tab's underline sits (relative to the tab row); one shared underline glides between them.
    val slots = remember { mutableStateMapOf<Int, Offset>() }
    // Plain holders, not state: the row and each underline slot; whichever callback fires last fills [slots].
    val row = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val marks = remember { HashMap<Int, LayoutCoordinates>() }
    fun measure() {
        val r = row[0]?.takeIf { it.isAttached } ?: return
        marks.forEach { (i, c) -> if (c.isAttached) slots[i] = r.localPositionOf(c, Offset.Zero) }
    }
    val target = slots[selected]
    val underline = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        if (!placed) underline.snapTo(target) else underline.animateTo(target, iosBouncy())
        placed = true
    }
    // Scrolls instead of clipping when large font scale + narrow screen leave too little room.
    Box(modifier.horizontalScroll(rememberScrollState()).onGloballyPositioned { row[0] = it; measure() }) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        titles.forEachIndexed { index, title ->
            val active = index == selected
            val color by animateColorAsState(if (active) Accent else SecondaryLabel, tween(180), label = "tabColor")
            Column(
                Modifier
                    .pressable(role = androidx.compose.ui.semantics.Role.Tab) { onSelect(index) }
                    .semantics { this.selected = active }
                    .heightIn(min = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = color,
                    maxLines = 1,
                )
                Spacer(
                    Modifier
                        .padding(top = 5.dp)
                        .size(width = 18.dp, height = 3.dp)
                        .onGloballyPositioned { coords ->
                            marks[index] = coords
                            measure()
                        },
                )
            }
        }
    }
    if (placed) {
        Box(
            Modifier
                .offset { IntOffset(underline.value.x.roundToInt(), underline.value.y.roundToInt()) }
                .size(width = 18.dp, height = 3.dp)
                .clip(CircleShape)
                .background(Accent),
        )
    }
    }
}

@Composable
private fun DevicesTab(
    drivers: List<LightDriver>,
    groups: List<DeviceGroup>,
    grid: Boolean,
    sort: DeviceSort,
    empty: String,
    onOpen: (LightDriver) -> Unit,
    applyActions: (List<DeviceAction>) -> Unit,
    onRename: (LightDevice) -> Unit,
    onDelete: (LightDevice) -> Unit,
    deleteLabel: String,
    onDeleteGroup: (DeviceGroup) -> Unit,
    onReorderDevices: (List<String>) -> Unit,
    onReorderGroups: (List<String>) -> Unit,
) {
    if (drivers.isEmpty() && groups.isEmpty()) {
        EmptyState(Lucide.Lightbulb, empty)
        return
    }
    val visible = remember(drivers) {
        drivers.filterNot { it.device.brand == Brand.NANLINK && it.device.meshAddress == null }
    }
    // Brightness updates stay in the individual card, even when sorting by on/off state.
    val status = if (sort != DeviceSort.STATUS) emptyMap() else visible.associate { driver ->
        key(driver.device.id) {
            val onlineChanges = remember(driver) {
                driver.connectionState.map { it is ConnectionState.Connected }.distinctUntilChanged()
            }
            val powerChanges = remember(driver) {
                driver.state.map { it.power == PowerState.ON }.distinctUntilChanged()
            }
            val online by onlineChanges.collectAsState(driver.connectionState.value is ConnectionState.Connected)
            val on by powerChanges.collectAsState(driver.state.value.power == PowerState.ON)
            driver.device.id to (online to on)
        }
    }
    val sorted = remember(visible, sort, status) {
        visible.sortedForHome(sort) { driver ->
            val (online, on) = status[driver.device.id] ?: (false to false)
            SortInfo(driver.device.name, driver.device.brand.displayName, online, on)
        }
    }
    val sortedGroups = remember(groups, sort) {
        groups.sortedForHome(sort) { SortInfo(it.name, "", online = false, on = false) }
    }
    val gridState = rememberLazyGridState()
    val deviceOrder = rememberReorder(gridState, sorted, { it.device.id }) { list -> onReorderDevices(list.map { it.device.id }) }
    val groupOrder = rememberReorder(gridState, sortedGroups, { "group:" + it.id }) { list -> onReorderGroups(list.map { it.id }) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (grid) 150.dp else 330.dp),
        state = gridState,
        contentPadding = PaddingValues(start = HomeGutter, end = HomeGutter, top = 8.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(deviceOrder.items, key = { it.device.id }) { driver ->
            Box(reorderable(deviceOrder, driver.device.id)) {
                DeviceCard(driver, grid, onOpen, onRename, onDelete, deleteLabel)
            }
        }
        items(groupOrder.items, key = { "group:" + it.id }) { group ->
            Box(reorderable(groupOrder, "group:" + group.id)) {
                GroupCard(group, drivers, grid, applyActions, onDeleteGroup)
            }
        }
    }
}

@Composable
private fun DeviceCard(
    driver: LightDriver,
    grid: Boolean,
    onOpen: (LightDriver) -> Unit,
    onRename: (LightDevice) -> Unit,
    onDelete: (LightDevice) -> Unit,
    deleteLabel: String,
) {
    val state by driver.state.collectAsState()
    val connection by driver.connectionState.collectAsState()
    val scope = rememberCoroutineScope()
    val online = connection is ConnectionState.Connected
    val on = state.power == PowerState.ON
    val device = driver.device
    val failed = connection as? ConnectionState.Failed
    // 单向广播设备（影器 / MODE2）没有真实链路：既不画连接图标，也不把控制区置灰 ——
    // 手机任何时候都能发帧，置灰只会让人以为灯掉线了。
    val controllable = !device.hasStateFeedback || online

    HomeCard(
        grid = grid,
        onClick = {
            // 先开控制页、后台连灯：页面上马上就能看到「连接中…」，
            // 不用等 GATT 建链 + 服务发现全走完才响应点击（片场灯光台就是这个手感）。
            if (online) {
                onOpen(driver)
            } else if (!device.canOpenControl) {
                // 没地址、也不是 MODE2 广播设备的 GCSYNC 预设连不上，也没有控制页可进，
                // 保留卡面上的失败提示。判定集中在 LightDevice.canOpenControl，已单测锁死。
                scope.launch { driver.connect() }
            } else {
                onOpen(driver)
                scope.launch { runCatching { driver.connect() } }
            }
        },
        // Brand logo stands in for a product photo until per-model images are added.
        thumb = { h -> BrandLogo(device.brand, h) },
        title = device.name,
        subtitle = failed?.let { "连接失败：${it.message}" } ?: modelLabel(device),
        subtitleError = failed != null,
        status = { if (device.hasStateFeedback) ConnectionIcon(connection) },
        menu = { close ->
            DropdownMenuItem(
                text = { Text(addressLabel(device), color = SecondaryLabel, style = MaterialTheme.typography.labelMedium) },
                enabled = false,
                onClick = {},
            )
            // 单向广播设备没有「连接」这一步，菜单里不提供连接 / 断开。
            if (device.hasStateFeedback) {
                DropdownMenuItem(
                    text = { Text(if (online) "断开连接" else "连接") },
                    leadingIcon = { Icon(if (online) Lucide.Unlink else Lucide.Link, null) },
                    enabled = connection !is ConnectionState.Connecting,
                    onClick = {
                        close()
                        scope.launch { runCatching { if (online) driver.disconnect() else driver.connect() } }
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("重命名") },
                leadingIcon = { Icon(Lucide.Pencil, null) },
                onClick = { close(); onRename(device) },
            )
            DropdownMenuItem(
                text = { Text(deleteLabel, color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Lucide.Trash2, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { close(); onDelete(device) },
            )
        },
        level = (state.brightness ?: 0) / 10,
        levelActive = on && controllable,
        controlsEnabled = controllable,
        onLevel = { pct ->
            scope.launch {
                driver.ensureReady()
                runCatching { driver.setBrightness(pct * 10) }
            }
        },
        on = on,
        onPower = { checked ->
            scope.launch {
                driver.ensureReady()
                runCatching { driver.setPower(checked) }
            }
        },
    )
}

/**
 * 发帧前确保驱动可用。
 *
 * 影器 / MODE2 的 `connect()` 只是校验蓝牙并拿到 advertiser，不建 GATT 链路，
 * 但没调用过它，`setBrightness` / `setPower` 会因 `requireConnected()` 直接抛异常。
 * 首页卡片又不会自动连接，于是单向设备的亮度条和开关以前点了没反应 ——
 * 这里在发送前补一次。
 */
private suspend fun LightDriver.ensureReady() {
    if (connectionState.value !is ConnectionState.Connected) {
        runCatching { connect() }
    }
}

@Composable
private fun GroupCard(
    group: DeviceGroup,
    drivers: List<LightDriver>,
    grid: Boolean,
    applyActions: (List<DeviceAction>) -> Unit,
    onDelete: (DeviceGroup) -> Unit,
) {
    val members = remember(group, drivers) { drivers.filter { it.device.id in group.deviceIds } }
    val states = members.map { it.state.collectAsState() }
    val anyOn = states.any { it.value.power == PowerState.ON }
    val level = states.mapNotNull { it.value.brightness }.maxOrNull()?.div(10) ?: 100

    HomeCard(
        grid = grid,
        onClick = null,
        thumb = { h -> LightBadge(Lucide.Boxes, if (anyOn) Color(0xFFFFB37A) else null, h) },
        title = group.name,
        subtitle = "${group.deviceIds.size} 设备",
        subtitleError = false,
        status = {},
        menu = { close ->
            DropdownMenuItem(
                text = { Text("删除群组", color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Lucide.Trash2, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { close(); onDelete(group) },
            )
        },
        level = level,
        levelActive = anyOn,
        controlsEnabled = members.isNotEmpty(),
        onLevel = { pct -> applyActions(group.deviceIds.map { DeviceAction(it, power = true, brightness = pct * 10) }) },
        on = anyOn,
        onPower = { checked -> applyActions(group.deviceIds.map { DeviceAction(it, power = checked) }) },
    )
}

@Composable
private fun HomeCard(
    grid: Boolean,
    onClick: (() -> Unit)?,
    thumb: @Composable (androidx.compose.ui.unit.Dp) -> Unit,
    title: String,
    subtitle: String,
    subtitleError: Boolean,
    status: @Composable () -> Unit,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
    level: Int,
    levelActive: Boolean,
    controlsEnabled: Boolean,
    onLevel: (Int) -> Unit,
    on: Boolean,
    onPower: (Boolean) -> Unit,
) {
    val texts: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 21.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp, lineHeight = 21.sp),
                color = if (subtitleError) MaterialTheme.colorScheme.error else SecondaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    SurfaceCard(
        onClick = onClick,
        shape = HomeCardShape,
        contentPadding = PaddingValues(
            start = if (grid) 10.dp else 14.dp,
            end = if (grid) 10.dp else 12.dp,
            top = 14.dp,
            bottom = 10.dp,
        ),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(if (grid) 49.dp else 76.dp), contentAlignment = Alignment.Center) {
                thumb(if (grid) 27.dp else 42.dp)
            }
            if (grid) Spacer(Modifier.weight(1f)) else texts(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp))
            status()
            CardMenu(menu)
        }
        if (grid) texts(Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (grid) {
                LevelRing(level, levelActive)
                Spacer(Modifier.weight(1f))
            } else {
                LevelBar(level, levelActive, controlsEnabled, onLevel, Modifier.weight(1f))
                Spacer(Modifier.width(16.dp))
            }
            IosSwitch(checked = on, enabled = controlsEnabled, onCheckedChange = onPower)
        }
    }
}

@Composable
private fun CardMenu(items: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        NavIconButton(Lucide.EllipsisVertical, "更多", { open = true }, size = 51.dp, tint = MaterialTheme.colorScheme.onSurface, glass = false)
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = MenuShape,
            containerColor = MenuContainer,
        ) { items { open = false } }
    }
}

@Composable
private fun ConnectionIcon(connection: ConnectionState) {
    val (icon, tint, label) = when (connection) {
        is ConnectionState.Connected -> Triple(Lucide.Link, IosGreen, "已连接")
        is ConnectionState.Connecting -> Triple(Lucide.RefreshCw, Accent, "连接中")
        else -> Triple(Lucide.Unlink, MaterialTheme.colorScheme.error, "未连接")
    }
    Icon(icon, label, Modifier.padding(horizontal = 4.dp).size(22.dp), tint = tint)
}

/** Model shown under the device name; MODE2 lights without one show the generic catalog entry. */
private fun modelLabel(device: LightDevice): String = when {
    device.model != null -> device.model
    device.lydAddress != null -> device.currentLydModel().model
    else -> device.brand.displayName
}

private fun addressLabel(device: LightDevice): String = when {
    device.lydAddress != null -> "MODE2 ${device.lydAddress.label}"
    device.address.isNotBlank() -> "地址 ${device.address}"
    device.meshAddress != null -> "Mesh 0x%04X".format(device.meshAddress)
    else -> "未绑定地址"
}

/** Approximate on-screen colour of the light's output, for the card icon. */
internal fun lightColor(state: LightState): Color =
    if (state.mode == LightMode.HSI && state.hue != null) {
        Color.hsv(state.hue.toFloat().mod(360f), (state.saturation ?: 100) / 100f, 1f)
    } else {
        val t = (((state.kelvin ?: 5600) - 2700) / 3800f).coerceIn(0f, 1f)
        lerp(Color(0xFFFFA04A), Color(0xFFD6E4FF), t)
    }

@Composable
private fun LightBadge(icon: ImageVector, light: Color?, size: androidx.compose.ui.unit.Dp = 36.dp) {
    // Tinted icon on a grey tile; the tile picks up a faint wash of the light colour when on.
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.26f))
            .background(light?.copy(alpha = 0.18f)?.compositeOver(Fill2) ?: Fill2),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size * 0.55f), tint = light ?: SecondaryLabel)
    }
}

/** HUD pill: springs up and in, fades and shrinks away; keeps showing the last text while leaving. */
@Composable
private fun Toast(message: String?, modifier: Modifier = Modifier) {
    var last by remember { mutableStateOf(message) }
    if (message != null) last = message
    AnimatedVisibility(
        visible = message != null,
        modifier = modifier,
        enter = fadeIn(iosSpring()) + scaleIn(iosBouncy(), initialScale = 0.85f) +
            slideInVertically(iosBouncy(IntOffset.VisibilityThreshold)) { it / 2 },
        exit = fadeOut(iosSpring()) + scaleOut(iosSpring(), targetScale = 0.92f),
    ) {
        Text(
            text = last.orEmpty(),
            modifier = Modifier
                .clip(CircleShape)
                .background(Fill2)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun EmptyState(icon: ImageVector, text: String) {
    Column(
        Modifier.fillMaxSize().padding(bottom = 96.dp, start = 32.dp, end = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun <T : Plan> PlansTab(
    icon: ImageVector,
    empty: String,
    hint: String,
    plans: List<T>,
    onClick: (T) -> Unit,
    onApply: ((T) -> Unit)? = null,
    onEdit: (T) -> Unit,
    onRename: (T) -> Unit,
    onDelete: (T) -> Unit,
    onReorder: (List<String>) -> Unit,
) {
    if (plans.isEmpty()) {
        EmptyState(icon, empty)
        return
    }
    val gridState = rememberLazyGridState()
    val reorder = rememberReorder(gridState, plans, { it.id }) { list -> onReorder(list.map { it.id }) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 330.dp),
        state = gridState,
        contentPadding = PaddingValues(start = HomeGutter, end = HomeGutter, top = 8.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(reorder.items, key = { it.id }) { plan ->
            SurfaceCard(
                modifier = reorderable(reorder, plan.id),
                onClick = { onClick(plan) },
                shape = HomeCardShape,
                contentPadding = PaddingValues(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LightBadge(icon, Color(0xFFFFB37A), 46.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(plan.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${plan.actions.size} 台灯具 · $hint", style = MaterialTheme.typography.bodySmall, color = SecondaryLabel)
                    }
                    CardMenu { close ->
                        if (onApply != null) {
                            DropdownMenuItem(
                                text = { Text("应用") },
                                leadingIcon = { Icon(Lucide.Sparkles, null) },
                                onClick = { close(); onApply(plan) },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("编辑") },
                            leadingIcon = { Icon(Lucide.SlidersHorizontal, null) },
                            onClick = { close(); onEdit(plan) },
                        )
                        DropdownMenuItem(
                            text = { Text("重命名") },
                            leadingIcon = { Icon(Lucide.Pencil, null) },
                            onClick = { close(); onRename(plan) },
                        )
                        DropdownMenuItem(
                            text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Lucide.Trash2, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { close(); onDelete(plan) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OverlayScaffold(title: String, onBack: () -> Unit, content: @Composable (Modifier) -> Unit) {
    BackHandler(onBack = onBack)
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            CenterAlignedTopAppBar(
                colors = transparentTopBarColors(),
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    NavIconButton(Lucide.ChevronLeft, "返回", onBack, Modifier.padding(start = 4.dp))
                },
            )
        },
    ) { padding ->
        content(Modifier.fillMaxSize().padding(padding))
    }
}

@Composable
private fun SelectAllButton(all: Boolean, onClick: () -> Unit) {
    Text(
        if (all) "取消全选" else "全选",
        style = MaterialTheme.typography.bodyLarge,
        color = Accent,
        modifier = Modifier.pressable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
    )
}

@Composable
private fun SelectableDeviceCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    SurfaceCard(onClick = onToggle) {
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
                        .background(if (selected) MaterialTheme.colorScheme.primary else Fill2),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Icon(Lucide.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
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
            IosTextField(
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
            IosButton(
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
    initial: Scene?,
    onBack: () -> Unit,
    onSave: (String, Set<String>) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var selected by remember { mutableStateOf(initial?.actions.orEmpty().map { it.deviceId }.toSet()) }
    val total = drivers.size

    OverlayScaffold(if (initial == null) "新场景" else "编辑场景", onBack) { modifier ->
        Column(modifier.padding(16.dp)) {
            IosTextField(
                value = name,
                onValueChange = { name = it.take(24) },
                label = { Text("场景名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("已选择（${selected.size}/$total）", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                val all = selected.size == total && total > 0
                SelectAllButton(all) { selected = if (!all) drivers.map { it.device.id }.toSet() else emptySet() }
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
            IosButton(
                onClick = { onSave(name.trim().ifBlank { "场景 ${System.currentTimeMillis() % 1000}" }, selected) },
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
    initial: Shortcut?,
    onBack: () -> Unit,
    onSave: (String, List<DeviceAction>) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    val actions = remember {
        mutableStateMapOf<String, DeviceAction>().apply { initial?.actions?.forEach { put(it.deviceId, it) } }
    }

    OverlayScaffold(if (initial == null) "添加快捷操作" else "编辑快捷操作", onBack) { modifier ->
        Column(modifier.padding(16.dp)) {
            IosTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("快捷操作名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("选择设备（${actions.size}/${drivers.size}）", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                SelectAllButton(
                    all = actions.size == drivers.size && drivers.isNotEmpty(),
                    onClick = {
                        if (actions.size != drivers.size) {
                            drivers.forEach { d ->
                                val s = d.state.value
                                actions[d.device.id] = DeviceAction(
                                    d.device.id,
                                    power = true,
                                    brightness = s.brightness ?: DEFAULT_BRIGHTNESS,
                                    kelvin = s.kelvin,
                                    effect = s.effect,
                                )
                            }
                        } else {
                            actions.clear()
                        }
                    },
                )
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
                            else "${(action.brightness ?: DEFAULT_BRIGHTNESS) / 10}% · ${action.effect?.label ?: "${action.kelvin ?: driver.device.minKelvin}K"}",
                            selected = action != null,
                            onToggle = {
                                if (action != null) {
                                    actions.remove(driver.device.id)
                                } else {
                                    val s = driver.state.value
                                    actions[driver.device.id] = DeviceAction(
                                        driver.device.id,
                                        power = true,
                                        brightness = s.brightness ?: DEFAULT_BRIGHTNESS,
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
            IosButton(
                onClick = { onSave(name.trim().ifBlank { "快捷操作 ${System.currentTimeMillis() % 1000}" }, actions.values.toList()) },
                enabled = actions.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("确认") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParamEditor(driver: LightDriver, action: DeviceAction, onChange: (DeviceAction) -> Unit) {
    // 单向广播（影器 / MODE2）从不回读状态，state.brightness 一直是 null：
    // 按 0% 显示会让人以为滑杆坏了，这里回落到 100%。
    val brightness = action.brightness ?: DEFAULT_BRIGHTNESS
    Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
        Row {
            Text("亮度", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text("${brightness / 10}%", style = MaterialTheme.typography.labelMedium)
        }
        BarSlider(
            value = brightness / 10f,
            onValueChange = { onChange(action.copy(brightness = (it * 10).toInt())) },
            valueRange = 0f..100f,
        )
        if (driver.device.supports(Capability.CCT)) {
            Row {
                Text("色温", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text("${action.kelvin ?: driver.device.minKelvin}K", style = MaterialTheme.typography.labelMedium)
            }
            BarSlider(
                value = (action.kelvin ?: driver.device.minKelvin).toFloat(),
                onValueChange = { onChange(action.copy(kelvin = (it / 100).toInt() * 100)) },
                valueRange = driver.device.minKelvin.toFloat()..driver.device.maxKelvin.toFloat(),
                steps = ((driver.device.maxKelvin - driver.device.minKelvin) / 100 - 1).coerceAtLeast(0),
            )
        }
        if (driver.device.supports(Capability.EFFECTS)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // 只能选这盏灯真有的特效：影器是 M1..M12（彩色灯再加 M21..M24），
                // 其它品牌的 A-x / D-x 帧影器不认，发过去整条动作会失败。
                driver.device.availableEffects().forEach { effect ->
                    ChoiceChip(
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
                SurfaceCard(onClick = { onPick(option) }) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        BrandLogo(option.brand, height = 38.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(option.label, style = MaterialTheme.typography.titleMedium)
                            Text(option.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Lucide.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
    existing: List<LightDevice>,
    onBack: () -> Unit,
    onPick: (ProductOption) -> Unit,
    onAddMode2: (LydAddress) -> Unit,
) {
    val products = ProductCatalog.of(option.brand)
    val isLtf = option.brand == Brand.LTF

    // MODE2 表单：官方 App 把灯切到 MODE2 后靠 CH + 分组匹配广播，只需这两个值。
    var channelText by remember { mutableStateOf("1") }
    var group by remember { mutableStateOf('A') }
    val channel = channelText.toIntOrNull()
    val channelValid = channel != null && channel in 1..100
    val duplicate = existing.any {
        it.lydAddress?.channel == channel && it.lydAddress?.group == group
    }

    OverlayScaffold(option.label, onBack) { modifier ->
        LazyColumn(
            modifier = modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                    BrandLogo(option.brand, height = 32.dp)
                    Text(
                        if (isLtf) "选择接入方式" else "选择产品型号",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }

            if (isLtf) {
                item {
                    SurfaceCard {
                        ModeSectionHeader(
                            label = "MODE1",
                            title = "蓝牙直连 · 选择产品型号",
                            desc = "扫描灯具广播名 LTF_MWRGB / LYD_MWRGB，一对一 GATT 连接。选完型号再扫描。",
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }

            items(products, key = { it.model }) { product ->
                SurfaceCard(onClick = { onPick(product) }) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(product.model, style = MaterialTheme.typography.titleMedium)
                            Text(
                                product.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Lucide.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            if (isLtf) {
                item {
                    Spacer(Modifier.height(12.dp))
                    SurfaceCard {
                        ModeSectionHeader(
                            label = "MODE2",
                            title = "遥控广播 · 只填 CH 和 Gr",
                            desc = "灯切到 MODE2 后，手机用 BLE 广播按频道 + 分组控制，" +
                                "同频道同组的灯一起响应，不需要扫描、配对或选型号。" +
                                "CH 与 Gr 必须和灯上设置一致。",
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
                item {
                    SurfaceCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        IosTextField(
                            value = channelText,
                            onValueChange = { channelText = it.filter { c -> c.isDigit() }.take(3) },
                            label = { Text("频道 CH（1–100）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            isError = channelText.isNotEmpty() && !channelValid,
                        )
                        if (!channelValid) {
                            Text(
                                "请输入 1–100 之间的频道号",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text("分组 Gr", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LydFrame.GROUPS.forEach { g ->
                                ChoiceChip(
                                    selected = group == g,
                                    enabled = true,
                                    onClick = { group = g },
                                    label = g.toString(),
                                )
                            }
                        }
                        if (duplicate) {
                            Text(
                                "该 CH + 分组已在清单里，请换一个组合",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        IosButton(
                            onClick = {
                                val ch = channel ?: return@IosButton
                                onAddMode2(LydAddress(ch, group))
                            },
                            enabled = channelValid && !duplicate,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("添加 MODE2 灯具") }
                    }
                    }
                }
            }
        }
    }
}

/** 产品型号 / 接入方式页里的小节标题，用一条竖色条区分 MODE1 / MODE2。 */
@Composable
private fun ModeSectionHeader(label: String, title: String, desc: String, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Box(
            Modifier
                .size(width = 4.dp, height = 34.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary),
        )
        Column(Modifier.padding(start = 10.dp)) {
            Text(
                "$label · $title",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
            IosButton(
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
                    SurfaceCard {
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
    model = product?.model,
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
    /** 单帧测试（开灯 / 关灯）进行中，避免和配对广播抢同一个广播集。 */
    var testing by remember { mutableStateOf(false) }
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
            IosTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            IosTextField(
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
                    IosSwitch(checked = colorCapable, onCheckedChange = { colorCapable = it })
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

            // 配对广播和测试帧必须共用同一个驱动 / 同一个广播集。
            // 早先每次点「测试开灯 / 关灯」都 new 一个 GcsyncDriver：Android 同一时刻只允许
            // 一个 legacy 广播集，配对广播还挂着时新的集合起不来（系统直接拒绝、界面却提示成功），
            // 于是关灯帧根本没出去 —— 「开灯」看不出问题，只是因为灯本来就是亮的。
            var live by remember { mutableStateOf<GcsyncDriver?>(null) }
            var bindJob by remember { mutableStateOf<Job?>(null) }

            suspend fun liveDriver(clean: String): GcsyncDriver {
                val current = live
                if (current != null && current.device.address.equals(clean, true)) return current
                current?.let { runCatching { it.shutdown() } }
                val created = driverFor(clean)
                created.connect()
                live = created
                return created
            }

            DisposableEffect(Unit) {
                onDispose {
                    bindJob?.cancel()
                    bindJob = null
                    live?.let { runCatching { it.shutdown() } }
                    live = null
                }
            }

            fun shot(label: String, block: suspend (GcsyncDriver) -> Unit) {
                val clean = address.replace(":", "").uppercase()
                pairMessage = null
                bindJob?.cancel()
                bindJob = null
                pairing = false
                testing = true
                scope.launch {
                    try {
                        val driver = liveDriver(clean)
                        // 先把还在跑的绑定广播停干净，再把这一帧挂到同一个广播集上。
                        driver.bindStopAndWait()
                        block(driver)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        pairMessage = "$label 失败：${e.message}"
                    } finally {
                        testing = false
                    }
                }
            }

            IosSecondaryButton(
                onClick = {
                    val clean = address.replace(":", "").uppercase()
                    if (pairing) {
                        bindJob?.cancel()
                        bindJob = null
                        pairing = false
                        scope.launch { runCatching { live?.bindStopAndWait() } }
                        pairMessage = "已停止绑定广播"
                    } else {
                        pairMessage = null
                        pairing = true
                        bindJob = scope.launch {
                            try {
                                val driver = liveDriver(clean)
                                driver.bindStart()
                                pairMessage = "正在广播绑定帧（100ms 间隔）。现在把灯断电再上电，" +
                                    "灯屏出现手机图标即成功；60 秒后自动停。"
                                delay(60_000)
                                if (pairing) {
                                    runCatching { driver.bindStopAndWait() }
                                    pairing = false
                                    pairMessage = "已自动停止广播。灯没反应就再点一次配对重试。"
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                pairMessage = "配对失败：${e.message}"
                                pairing = false
                            }
                        }
                    }
                },
                enabled = valid && !duplicate && !testing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (pairing) "停止广播（配对中…）" else "配对：开始广播，再给灯上电")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(true to "测试开灯", false to "测试关灯").forEach { (on, label) ->
                    IosSecondaryButton(
                        onClick = {
                            shot(label) { driver ->
                                // 一次点击只发这一帧，广播窗口给足 2.5 秒（官方 App 约 5 秒），
                                // 1.2 秒的常规窗口偶尔会被灯漏掉，看着就像「按了没反应」。
                                driver.setPower(on, GcsyncDriver.TEST_HOLD_MILLIS)
                                delay(GcsyncDriver.TEST_HOLD_MILLIS + 300)
                                pairMessage = "已发「$label」帧 ${driver.lastFrameHex}，" +
                                    "灯有反应说明地址正确"
                            }
                        },
                        enabled = valid && !testing && !pairing,
                        modifier = Modifier.weight(1f),
                    ) { Text(label) }
                }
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
            IosButton(
                onClick = {
                    val clean = address.replace(":", "").uppercase()
                    onAdd(
                        LightDevice(
                            id = "custom:gcsync:$clean",
                            name = name.ifBlank { "影器 GC $clean" },
                            brand = Brand.GCSYNC,
                            address = clean,
                            model = product?.model,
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

/**
 * 智能精灵 ELFIN：WFTX 手机广播，单向遥控。PID 默认用 LightLink 内置的 2E2A00（9B7E 型号）。
 * 协议来自竞品静态逆向，未经官方 App 抓包复核，界面上标为实验。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddElfinScreen(
    existing: List<LightDevice>,
    onBack: () -> Unit,
    onAdd: (LightDevice) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("智能精灵") }
    var pidText by remember { mutableStateOf(WftxFrame.pidToHex(WftxFrame.DEFAULT_PID)) }
    var driver by remember { mutableStateOf<ElfinBroadcastDriver?>(null) }
    var pairing by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<String?>(null) }
    val pid = WftxFrame.pidFromHex(pidText)
    val duplicate = pid != null && existing.any { it.brand == Brand.ELFIN && it.address.equals(pidText, true) }

    fun device(id: String) = LightDevice(
        id = id,
        name = name.ifBlank { "智能精灵 $pidText" },
        brand = Brand.ELFIN,
        address = pidText.uppercase(),
        capabilities = setOf(Capability.BRIGHTNESS, Capability.CCT),
        minKelvin = WftxFrame.MIN_KELVIN,
        maxKelvin = WftxFrame.MAX_KELVIN,
    )

    suspend fun live(): ElfinBroadcastDriver = driver ?: ElfinBroadcastDriver(context, device("probe:elfin")).also {
        it.connect()
        (it.connectionState.value as? ConnectionState.Failed)?.let { f -> error(f.message) }
        driver = it
    }

    DisposableEffect(Unit) { onDispose { driver?.let { runCatching { it.shutdown() } } } }

    OverlayScaffold("智能精灵（ELFIN）", onBack) { modifier ->
        Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "实验功能：用手机广播 WFTX 帧遥控，灯不回读状态。对码：先给灯断电再上电，然后马上点「对码」，" +
                    "App 会循环广播 30 秒。只支持开关 / 亮度 / 色温（2800–6500K）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IosTextField(
                value = name, onValueChange = { name = it }, label = { Text("名称") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            IosTextField(
                value = pidText,
                onValueChange = { pidText = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) },
                label = { Text("PID（6 位十六进制）") },
                singleLine = true,
                isError = pid == null,
                modifier = Modifier.fillMaxWidth(),
            )
            IosSecondaryButton(
                onClick = {
                    val d = driver
                    if (pairing && d != null) {
                        d.stopPairing()
                        pairing = false
                        info = "已停止对码广播"
                        return@IosSecondaryButton
                    }
                    scope.launch {
                        try {
                            val p = live()
                            p.startPairing()
                            pairing = true
                            info = "正在广播对码帧（30 秒）。灯有反应即成功。"
                            delay(ElfinBroadcastDriver.PAIR_MILLIS)
                            pairing = p.isPairing
                        } catch (e: Exception) {
                            info = "对码失败：${e.message}"
                            pairing = false
                        }
                    }
                },
                enabled = pid != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (pairing) "停止对码" else "对码：灯刚上电后点这里") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(true to "测试开灯", false to "测试关灯").forEach { (on, label) ->
                    IosSecondaryButton(
                        onClick = {
                            scope.launch {
                                info = runCatching { live().setPower(on); "已发「$label」帧" }
                                    .getOrElse { "$label 失败：${it.message}" }
                            }
                        },
                        enabled = pid != null && !pairing,
                        modifier = Modifier.weight(1f),
                    ) { Text(label) }
                }
            }
            info?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (duplicate) {
                Text("该 PID 已在清单", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            IosButton(
                onClick = { onAdd(device("custom:elfin:${pidText.uppercase()}")) },
                enabled = pid != null && !duplicate,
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
 * 删除只移除本机记录；影器（GCSYNC）的解绑已移到设备详情页右上角菜单，
 * 不再随删除广播解绑帧。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManageDevicesScreen(
    drivers: List<LightDriver>,
    onBack: () -> Unit,
    onRemove: (LightDevice) -> Unit,
) {
    var pending by remember { mutableStateOf<LightDevice?>(null) }
    var note by remember { mutableStateOf<String?>(null) }

    OverlayScaffold("设备管理", onBack) { modifier ->
        Column(modifier.padding(16.dp)) {
            Text(
                "删除设备会同时从群组、场景和快捷操作里移除它。影器解绑请到设备详情页右上角菜单执行，删除本身不再广播解绑帧。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            note?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(10.dp))
            if (drivers.isEmpty()) {
                EmptyState(Lucide.Lightbulb, "清单里还没有设备")
            } else {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(drivers, key = { it.device.id }) { driver ->
                        val device = driver.device
                        SurfaceCard {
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
                                        device.brand.displayName + when {
                                            device.lydAddress != null -> " · MODE2 ${device.lydAddress.label}"
                                            device.address.isNotBlank() -> " · ${device.address}"
                                            else -> " · 未填写地址"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { note = null; pending = device }) {
                                    Icon(
                                        Lucide.Trash2,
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

    pending?.let { target ->
        DeleteDeviceDialog(
            target = target,
            onDismiss = { pending = null },
            onRemove = onRemove,
            onResult = { note = it },
        )
    }
}

/** Confirms deleting [target]; only the local record is removed (影器解绑 lives in the control page menu). */
@Composable
private fun DeleteDeviceDialog(
    target: LightDevice,
    onDismiss: () -> Unit,
    onRemove: (LightDevice) -> Unit,
    onResult: (String) -> Unit,
) {
    val isGcsync = target.brand == Brand.GCSYNC
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除 ${target.name}？") },
        text = {
            Text(
                when {
                    isGcsync && target.address.isNotBlank() ->
                        "只会删除本机记录，不再向灯广播解绑帧。灯上仍保留本机地址；" +
                            "若要解除绑定，请先在设备详情页右上角菜单执行「解绑」。"
                    isGcsync -> "这是内置预设，没有绑定地址。删除只移除本机记录。"
                    else -> "将把这台设备从清单、群组、场景和快捷操作中移除。"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onRemove(target); onResult("已删除 ${target.name}") }) {
                Text("删除")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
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
                        model = product?.model,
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
            IosButton(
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
                    SurfaceCard {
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
                    SurfaceCard {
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
            IosButton(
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
                    SurfaceCard {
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
                    SurfaceCard {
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

