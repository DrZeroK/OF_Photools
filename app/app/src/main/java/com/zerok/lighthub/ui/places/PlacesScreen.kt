package com.zerok.lighthub.ui.places

import com.zerok.lighthub.ui.theme.glassRim
import com.zerok.lighthub.ui.theme.Capsule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.layout
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.List
import com.composables.icons.lucide.LocateFixed
import com.composables.icons.lucide.Map
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.Navigation
import com.composables.icons.lucide.Navigation2
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Sunset
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zerok.lighthub.core.model.Spot
import com.zerok.lighthub.core.model.SpotKind
import com.zerok.lighthub.data.Scene
import com.zerok.lighthub.data.places.PlaceRepository
import com.zerok.lighthub.map.GeoPoint
import com.zerok.lighthub.map.GeoUtils
import com.zerok.lighthub.core.sun.SunCalc
import com.zerok.lighthub.core.model.PoiLogic
import com.zerok.lighthub.core.model.SpotRules
import com.zerok.lighthub.core.model.SpotOrigin
import com.zerok.lighthub.core.model.SpotQuery
import com.zerok.lighthub.core.model.SpotSort
import com.zerok.lighthub.core.model.Studio
import com.zerok.lighthub.core.model.StudioKind
import java.time.LocalDate
import com.zerok.lighthub.core.model.SPOT_TIME_PRESETS
import com.zerok.lighthub.ui.theme.ChoiceChip
import java.time.ZonedDateTime
import com.zerok.lighthub.map.LocationFix
import com.zerok.lighthub.map.LocationFollow
import com.zerok.lighthub.map.MapEngine
import com.zerok.lighthub.map.MapEngines
import com.zerok.lighthub.map.MapMarker
import com.zerok.lighthub.map.MapSearchResult
import com.zerok.lighthub.map.MarkerKind
import com.zerok.lighthub.map.PlaceMapSession
import com.zerok.lighthub.ui.theme.Accent
import com.zerok.lighthub.ui.theme.Fill2
import com.zerok.lighthub.ui.theme.LocalDarkAppearance
import com.zerok.lighthub.ui.theme.IosButton
import com.zerok.lighthub.ui.theme.IosSecondaryButton
import com.zerok.lighthub.ui.theme.LovelyTokens
import com.zerok.lighthub.ui.theme.GlassStyle
import com.zerok.lighthub.ui.theme.SecondaryLabel
import com.zerok.lighthub.ui.theme.SegmentedControl
import com.zerok.lighthub.ui.theme.SurfaceCard
import com.zerok.lighthub.ui.theme.interactiveBlue
import com.zerok.lighthub.ui.theme.pressable
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class PlaceMode(val label: String) { SPOT("外景"), STUDIO("影棚") }

// The map has no wallpaper to frost, so the glass setting shows up as a denser panel instead of a blur.
private val MapPanel: Color @Composable get() =
    MaterialTheme.colorScheme.surface.copy(alpha = LovelyTokens.PanelAlpha - 0.06f + 0.16f * GlassStyle.tint)
private val MapMuted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private const val SEARCH_MARKER_ID = "search-result"
private const val LOCATE_COOLDOWN_MS = 3_000L

@Composable
fun PlacesScreen(
    places: PlaceRepository,
    scenes: List<Scene>,
    active: Boolean,
    prewarm: Boolean,
    onNewSpot: (Spot) -> Unit,
    onEditSpot: (Spot) -> Unit,
    onApplyScene: (Scene) -> Unit,
    bleedTop: Dp = 0.dp,
    bleedBottom: Dp = 0.dp,
) {
    val context = LocalContext.current
    val spots by places.spots.collectAsState()
    val collections by places.collections.collectAsState()
    val dark = LocalDarkAppearance.current
    val mapEngine = remember(context) {
        PlaceMapSession.restore(context)
        MapEngines.create(context, dark)
    }

    var mode by remember { mutableStateOf(PlaceMode.SPOT) }
    var listOpen by remember { mutableStateOf(!mapEngine.available) }
    var selectedId by remember { mutableStateOf(PlaceMapSession.selectedId) }
    // 地图与列表共用一套筛选；排序只作用于列表
    var query by remember { mutableStateOf(SpotQuery()) }
    var sort by remember { mutableStateOf(SpotSort.DISTANCE) }
    var pinning by remember { mutableStateOf(false) }
    var pinnedPoint by remember { mutableStateOf<GeoPoint?>(null) }
    // 准星模式下为非空 = 给这个已有点位重新对位，而不是新建
    var repinId by remember { mutableStateOf<String?>(null) }
    // 逆地理编码期间挡住重复点「就这里」/ 长按
    var resolving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var lastLocation by remember { mutableStateOf(PlaceMapSession.fix) }
    var locating by remember { mutableStateOf(false) }
    var follow by remember { mutableStateOf(LocationFollow.FREE) }
    var autoCenter by remember { mutableStateOf(PlaceMapSession.camera == null) }
    // 定位点击按“当前视野”反向切换：小范围→13 大范围，大范围→16 小范围。
    var pendingLocationFocus by remember { mutableStateOf(false) }
    // 每次点击都换一个 requestId，避免连续点击时 LaunchedEffect 不重启、复用旧请求。
    var locationRequestId by remember { mutableStateOf(0) }
    var lastLocateRequestAt by remember { mutableStateOf(0L) }
    val mapBearing = remember { mutableFloatStateOf(0f) }
    // 准星坐标节流：拖动时相机每帧都在回调，逐帧写状态会让整个地点页跟着重组。
    val pinTick = remember { PinTick() }
    var locationError by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchResult by remember { mutableStateOf<MapSearchResult?>(null) }
    var collectionsOpen by remember { mutableStateOf(false) }
    // 选中的点默认只出折叠卡；换到另一个点时收回，避免一进来就顶满屏（§4.16）。
    var cardExpanded by remember { mutableStateOf(false) }
    // 影棚公开目录（§4.21）：只读目录 + 本机收藏
    val studioStars by places.studioStars.collectAsState()
    var studioKind by remember { mutableStateOf<StudioKind?>(null) }
    var studioId by remember { mutableStateOf<String?>(null) }
    var studioDetail by remember { mutableStateOf(false) }
    var studioListOpen by remember { mutableStateOf(false) }
    val visibleStudios = remember(studioKind) { places.studios.filter { studioKind == null || it.kind == studioKind } }
    val studio = visibleStudios.firstOrNull { it.id == studioId }
    val studioMode = mode == PlaceMode.STUDIO
    val showMap = active && !collectionsOpen && !(studioMode && (studioDetail || studioListOpen)) && (studioMode || !listOpen)
    LaunchedEffect(selectedId) { cardExpanded = false }
    LaunchedEffect(mapEngine, dark, showMap) {
        if (showMap) mapEngine.setDarkAppearance(dark)
    }

    fun hasLocationPermission() = listOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    ).any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    var locationAllowed by remember { mutableStateOf(hasLocationPermission()) }
    val myLocation = lastLocation.takeIf { locationAllowed }

    fun setFollow(mode: LocationFollow) {
        follow = mode
        mapEngine.followLocation(mode)
    }

    fun centerNorth(point: GeoPoint) {
        // 不带动画：启定位图层会打断相机动画，动画一被取消就停在原地（表现为「进了地图还是全城视角」）
        mapEngine.moveCamera(
            point,
            mapEngine.zoom().coerceAtLeast(PlaceMapSession.DEFAULT_ZOOM),
            animate = false,
            northUp = true,
        )
        setFollow(LocationFollow.NORTH_UP)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        locationAllowed = result.values.any { it }
        locating = locationAllowed
        pendingLocationFocus = locationAllowed
        if (locationAllowed) {
            lastLocateRequestAt = SystemClock.elapsedRealtime()
            locationRequestId++
        }
        locationError = if (locationAllowed) null else "未开启定位权限"
    }

    fun locateOnMap() {
        locationAllowed = hasLocationPermission()
        if (locationAllowed) {
            locationError = null
            val now = SystemClock.elapsedRealtime()
            val lastFix = PlaceMapSession.fix
            // 请求在途：有缓存点就只切视野，没有就等本次结果，不重复发起。
            if (locating) {
                if (lastFix != null) {
                    setFollow(LocationFollow.FREE)
                    mapEngine.focusLocation(lastFix)
                }
                return
            }
            // 冷却期内：只在地图上切 13/16 范围，不重新定位。
            if (now - lastLocateRequestAt < LOCATE_COOLDOWN_MS) {
                if (lastFix != null) {
                    setFollow(LocationFollow.FREE)
                    mapEngine.focusLocation(lastFix)
                }
                return
            }
            lastLocateRequestAt = now
            pendingLocationFocus = true
            locating = true
            locationRequestId++
        } else {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }

    LaunchedEffect(showMap) {
        if (!showMap) {
            locating = false
            pendingLocationFocus = false
        } else {
            locationAllowed = hasLocationPermission()
        }
    }

    LaunchedEffect(locationRequestId) {
        if (locationRequestId == 0) return@LaunchedEffect
        val id = locationRequestId
        mapEngine.requestLocation()
        delay(12_000)
        if (locationRequestId == id && locating) {
            locating = false
            pendingLocationFocus = false
            lastLocateRequestAt = 0L
            locationError = "无法获取位置，请重试"
        }
    }

    DisposableEffect(Unit) {
        onDispose { PlaceMapSession.selectedId = selectedId }
    }

    val visibleSpots = remember(spots, query) {
        spots.filter(query::matches)
    }
    val selected = visibleSpots.firstOrNull { it.id == selectedId }

    fun openSpot(spot: Spot, fromList: Boolean) {
        autoCenter = false
        setFollow(LocationFollow.FREE)
        searchResult = null
        selectedId = spot.id
        listOpen = false
        if (mapEngine.available) {
            val zoom = mapEngine.zoom()
            mapEngine.moveCamera(GeoPoint(spot.lat, spot.lng), if (fromList) zoom.coerceAtLeast(15.5f) else zoom)
        } else {
            onEditSpot(spot)
        }
    }

    fun currentFix(): SpotRules.Fix? = PlaceMapSession.recentFix()?.let {
        SpotRules.Fix(it, PlaceMapSession.accuracyMeters, PlaceMapSession.address)
    }

    /** 没有地址的点用逆地理编码补一个；最多等 2 秒，失败就留空，不挡建点。 */
    suspend fun withAddress(spot: Spot): Spot =
        if (spot.address.isNotBlank()) spot
        else spot.copy(address = withTimeoutOrNull(2_000) { mapEngine.reverseGeocode(GeoPoint(spot.lat, spot.lng)) }.orEmpty())

    fun resolveThen(build: () -> Spot, done: (Spot) -> Unit) {
        if (resolving) return
        resolving = true
        scope.launch {
            try {
                done(withAddress(build()))
            } finally {
                resolving = false
            }
        }
    }

    fun newSpot(point: GeoPoint) = resolveThen({ SpotRules.draftAt(point, currentFix()) }, onNewSpot)

    fun startRepin(spot: Spot) {
        repinId = spot.id
        pinnedPoint = GeoPoint(spot.lat, spot.lng)
        pinning = true
        autoCenter = false
        setFollow(LocationFollow.FREE)
        mapEngine.moveCamera(GeoPoint(spot.lat, spot.lng), mapEngine.zoom().coerceAtLeast(17f))
    }

    BackHandler(active && (collectionsOpen || mode == PlaceMode.STUDIO || pinning || studioListOpen ||
        (listOpen && mapEngine.available) || selected != null || searchResult != null)) {
        when {
            collectionsOpen -> collectionsOpen = false
            mode == PlaceMode.STUDIO -> when {
                studioListOpen -> studioListOpen = false
                studioId != null -> studioId = null
                else -> mode = PlaceMode.SPOT
            }
            pinning -> pinning = false
            listOpen -> listOpen = false
            else -> {
                selectedId = null
                searchResult = null
            }
        }
    }

    val backdrop = if (active) Modifier.background(MaterialTheme.colorScheme.background) else Modifier
    BoxWithConstraints(Modifier.fillMaxSize().then(backdrop)) {
        val wide = maxWidth >= 660.dp
        val panelWidth = if (wide) (maxWidth / 2 - 44.dp).coerceAtMost(420.dp) else 460.dp
        // The map (and its centre crosshair) extends [bleedTop] / [bleedBottom] past this box, under the system bar and tab bar.
        Box(Modifier.fillMaxSize().layout { measurable, constraints ->
            val top = bleedTop.roundToPx()
            val bottom = bleedBottom.roundToPx()
            val height = constraints.maxHeight + top + bottom
            val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
            layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, -top) }
        }) {
        SpotMap(
            engine = mapEngine,
            spots = if (studioMode) emptyList() else visibleSpots,
            studios = if (studioMode) visibleStudios else emptyList(),
            selectedId = if (studioMode) studio?.id else selected?.id,
            searchResult = searchResult.takeUnless { studioMode },
            locationEnabled = locationAllowed,
            interactive = showMap,
            prewarm = prewarm,
            pinning = showMap && pinning,
            onMarkerClick = { id ->
                if (studioMode) {
                    if (showMap) studioId = id
                } else if (showMap && !pinning && id != SEARCH_MARKER_ID) {
                    visibleSpots.firstOrNull { it.id == id }?.let { openSpot(it, fromList = false) }
                }
            },
            onLongPress = { point -> if (showMap && !pinning && !studioMode) newSpot(point) },
            onLocation = { fix ->
                val point = fix.point?.takeUnless { it.lat == 0.0 && it.lng == 0.0 }
                if (point != null) {
                    PlaceMapSession.saveFix(point, fix.accuracyMeters, fix.address)
                    if (lastLocation?.let { GeoUtils.distanceMeters(it, point) < 5.0 } != true) lastLocation = point
                    if (pendingLocationFocus) {
                        pendingLocationFocus = false
                        // 冷却从拿到结果算起，避免定位耗时较长时结果一到就能再次请求。
                        lastLocateRequestAt = SystemClock.elapsedRealtime()
                        if (showMap && !pinning) {
                            // 先退出 FOLLOW，避免定位图层在动画开始时把相机拉回并取消缩放。
                            setFollow(LocationFollow.FREE)
                            mapEngine.focusLocation(point)
                        }
                    } else if (showMap && (locating || autoCenter) && !pinning && selectedId == null && searchResult == null) {
                        centerNorth(point)
                    }
                    autoCenter = false
                    locating = false
                }
            },
            onBearing = { bearing -> mapBearing.floatValue = bearing.roundToInt().toFloat() },
            onGesture = {
                autoCenter = false
                locating = false
                pendingLocationFocus = false
                setFollow(LocationFollow.FREE)
            },
            onCenterMoving = { center -> if (pinning && pinTick.accept()) pinnedPoint = center },
            onCenterChanged = { center, _ ->
                if (pinning) pinnedPoint = center
            },
            onMapTap = {
                if (showMap && !pinning) {
                    selectedId = null
                    searchResult = null
                    studioId = null
                }
            },
        )
        }
        if (!active) return@BoxWithConstraints

        if (searchOpen) {
            PlaceSearchDialog(
                spots = spots,
                engine = mapEngine,
                onDismiss = { searchOpen = false },
                onSpot = { spot ->
                    searchOpen = false
                    query = SpotQuery()
                    openSpot(spot, fromList = true)
                },
                onPlace = { result ->
                    searchOpen = false
                    pinning = false
                    selectedId = null
                    searchResult = result
                    listOpen = false
                    autoCenter = false
                    setFollow(LocationFollow.FREE)
                    mapEngine.moveCamera(result.point, PlaceMapSession.DEFAULT_ZOOM)
                },
                // 存完留在对话框里，该行随 spots 刷新变成「已标注」，可以连续收几个
                onSave = { result -> places.upsert(PoiLogic.toSpot(result)) },
            )
        }

        AnimatedVisibility(
            visible = showMap && !studioMode,
            modifier = Modifier.align(if (wide) Alignment.BottomStart else Alignment.BottomCenter),
            enter = fadeIn(tween(LovelyTokens.FadeInMs)),
            exit = fadeOut(tween(LovelyTokens.FadeOutMs)),
        ) {
            // The gap below the panel keeps the map attribution visible.
            AnimatedContent(
                targetState = if (pinning) BottomPanel.Pin else selected?.let { BottomPanel.Detail(it) } ?: BottomPanel.Browse,
                contentKey = { panel -> when (panel) {
                    BottomPanel.Browse -> "browse"
                    BottomPanel.Pin -> "pin"
                    is BottomPanel.Detail -> panel.spot.id
                } },
                transitionSpec = {
                    (fadeIn(tween(LovelyTokens.SwapFadeInMs, delayMillis = LovelyTokens.SwapDelayMs)) +
                        slideInVertically(tween(LovelyTokens.SwapSlideInMs)) { it / 5 })
                        .togetherWith(fadeOut(tween(LovelyTokens.SwapFadeOutMs)) +
                            slideOutVertically(tween(LovelyTokens.SwapSlideOutMs)) { it / 7 })
                        .using(SizeTransform(clip = false) { _, _ -> tween(LovelyTokens.SwapSizeMs) })
                },
                contentAlignment = Alignment.BottomCenter,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(start = 14.dp, end = 14.dp, bottom = 34.dp)
                    .widthIn(max = panelWidth),
                label = "map panel",
            ) { panel ->
                when (panel) {
                    BottomPanel.Browse -> BrowsePanel(
                        onSearch = { searchOpen = true },
                        onAdd = {
                            mapEngine.center()?.let { point ->
                                pinnedPoint = point
                                repinId = null
                                pinning = true
                                selectedId = null
                                autoCenter = false
                                setFollow(LocationFollow.FREE)
                            }
                        },
                    )
                    BottomPanel.Pin -> {
                        val target = spots.firstOrNull { it.id == repinId }
                        PinningBar(
                            title = target?.let { "拖动地图，把准星对准「${it.name}」" } ?: "拖动地图，把准星对准机位",
                            point = pinnedPoint,
                            busy = resolving,
                            onCancel = { pinning = false },
                            onConfirm = {
                                mapEngine.center()?.let { point ->
                                    if (target == null) {
                                        resolveThen({ SpotRules.draftAt(point, currentFix()) }) { draft ->
                                            pinning = false
                                            onNewSpot(draft)
                                        }
                                    } else {
                                        resolveThen({ SpotRules.repin(target, point, currentFix()) }) { moved ->
                                            places.upsert(moved) // 已有点位，不受上限影响
                                            pinning = false
                                            selectedId = moved.id
                                        }
                                    }
                                }
                            },
                        )
                    }
                    is BottomPanel.Detail -> {
                        val spot = panel.spot
                        val scene = scenes.firstOrNull { it.id == spot.sceneId }
                        SpotSummaryCard(
                            spot = spot,
                            distanceMeters = myLocation?.let { GeoUtils.distanceMeters(it, GeoPoint(spot.lat, spot.lng)) },
                            sceneName = scene?.name,
                            expanded = cardExpanded,
                            onToggleExpand = { cardExpanded = !cardExpanded },
                            onEdit = { onEditSpot(spot) },
                            onRepin = { startRepin(spot) },
                            onClose = { selectedId = null },
                            onToggleStar = { places.toggleStar(spot.id) },
                            onNavigate = { openExternalNavigation(context, spot.name.ifBlank { "拍摄点位" }, spot.lat, spot.lng) },
                            onApplyScene = { scene?.let(onApplyScene) },
                            onUncollect = {
                                spot.sourceCollectionId?.let { cid -> places.uncollect(cid, spot.id) }
                                selectedId = null
                            },
                        )
                    }
                }
            }
        }

        if (listOpen && mode == PlaceMode.SPOT) {
            val ordered = remember(visibleSpots, myLocation, sort) { SpotSort.apply(visibleSpots, sort, myLocation) }
            SpotListOverlay(
                spots = ordered,
                myLocation = myLocation,
                query = query,
                sort = sort,
                onQuery = { query = it },
                onSort = { sort = it },
                mapAvailable = mapEngine.available,
                onOpen = { openSpot(it, fromList = true) },
                onEdit = onEditSpot,
                onDelete = { places.remove(it.id) },
            )
            Box(Modifier.align(Alignment.BottomCenter).padding(14.dp).widthIn(max = 460.dp)) {
                PlaceSearchBar(Modifier.fillMaxWidth()) { searchOpen = true }
            }
        }

        if (showMap && studioMode) {
            Box(
                Modifier
                    .align(if (wide) Alignment.BottomStart else Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 14.dp, end = 14.dp, bottom = 34.dp)
                    .widthIn(max = panelWidth),
            ) {
                val today = remember { LocalDate.now() }
                if (studio == null) {
                    StudioBrowsePanel(
                        total = places.studios.size,
                        shown = visibleStudios.size,
                        kind = studioKind,
                        onKind = { studioKind = it; studioId = null },
                    )
                } else {
                    StudioCard(
                        studio = studio,
                        distanceMeters = myLocation?.let { GeoUtils.distanceMeters(it, GeoPoint(studio.lat, studio.lng)) },
                        starred = studio.id in studioStars,
                        today = today,
                        onDetail = { studioDetail = true },
                        onNavigate = { openExternalNavigation(context, studio.name, studio.lat, studio.lng) },
                        onClose = { studioId = null },
                        onToggleStar = { places.toggleStudioStar(studio.id) },
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(156.dp).mapPanel(Capsule)) {
                SegmentedControl(
                    track = Color.Transparent,
                    options = PlaceMode.entries.map { it.label },
                    selected = mode.ordinal,
                    onSelect = {
                        pinning = false
                        studioListOpen = false
                        mode = PlaceMode.entries[it]
                    },
                )
            }
            Spacer(Modifier.weight(1f))
        }

        if (!collectionsOpen) {
            val buttons = buildList<@Composable () -> Unit> {
                if (!pinning && mapEngine.available) add {
                    if (studioMode) {
                        MapRoundButton(
                            if (studioListOpen) Lucide.Map else Lucide.List,
                            if (studioListOpen) "返回地图" else "查看影棚列表",
                            plain = true,
                        ) { studioListOpen = !studioListOpen }
                    } else {
                        MapRoundButton(
                            if (listOpen) Lucide.Map else Lucide.List,
                            if (listOpen) "返回地图" else "查看点位列表",
                            plain = true,
                        ) { listOpen = !listOpen }
                    }
                }
                // 点位列表顶部已有组合筛选 chips，列表模式下不再重复放筛选按钮
                if (!pinning && (studioMode || !listOpen)) add {
                    if (studioMode) {
                        MapRoundButton(Lucide.SlidersHorizontal, "筛选影棚", plain = true) {
                            studioId = null
                            studioListOpen = false
                        }
                    } else {
                        PlaceFilter(
                            query = query,
                            onSelect = {
                                query = it
                                selectedId = null
                            },
                        )
                    }
                }
                if (!pinning) add {
                    MapRoundButton(Lucide.Layers, "地点合集", plain = true) {
                        collectionsOpen = true
                        selectedId = null
                        searchResult = null
                        studioId = null
                        studioListOpen = false
                    }
                }
                if (showMap && !pinning) add {
                    MapRoundButton(
                        Lucide.LocateFixed,
                        "我的位置",
                        tint = if (myLocation == null) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.interactiveBlue,
                        plain = true,
                    ) {
                        selectedId = null
                        searchResult = null
                        locateOnMap()
                    }
                }
            }
            Column(
                Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.End,
            ) {
                if (buttons.isNotEmpty()) MapButtonStack(buttons = buttons)
            }
        }

        if (showMap && !pinning) {
            AnimatedVisibility(
                visible = locationError != null || searchResult != null,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 70.dp, start = 64.dp, end = 64.dp),
                enter = fadeIn(tween(LovelyTokens.HintFadeInMs)),
                exit = fadeOut(tween(LovelyTokens.HintFadeOutMs)),
            ) {
                (searchResult?.name ?: locationError)?.let { HintPill(it) }
            }
        }

        // 放在最后：合集是全屏浏览页，要盖住顶部分段控件、右侧按钮栈与底部面板，
        // 内部还会用 pointerInput 吃掉手势，别让底下的 MapView 抢到点击。
        if (collectionsOpen) {
            CollectionsOverlay(
                collections = collections,
                mySpots = spots,
                onBack = { collectionsOpen = false },
                onCollect = { cid, itemId -> places.collect(cid, itemId) },
                onCollectAll = { cid -> places.collectAll(cid) },
                onUncollect = { cid, itemId -> places.uncollect(cid, itemId) },
            )
        }

        if (studioMode && studioListOpen) {
            StudioListOverlay(
                studios = visibleStudios,
                onOpen = {
                    studioId = it.id
                    studioListOpen = false
                },
                onClose = { studioListOpen = false },
            )
        }

        if (studioMode && studioDetail && studio != null) {
            StudioDetailOverlay(
                studio = studio,
                starred = studio.id in studioStars,
                distanceMeters = myLocation?.let { GeoUtils.distanceMeters(it, GeoPoint(studio.lat, studio.lng)) },
                today = remember { LocalDate.now() },
                onBack = { studioDetail = false },
                onToggleStar = { places.toggleStudioStar(studio.id) },
            )
        }
    }
}

private sealed interface BottomPanel {
    data object Browse : BottomPanel
    data object Pin : BottomPanel
    data class Detail(val spot: Spot) : BottomPanel
}

@Composable
private fun BrowsePanel(onSearch: () -> Unit, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PlaceSearchBar(Modifier.weight(1f), onSearch)
        // Glisse: the one primary action is filled; a circle because it is icon-only.
        Box(
            Modifier.size(LovelyTokens.SearchBarHeight)
                .pressable(onClick = onAdd)
                .shadow(LovelyTokens.PanelElevation, CircleShape, ambientColor = LovelyTokens.ShadowAmbient, spotColor = LovelyTokens.ShadowSpot)
                .background(Accent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Lucide.Plus, "标注点位", Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

@Composable
private fun PlaceSearchBar(modifier: Modifier = Modifier, onSearch: () -> Unit) {
    Row(
        modifier
            .height(LovelyTokens.SearchBarHeight)
            .pressable(onClick = onSearch)
            .mapPanel(Capsule)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Lucide.Search, null, Modifier.size(21.dp), tint = MapMuted)
        Text("搜索点位或地址", style = MaterialTheme.typography.bodyLarge, color = MapMuted)
    }
}

@Composable
private fun MapCompass(bearingState: FloatState, onNorth: () -> Unit) {
    val label by remember(bearingState) {
        val directions = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        derivedStateOf {
            val bearing = bearingState.floatValue
            val fromNorth = (bearing + 180f).mod(360f) - 180f
            if (abs(fromNorth) < 2f) null else directions[(bearing / 45f).roundToInt().mod(8)]
        }
    }
    val direction = label ?: return
    val ticks = MaterialTheme.colorScheme.outline
    Box(
        Modifier.size(48.dp)
            .mapPanel(LovelyTokens.CompassShape)
            .pressable(onClick = onNorth)
            .semantics { contentDescription = "指南针，点按恢复北朝上" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = -bearingState.floatValue }) {
            val r = size.minDimension / 2f
            repeat(12) { tick ->
                rotate(tick * 30f) {
                    if (tick == 0) {
                        val y = center.y - r * 0.83f
                        val north = Path().apply {
                            moveTo(center.x, y)
                            lineTo(center.x - 3.dp.toPx(), y + 6.dp.toPx())
                            lineTo(center.x + 3.dp.toPx(), y + 6.dp.toPx())
                            close()
                        }
                        drawPath(north, LovelyTokens.NorthRed)
                    } else {
                        drawLine(ticks, Offset(center.x, center.y - r * 0.81f),
                            Offset(center.x, center.y - r * 0.65f), strokeWidth = 1.dp.toPx())
                    }
                }
            }
        }
        Text(direction, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun PlaceFilter(query: SpotQuery, onSelect: (SpotQuery) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    // 地图上的快捷单选；组合筛选在列表顶部的 chips 里
    val onlyStar = query == SpotQuery(starOnly = true)
    val kind = query.kinds.singleOrNull()?.takeIf { query == SpotQuery(kinds = query.kinds) }
    val label = when {
        !query.active -> null
        onlyStar -> "收藏"
        kind != null -> kind.label
        else -> "组合筛选"
    }
    Box {
        MapRoundButton(
            Lucide.SlidersHorizontal,
            if (label == null) "筛选点位" else "筛选点位，当前为$label",
            tint = if (label == null) MaterialTheme.colorScheme.onSurface else Accent,
            plain = true,
        ) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            fun select(star: Boolean, type: SpotKind?) {
                onSelect(SpotQuery(starOnly = star, kinds = setOfNotNull(type)))
                expanded = false
            }
            DropdownMenuItem(
                text = { Text("全部点位") },
                trailingIcon = { if (label == null) Icon(Lucide.Check, "已选", tint = Accent) },
                onClick = { select(false, null) },
            )
            DropdownMenuItem(
                text = { Text("收藏") },
                trailingIcon = { if (onlyStar) Icon(Lucide.Check, "已选", tint = Accent) },
                onClick = { select(true, null) },
            )
            SpotKind.entries.forEach { type ->
                DropdownMenuItem(
                    text = { Text(type.label) },
                    trailingIcon = { if (kind == type) Icon(Lucide.Check, "已选", tint = Accent) },
                    onClick = { select(false, type) },
                )
            }
        }
    }
}

@Composable
private fun SpotMap(
    engine: MapEngine,
    spots: List<Spot>,
    studios: List<Studio>,
    selectedId: String?,
    searchResult: MapSearchResult?,
    locationEnabled: Boolean,
    interactive: Boolean,
    prewarm: Boolean,
    pinning: Boolean,
    onMarkerClick: (String) -> Unit,
    onLongPress: (GeoPoint) -> Unit,
    onLocation: (LocationFix) -> Unit,
    onBearing: (Float) -> Unit,
    onGesture: () -> Unit,
    onCenterMoving: (GeoPoint) -> Unit,
    onCenterChanged: (GeoPoint, Float) -> Unit,
    onMapTap: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val longPress by rememberUpdatedState(onLongPress)
    val location by rememberUpdatedState(onLocation)
    val bearing by rememberUpdatedState(onBearing)
    val gesture by rememberUpdatedState(onGesture)
    val tap by rememberUpdatedState(onMapTap)
    val centerChanged by rememberUpdatedState(onCenterChanged)
    val centerMoving by rememberUpdatedState(if (pinning) onCenterMoving else null)
    val markerClick by rememberUpdatedState(onMarkerClick)
    var loaded by remember(engine) { mutableStateOf(false) }

    val markers = remember(spots, studios, selectedId, searchResult) {
        buildList {
            studios.forEach { studio -> add(MapMarker(
                id = studio.id,
                point = GeoPoint(studio.lat, studio.lng),
                kind = if (studio.kind == StudioKind.WHITE) MarkerKind.STUDIO_WHITE else MarkerKind.STUDIO_SET,
                selected = studio.id == selectedId,
                label = studio.name,
            )) }
            spots.forEach { spot -> add(MapMarker(
                id = spot.id,
                point = GeoPoint(spot.lat, spot.lng),
                kind = if (spot.star) MarkerKind.STAR else MarkerKind.MINE,
                selected = spot.id == selectedId,
                icon = spot.icon,
                label = spot.name.ifBlank { "未命名点位" },
            )) }
            searchResult?.let { add(MapMarker(
                SEARCH_MARKER_ID, it.point, MarkerKind.CURATED, selected = true,
                label = it.name,
            )) }
        }
    }

    DisposableEffect(lifecycle, engine) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> engine.resume()
                Lifecycle.Event.ON_PAUSE -> engine.pause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        engine.onLoaded { loaded = true }
        engine.onLocationChanged { location(it) }
        engine.onBearingChanged { bearing(it) }
        engine.onMapGesture { gesture() }
        engine.onMapLongPress { point -> longPress(point) }
        engine.onMapClick { tap() }
        engine.onCenterChanged { point, zoom -> centerChanged(point, zoom) }
        onDispose {
            lifecycle.removeObserver(observer)
            engine.onLoaded {}
            engine.destroy()
        }
    }

    LaunchedEffect(interactive, loaded) {
        if (interactive && !loaded) {
            delay(3_000)
            loaded = true
        }
    }

    LaunchedEffect(markers) {
        engine.setMarkers(markers) { id -> markerClick(id) }
    }

    LaunchedEffect(locationEnabled) {
        engine.setMyLocationEnabled(locationEnabled)
    }

    LaunchedEffect(interactive) {
        engine.setVisible(interactive)
    }

    LaunchedEffect(pinning) {
        engine.onCenterMoving(if (pinning) { point -> centerMoving?.invoke(point) } else null)
    }

    if (!engine.available) return

    AndroidView(
        modifier = Modifier.fillMaxSize().then(
            if (interactive) Modifier else Modifier.semantics { hideFromAccessibility() },
        ),
        factory = { ctx ->
            android.widget.FrameLayout(ctx).also {
                engine.setVisible(interactive)
                engine.attach(it, prewarm)
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) engine.resume()
            }
        },
        update = { view ->
            view.visibility = if (interactive) android.view.View.VISIBLE else android.view.View.INVISIBLE
            view.importantForAccessibility = if (interactive) android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                else android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        },
    )

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (interactive && !loaded) HintPill("正在加载地图…")
        AnimatedVisibility(
            visible = pinning,
            enter = fadeIn(tween(LovelyTokens.CrosshairFadeInMs)),
            exit = fadeOut(tween(LovelyTokens.CrosshairFadeOutMs)),
        ) {
            val crosshair = Accent
            Canvas(Modifier.size(42.dp)) {
                drawCircle(Color.Black.copy(alpha = 0.44f), radius = 14.dp.toPx())
                drawCircle(crosshair, radius = 11.dp.toPx(), style = Stroke(2.dp.toPx()))
                drawCircle(Color.White, radius = 2.dp.toPx())
            }
        }
    }
}

// Keep gestures on the overlay even where there are no list rows or controls.
private fun Modifier.blockMapTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent() }
}

@Composable
private fun SpotListOverlay(
    spots: List<Spot>,
    myLocation: GeoPoint?,
    query: SpotQuery,
    sort: SpotSort,
    onQuery: (SpotQuery) -> Unit,
    onSort: (SpotSort) -> Unit,
    mapAvailable: Boolean,
    onOpen: (Spot) -> Unit,
    onEdit: (Spot) -> Unit,
    onDelete: (Spot) -> Unit,
) {
    val filtered = query.active
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .blockMapTouches(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 580.dp).fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 72.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 筛选为空时也要留着 chips，否则筛到 0 条就没地方取消
            item(key = "controls") {
                SpotListControls(query, sort, sortByDistanceAvailable = myLocation != null, onQuery, onSort)
            }
            if (spots.isEmpty()) item(key = "empty") {
                Column(
                    Modifier.fillMaxWidth().padding(top = 60.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Lucide.MapPin, null, Modifier.size(34.dp), tint = SecondaryLabel)
                    Spacer(Modifier.height(12.dp))
                    Text(if (filtered) "没有符合筛选的点位" else "还没有拍摄点位", style = MaterialTheme.typography.titleMedium)
                    if (!filtered) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (mapAvailable) "回到地图，轻点 ＋ 标注机位" else "地图暂不可用",
                            style = MaterialTheme.typography.bodySmall,
                            color = MapMuted,
                        )
                    }
                }
            }
            items(spots, key = { it.id }) { spot ->
                SpotRow(
                    spot = spot,
                    distance = myLocation?.let { GeoUtils.distanceMeters(it, GeoPoint(spot.lat, spot.lng)) },
                    onOpen = { onOpen(spot) },
                    onEdit = { onEdit(spot) },
                    onDelete = { onDelete(spot) },
                )
            }
        }
        // 分段控件和按钮栈浮在列表上、自身没有底板；滚上去的行与它们叠字。顶部淡出一段，把内容压在浮层下面。
        val fade = MaterialTheme.colorScheme.background
        Box(
            Modifier.fillMaxWidth().height(LIST_TOP_FADE)
                .background(Brush.verticalGradient(0.72f to fade, 1f to fade.copy(alpha = 0f))),
        )
    }
}

/** 列表内容从 72dp 开始；淡出区盖住浮层那一条，再多留一点渐变。 */
private val LIST_TOP_FADE = 96.dp

/** 列表顶部：一行排序（单选）+ 三行筛选（可组合）。每行横向滚动，右侧让出地图按钮列。 */
@Composable
private fun SpotListControls(
    query: SpotQuery,
    sort: SpotSort,
    sortByDistanceAvailable: Boolean,
    onQuery: (SpotQuery) -> Unit,
    onSort: (SpotSort) -> Unit,
) {
    @Composable
    fun ChipRow(title: String, content: @Composable () -> Unit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = SecondaryLabel, modifier = Modifier.width(36.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) { content() }
        }
    }
    fun <T> Set<T>.toggle(value: T) = if (value in this) this - value else this + value

    Column(Modifier.padding(end = 64.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChipRow("排序") {
            SpotSort.entries.forEach { option ->
                ChoiceChip(
                    selected = sort == option,
                    onClick = { onSort(option) },
                    // 没定位时「距离」实际按最近更新排，标出来免得误会
                    label = if (option == SpotSort.DISTANCE && !sortByDistanceAvailable) "距离（待定位）" else option.label,
                )
            }
        }
        ChipRow("筛选") {
            ChoiceChip(selected = !query.active, onClick = { onQuery(SpotQuery()) }, label = "全部")
            ChoiceChip(selected = query.starOnly, onClick = { onQuery(query.copy(starOnly = !query.starOnly)) }, label = "收藏")
            SpotOrigin.entries.forEach { origin ->
                ChoiceChip(
                    selected = query.origin == origin,
                    onClick = { onQuery(query.copy(origin = if (query.origin == origin) null else origin)) },
                    label = origin.label,
                )
            }
        }
        ChipRow("类型") {
            SpotKind.entries.forEach { kind ->
                ChoiceChip(selected = kind in query.kinds, onClick = { onQuery(query.copy(kinds = query.kinds.toggle(kind))) }, label = kind.label)
            }
        }
        ChipRow("时段") {
            SPOT_TIME_PRESETS.forEach { time ->
                ChoiceChip(selected = time in query.times, onClick = { onQuery(query.copy(times = query.times.toggle(time))) }, label = time)
            }
        }
    }
}

@Composable
private fun SpotRow(
    spot: Spot,
    distance: Double?,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    SurfaceCard(onClick = onOpen, contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        spot.name.ifBlank { "未命名点位" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        spot.kind.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = SecondaryLabel,
                        modifier = Modifier
                            .clip(LovelyTokens.SmallTagShape)
                            .background(Fill2)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        distance?.let { append(GeoUtils.formatDistance(it)).append(" · ") }
                        append(if (spot.bestTime.isBlank()) "未设时段" else spot.bestTime)
                        spot.facing?.let { append(" · 朝").append(GeoUtils.compassLabel(it)) }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryLabel,
                )
            }
            IconButtonSmall(Lucide.Pencil, SecondaryLabel, "编辑", onEdit)
            IconButtonSmall(Lucide.Trash2, MaterialTheme.colorScheme.error, "删除", onDelete)
        }
    }
}

// ---- 选中卡片 --------------------------------------------------------------

/**
 * 选中点的底部卡，两态（参考笔记 §2.4 / §4）：
 * - **折叠态**（默认）：名称 + 距离/类型 + 收藏/编辑/展开/关闭 + 布光与导航，地图上下文不丢；
 * - **展开态**：再补时段/朝向/精度、标签、备注，以及合集来源点的「取消收录」。
 *
 * 这里只切内容、不进全屏，也不替换成 BottomSheetScaffold（§11 手势冲突）。
 */
@Composable
private fun SpotSummaryCard(
    spot: Spot,
    distanceMeters: Double?,
    sceneName: String?,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onEdit: () -> Unit,
    onRepin: () -> Unit,
    onClose: () -> Unit,
    onToggleStar: () -> Unit,
    onNavigate: () -> Unit,
    onApplyScene: () -> Unit,
    onUncollect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .mapPanel()
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    spot.name.ifBlank { "未命名点位" },
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    buildString {
                        distanceMeters?.let { append(GeoUtils.formatDistance(it)).append(" · ") }
                        append(spot.kind.label)
                        if (spot.sourceCollectionId != null) append(" · 来自合集")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButtonSmall(
                icon = if (spot.star) Icons.Rounded.Star else Lucide.Star,
                tint = if (spot.star) Accent else SecondaryLabel,
                description = if (spot.star) "取消收藏" else "收藏",
                onClick = onToggleStar,
            )
            if (sceneName != null) IconButtonSmall(Lucide.Pencil, MapMuted, "编辑", onEdit)
            IconButtonSmall(
                icon = if (expanded) Lucide.ChevronDown else Lucide.ChevronUp,
                tint = MapMuted,
                description = if (expanded) "收起档案" else "展开档案",
                onClick = onToggleExpand,
            )
            IconButtonSmall(Lucide.X, MapMuted, "关闭点位详情", onClose)
        }

        if (expanded) {
            if (spot.bestTime.isNotBlank() || spot.facing != null || spot.accuracyMeters > 0f) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(Accent))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        buildString {
                            if (spot.bestTime.isNotBlank()) append(spot.bestTime)
                            if (spot.facing != null) {
                                if (isNotEmpty()) append(" · ")
                                append("机位朝").append(GeoUtils.compassLabel(spot.facing))
                            }
                            if (spot.accuracyMeters > 0f) {
                                if (isNotEmpty()) append(" · ")
                                append("精度 ±").append(spot.accuracyMeters.toInt()).append(" m")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // 只展示，不写回 Spot.bestTime（R1：时段仍由用户/合集档案提供）
            val sunLine = remember(spot.lat, spot.lng, spot.facing) {
                SunCalc.brief(spot.lat, spot.lng, spot.facing, ZonedDateTime.now())
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.Sunset, null, Modifier.size(14.dp), tint = SecondaryLabel)
                Spacer(Modifier.width(6.dp))
                Text(sunLine, style = MaterialTheme.typography.bodySmall, color = SecondaryLabel)
            }

            if (spot.tags.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    spot.tags.forEach { tag ->
                        Text(
                            tag,
                            style = MaterialTheme.typography.labelSmall,
                            color = SecondaryLabel,
                            modifier = Modifier
                                .clip(LovelyTokens.TagShape)
                                .background(Fill2)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            if (spot.note.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    spot.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "重新对位",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .clip(LovelyTokens.SmallTagShape)
                        .background(Fill2)
                        .pressable(onClick = onRepin)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                )
                if (spot.sourceCollectionId != null) {
                    Text(
                        "从地点合集收录 · 取消收录",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .clip(LovelyTokens.SmallTagShape)
                            .background(Fill2)
                            .pressable(onClick = onUncollect)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IosSecondaryButton(onClick = if (sceneName == null) onEdit else onApplyScene, modifier = Modifier.weight(1f)) {
                Text(sceneName?.let { "布光 · $it" } ?: "编辑档案", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IosButton(onClick = onNavigate, modifier = Modifier.weight(1f)) {
                Icon(Lucide.Navigation2, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("导航")
            }
        }
    }
}

// ---- 标注模式 --------------------------------------------------------------

@Composable
private fun PinningBar(
    title: String,
    point: GeoPoint?,
    busy: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .mapPanel()
            .padding(14.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(
            point?.let { String.format(Locale.US, "%.5f, %.5f", it.lat, it.lng) } ?: "正在获取地图坐标",
            style = MaterialTheme.typography.bodySmall,
            color = MapMuted,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IosSecondaryButton(onClick = onCancel, enabled = !busy, modifier = Modifier.weight(1f)) { Text("取消") }
            IosButton(onClick = onConfirm, enabled = !busy, modifier = Modifier.weight(1f)) {
                Text(if (busy) "读取地址…" else "就这里")
            }
        }
    }
}

// ---- 小组件 ----------------------------------------------------------------

/**
 * Apple Maps / lovelymaid SideBar 风格浮板：伪玻璃 + 软阴影，不用 blur。
 * 底图 GL 每帧重绘，真毛玻璃会让每层面板每帧重做模糊合成，是卡顿放大器。
 * 阴影、圆角、透明度统一取自 [LovelyTokens]。
 */
@Composable
internal fun Modifier.mapPanel(shape: Shape = LovelyTokens.PanelShape): Modifier =
    shadow(
        LovelyTokens.PanelElevation,
        shape,
        ambientColor = LovelyTokens.ShadowAmbient,
        spotColor = LovelyTokens.ShadowSpot,
    )
        .clip(shape)
        .background(MapPanel)
        .border(1.dp, glassRim(), shape)

/** Glisse toolbar group: several buttons on one glass capsule. */
@Composable
private fun MapButtonStack(modifier: Modifier = Modifier, buttons: List<@Composable () -> Unit>) {
    Column(modifier.width(LovelyTokens.ButtonStackWidth).mapPanel(Capsule)) {
        Spacer(Modifier.height(4.dp))
        buttons.forEach { it() }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun MapRoundButton(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    plain: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        (if (plain) modifier.size(LovelyTokens.TouchTarget)
         else modifier.size(LovelyTokens.TouchTarget).mapPanel(Capsule))
            .pressable(enabled = !loading, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = Accent,
                strokeWidth = 2.dp,
            )
        } else {
            Icon(icon, description, Modifier.size(20.dp), tint = tint)
        }
    }
}

@Composable
internal fun IconButtonSmall(icon: ImageVector, tint: Color, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(LovelyTokens.TouchTarget).clip(CircleShape).pressable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, Modifier.size(19.dp), tint = tint)
    }
}

@Composable
private fun HintPill(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        modifier = Modifier.mapPanel(LovelyTokens.PillShape).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** 唤起第三方地图。只导到点位，室内目标靠点位的入口说明兜底。 */
internal fun openExternalNavigation(context: Context, title: String, lat: Double, lng: Double) {
    val name = Uri.encode(title)
    val candidates = listOf(
        "androidamap://viewMap?sourceApplication=OFPhotools&poiname=$name&lat=$lat&lon=$lng&dev=0",
        "qqmap://map/marker?marker=coord:$lat,$lng;title:$name&referer=OFPhotools",
        "geo:$lat,$lng?q=$lat,$lng($name)",
    ).map(Uri::parse)
    candidates.forEach { uri ->
        val launched = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }.isSuccess
        if (launched) return
    }
}

/**
 * 准星坐标刷新节流。
 *
 * 拖地图时 `onCameraChange` 每帧都回调，直接写 Compose 状态会让整页（地图、面板、
 * 筛选条）跟着重组，拖动看着发飘。这里把坐标刷新压到 20fps——手指在动，数字照样
 * 跟得上，但少了三分之二的重组。
 */
private class PinTick(private val intervalMs: Long = 50L) {
    private var lastAt = 0L

    fun accept(): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastAt < intervalMs) return false
        lastAt = now
        return true
    }
}
