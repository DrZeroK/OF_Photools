package com.zerok.lighthub.ui.places

import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Map
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.Navigation
import com.composables.icons.lucide.Navigation2
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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
import com.zerok.lighthub.ui.theme.SecondaryLabel
import com.zerok.lighthub.ui.theme.SegmentedControl
import com.zerok.lighthub.ui.theme.SurfaceCard
import com.zerok.lighthub.ui.theme.pressable
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class PlaceMode(val label: String) { SPOT("外景"), STUDIO("影棚") }

private val MapPanel: Color @Composable get() = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
private val MapMuted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val MapPanelShape = RoundedCornerShape(20.dp)
private const val SEARCH_MARKER_ID = "search-result"

@Composable
fun PlacesScreen(
    places: PlaceRepository,
    scenes: List<Scene>,
    active: Boolean,
    onNewSpot: (Spot) -> Unit,
    onEditSpot: (Spot) -> Unit,
    onApplyScene: (Scene) -> Unit,
) {
    val context = LocalContext.current
    val spots by places.spots.collectAsState()
    val dark = LocalDarkAppearance.current
    val mapEngine = remember(context) { MapEngines.create(context, dark) }

    var mode by remember { mutableStateOf(PlaceMode.SPOT) }
    var listOpen by remember { mutableStateOf(!mapEngine.available) }
    var selectedId by remember { mutableStateOf(PlaceMapSession.selectedId) }
    var kindFilter by remember { mutableStateOf<SpotKind?>(null) }
    var onlyStar by remember { mutableStateOf(false) }
    var pinning by remember { mutableStateOf(false) }
    var pinnedPoint by remember { mutableStateOf<GeoPoint?>(null) }
    var myLocation by remember { mutableStateOf(PlaceMapSession.recentFix()) }
    var locating by remember { mutableStateOf(false) }
    var follow by remember { mutableStateOf(LocationFollow.FREE) }
    var autoCenter by remember { mutableStateOf(PlaceMapSession.camera == null) }
    val mapBearing = remember { mutableFloatStateOf(0f) }
    // 准星坐标节流：拖动时相机每帧都在回调，逐帧写状态会让整个地点页跟着重组。
    val pinTick = remember { PinTick() }
    var locationError by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchResult by remember { mutableStateOf<MapSearchResult?>(null) }
    val showMap = active && mode == PlaceMode.SPOT && !listOpen
    LaunchedEffect(mapEngine, dark, showMap) {
        if (showMap) mapEngine.setDarkAppearance(dark)
    }

    fun hasLocationPermission() = listOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    ).any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    var locationAllowed by remember { mutableStateOf(hasLocationPermission()) }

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
        locationError = if (locationAllowed) null else "未开启定位权限"
    }

    fun locateOnMap() {
        locationAllowed = hasLocationPermission()
        if (locationAllowed) {
            locationError = null
            val point = PlaceMapSession.recentFix()
            when {
                point == null -> locating = true
                follow == LocationFollow.NORTH_UP -> setFollow(LocationFollow.HEADING_UP)
                else -> centerNorth(point)
            }
        } else {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }

    LaunchedEffect(showMap) {
        if (!showMap) {
            locating = false
        } else {
            locationAllowed = hasLocationPermission()
        }
    }

    LaunchedEffect(locating) {
        if (locating) {
            delay(8_000)
            locating = false
            locationError = "无法获取位置，请重试"
        }
    }

    DisposableEffect(Unit) {
        onDispose { PlaceMapSession.selectedId = selectedId }
    }

    val visibleSpots = remember(spots, kindFilter, onlyStar) {
        spots.filter { (kindFilter == null || it.kind == kindFilter) && (!onlyStar || it.star) }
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

    fun newSpot(point: GeoPoint) {
        onNewSpot(Spot(name = "", lat = point.lat, lng = point.lng))
    }

    BackHandler(active && (mode == PlaceMode.STUDIO || pinning || (listOpen && mapEngine.available) ||
        selected != null || searchResult != null)) {
        when {
            mode == PlaceMode.STUDIO -> mode = PlaceMode.SPOT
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
        SpotMap(
            engine = mapEngine,
            spots = visibleSpots,
            selectedId = selected?.id,
            searchResult = searchResult,
            locationEnabled = showMap && locationAllowed,
            interactive = showMap,
            pageVisible = active,
            pinning = showMap && pinning,
            onMarkerClick = { id ->
                if (showMap && !pinning && id != SEARCH_MARKER_ID) {
                    visibleSpots.firstOrNull { it.id == id }?.let { openSpot(it, fromList = false) }
                }
            },
            onLongPress = { point -> if (showMap && !pinning) newSpot(point) },
            onLocation = { fix ->
                val point = fix.point?.takeUnless { it.lat == 0.0 && it.lng == 0.0 }
                if (showMap && point != null) {
                    PlaceMapSession.saveFix(point, fix.accuracyMeters, fix.address)
                    if (myLocation?.let { GeoUtils.distanceMeters(it, point) < 5.0 } != true) myLocation = point
                    if ((locating || autoCenter) && !pinning && selectedId == null && searchResult == null) {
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
                setFollow(LocationFollow.FREE)
            },
            onCenterMoving = { center -> if (pinning && pinTick.accept()) pinnedPoint = center },
            onCenterChanged = { center, zoom ->
                if (pinning) pinnedPoint = center
                PlaceMapSession.camera = center
                PlaceMapSession.zoom = zoom
            },
            onMapTap = {
                if (showMap && !pinning) {
                    selectedId = null
                    searchResult = null
                }
            },
        )
        if (!active) return@BoxWithConstraints

        if (searchOpen) {
            PlaceSearchDialog(
                spots = spots,
                engine = mapEngine,
                onDismiss = { searchOpen = false },
                onSpot = { spot ->
                    searchOpen = false
                    onlyStar = false
                    kindFilter = null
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
            )
        }

        AnimatedVisibility(
            visible = showMap,
            modifier = Modifier.align(if (wide) Alignment.BottomStart else Alignment.BottomCenter),
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(120)),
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
                    (fadeIn(tween(200, delayMillis = 35)) + slideInVertically(tween(240)) { it / 5 })
                        .togetherWith(fadeOut(tween(125)) + slideOutVertically(tween(170)) { it / 7 })
                        .using(SizeTransform(clip = false) { _, _ -> tween(240) })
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
                                pinning = true
                                selectedId = null
                                autoCenter = false
                                setFollow(LocationFollow.FREE)
                            }
                        },
                    )
                    BottomPanel.Pin -> PinningBar(
                        point = pinnedPoint,
                        onCancel = { pinning = false },
                        onConfirm = {
                            mapEngine.center()?.let { point ->
                                pinning = false
                                newSpot(point)
                            }
                        },
                    )
                    is BottomPanel.Detail -> {
                        val spot = panel.spot
                        val scene = scenes.firstOrNull { it.id == spot.sceneId }
                        SpotSummaryCard(
                            spot = spot,
                            distanceMeters = myLocation?.let { GeoUtils.distanceMeters(it, GeoPoint(spot.lat, spot.lng)) },
                            sceneName = scene?.name,
                            onEdit = { onEditSpot(spot) },
                            onClose = { selectedId = null },
                            onToggleStar = { places.toggleStar(spot.id) },
                            onNavigate = { openExternalNavigation(context, spot) },
                            onApplyScene = { scene?.let(onApplyScene) },
                        )
                    }
                }
            }
        }

        if (listOpen && mode == PlaceMode.SPOT) {
            val ordered = remember(visibleSpots, myLocation) {
                val location = myLocation
                if (location == null) visibleSpots.sortedByDescending { it.updatedAt }
                else visibleSpots.sortedBy { GeoUtils.distanceMeters(location, GeoPoint(it.lat, it.lng)) }
            }
            SpotListOverlay(
                spots = ordered,
                myLocation = myLocation,
                filtered = onlyStar || kindFilter != null,
                mapAvailable = mapEngine.available,
                onOpen = { openSpot(it, fromList = true) },
                onEdit = onEditSpot,
                onDelete = { places.remove(it.id) },
            )
            Box(Modifier.align(Alignment.BottomCenter).padding(14.dp).widthIn(max = 460.dp).mapPanel().padding(10.dp)) {
                PlaceSearchBar(Modifier.fillMaxWidth()) { searchOpen = true }
            }
        }

        if (mode == PlaceMode.STUDIO) {
            StudioPlaceholder(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).blockMapTouches()) {
                mode = PlaceMode.SPOT
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(148.dp).mapPanel(RoundedCornerShape(13.dp)).padding(3.dp)) {
                SegmentedControl(
                    options = PlaceMode.entries.map { it.label },
                    selected = mode.ordinal,
                    onSelect = {
                        pinning = false
                        mode = PlaceMode.entries[it]
                    },
                )
            }
            Spacer(Modifier.weight(1f))
        }

        if (mode == PlaceMode.SPOT) {
            val buttons = buildList<@Composable () -> Unit> {
                if (!pinning && mapEngine.available) add {
                    MapRoundButton(
                        if (listOpen) Lucide.Map else Lucide.List,
                        if (listOpen) "返回地图" else "查看点位列表",
                        plain = true,
                    ) { listOpen = !listOpen }
                }
                if (!pinning) add {
                    PlaceFilter(
                        onlyStar = onlyStar,
                        kind = kindFilter,
                        onSelect = { star, kind ->
                            onlyStar = star
                            kindFilter = kind
                            selectedId = null
                        },
                    )
                }
                if (showMap && !pinning) add {
                    MapRoundButton(
                        if (follow == LocationFollow.HEADING_UP) Lucide.Navigation2 else Lucide.Navigation,
                        when {
                            locating -> "正在定位"
                            follow == LocationFollow.NORTH_UP -> "按设备朝向旋转"
                            follow == LocationFollow.HEADING_UP -> "恢复北朝上并定位"
                            else -> "我的位置"
                        },
                        loading = locating,
                        tint = if (myLocation == null) MaterialTheme.colorScheme.onSurface
                        else if (dark) Color(0xFF0A84FF) else Color(0xFF007AFF),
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
                if (showMap) MapCompass(mapBearing) {
                    autoCenter = false
                    setFollow(LocationFollow.FREE)
                    mapEngine.resetNorth()
                }
            }
        }

        if (showMap && !pinning) {
            AnimatedVisibility(
                visible = locationError != null || searchResult != null,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 70.dp, start = 64.dp, end = 64.dp),
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(160)),
            ) {
                (searchResult?.name ?: locationError)?.let { HintPill(it) }
            }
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
        Modifier.fillMaxWidth().mapPanel().padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PlaceSearchBar(Modifier.weight(1f), onSearch)
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Accent).pressable(onClick = onAdd),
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
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Fill2)
            .pressable(onClick = onSearch)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Lucide.Search, null, Modifier.size(21.dp), tint = MapMuted)
        Text("搜索点位或地址", style = MaterialTheme.typography.bodyLarge, color = MapMuted)
    }
}

@Composable
private fun MapCompass(bearingState: FloatState, onNorth: () -> Unit) {
    val bearing = bearingState.floatValue
    val fromNorth = (bearing + 180f).mod(360f) - 180f
    if (abs(fromNorth) < 2f) return
    val label = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(bearing / 45f).roundToInt().mod(8)]
    val ticks = MaterialTheme.colorScheme.outline
    Box(
        Modifier.size(48.dp)
            .mapPanel(RoundedCornerShape(24.dp))
            .pressable(onClick = onNorth)
            .semantics { contentDescription = "指南针，点按恢复北朝上" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            repeat(12) { tick ->
                rotate(tick * 30f - bearing) {
                    if (tick == 0) {
                        val y = center.y - r * 0.83f
                        val north = Path().apply {
                            moveTo(center.x, y)
                            lineTo(center.x - 3.dp.toPx(), y + 6.dp.toPx())
                            lineTo(center.x + 3.dp.toPx(), y + 6.dp.toPx())
                            close()
                        }
                        drawPath(north, Color(0xFFFF3B30))
                    } else {
                        drawLine(ticks, Offset(center.x, center.y - r * 0.81f),
                            Offset(center.x, center.y - r * 0.65f), strokeWidth = 1.dp.toPx())
                    }
                }
            }
        }
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun PlaceFilter(onlyStar: Boolean, kind: SpotKind?, onSelect: (Boolean, SpotKind?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = if (onlyStar) "收藏" else kind?.label
    Box {
        MapRoundButton(
            Lucide.SlidersHorizontal,
            if (label == null) "筛选点位" else "筛选点位，当前为$label",
            tint = if (label == null) MaterialTheme.colorScheme.onSurface else Accent,
            plain = true,
        ) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            fun select(star: Boolean, type: SpotKind?) {
                onSelect(star, type)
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
    selectedId: String?,
    searchResult: MapSearchResult?,
    locationEnabled: Boolean,
    interactive: Boolean,
    pageVisible: Boolean,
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

    val markers = remember(spots, selectedId, searchResult) {
        buildList {
            spots.forEach { spot -> add(MapMarker(
                id = spot.id,
                point = GeoPoint(spot.lat, spot.lng),
                kind = if (spot.star) MarkerKind.STAR else MarkerKind.MINE,
                selected = spot.id == selectedId,
            )) }
            searchResult?.let { add(MapMarker(SEARCH_MARKER_ID, it.point, MarkerKind.CURATED, selected = true)) }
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

    LaunchedEffect(markers) {
        engine.setMarkers(markers) { id -> markerClick(id) }
    }

    LaunchedEffect(locationEnabled) {
        engine.setMyLocationEnabled(locationEnabled)
    }

    // 页面不在前台时停掉地图渲染循环，别让 TEXTURE 视图在后台空转 60fps
    LaunchedEffect(pageVisible) {
        engine.setVisible(pageVisible)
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
                engine.attach(it)
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) engine.resume()
            }
        },
        update = { view ->
            view.visibility = if (interactive) android.view.View.VISIBLE else android.view.View.INVISIBLE
            view.alpha = if (loaded) 1f else 0f
            view.importantForAccessibility = if (interactive) android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                else android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        },
    )

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (interactive && !loaded) HintPill("正在加载地图…")
        AnimatedVisibility(visible = pinning, enter = fadeIn(tween(160)), exit = fadeOut(tween(130))) {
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
    filtered: Boolean,
    mapAvailable: Boolean,
    onOpen: (Spot) -> Unit,
    onEdit: (Spot) -> Unit,
    onDelete: (Spot) -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .blockMapTouches(),
        contentAlignment = Alignment.TopCenter,
    ) {
        if (spots.isEmpty()) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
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
        } else {
            LazyColumn(
                modifier = Modifier.widthIn(max = 580.dp).fillMaxSize().navigationBarsPadding(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 72.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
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
                            .clip(RoundedCornerShape(6.dp))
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

@Composable
private fun SpotSummaryCard(
    spot: Spot,
    distanceMeters: Double?,
    sceneName: String?,
    onEdit: () -> Unit,
    onClose: () -> Unit,
    onToggleStar: () -> Unit,
    onNavigate: () -> Unit,
    onApplyScene: () -> Unit,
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
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryLabel,
                )
            }
            IconButtonSmall(
                icon = if (spot.star) Icons.Rounded.Star else Lucide.Star,
                tint = if (spot.star) Accent else SecondaryLabel,
                description = if (spot.star) "取消收藏" else "收藏",
                onClick = onToggleStar,
            )
            if (sceneName != null) IconButtonSmall(Lucide.Pencil, MapMuted, "编辑", onEdit)
            IconButtonSmall(Lucide.X, MapMuted, "关闭点位详情", onClose)
        }

        if (spot.bestTime.isNotBlank() || spot.facing != null || spot.accuracyMeters > 0f) {
            Spacer(Modifier.height(8.dp))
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
                            .clip(RoundedCornerShape(8.dp))
                            .background(Fill2)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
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
    point: GeoPoint?,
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
        Text("拖动地图，把准星对准机位", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            point?.let { String.format(Locale.US, "%.5f, %.5f", it.lat, it.lng) } ?: "正在获取地图坐标",
            style = MaterialTheme.typography.bodySmall,
            color = MapMuted,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IosSecondaryButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("取消") }
            IosButton(onClick = onConfirm, modifier = Modifier.weight(1f)) { Text("就这里") }
        }
    }
}

// ---- 影棚占位 --------------------------------------------------------------

@Composable
private fun StudioPlaceholder(modifier: Modifier = Modifier, onSwitchToSpot: () -> Unit) {
    Column(
        modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Lucide.MapPin, null, Modifier.size(36.dp), tint = SecondaryLabel)
        Spacer(Modifier.height(14.dp))
        Text("影棚尚未开放", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(20.dp))
        IosSecondaryButton(onClick = onSwitchToSpot) { Text("去看外景点位") }
    }
}

// ---- 小组件 ----------------------------------------------------------------

@Composable
// Apple Maps panels: no outline, just a soft diffuse shadow lifting them off the map.
private fun Modifier.mapPanel(shape: RoundedCornerShape = MapPanelShape): Modifier =
    shadow(12.dp, shape, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.22f))
        .clip(shape)
        .background(MapPanel)

/** Apple Maps-style vertical button stack: one panel, hairlines between buttons. */
@Composable
private fun MapButtonStack(modifier: Modifier = Modifier, buttons: List<@Composable () -> Unit>) {
    Column(modifier.width(44.dp).mapPanel(RoundedCornerShape(12.dp))) {
        buttons.forEachIndexed { index, button ->
            if (index > 0) {
                Box(
                    Modifier.padding(horizontal = 8.dp).fillMaxWidth().height(0.5.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
            button()
        }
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
        (if (plain) modifier.size(44.dp) else modifier.size(44.dp).mapPanel(RoundedCornerShape(12.dp)))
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
private fun IconButtonSmall(icon: ImageVector, tint: Color, description: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).pressable(onClick = onClick), contentAlignment = Alignment.Center) {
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
        modifier = Modifier.mapPanel(RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** 唤起第三方地图。只导到点位，室内目标靠点位的入口说明兜底。 */
private fun openExternalNavigation(context: Context, spot: Spot) {
    val name = Uri.encode(spot.name.ifBlank { "拍摄点位" })
    val candidates = listOf(
        "androidamap://viewMap?sourceApplication=OFPhotools&poiname=$name&lat=${spot.lat}&lon=${spot.lng}&dev=0",
        "qqmap://map/marker?marker=coord:${spot.lat},${spot.lng};title:$name&referer=OFPhotools",
        "geo:${spot.lat},${spot.lng}?q=${spot.lat},${spot.lng}($name)",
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
