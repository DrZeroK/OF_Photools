package com.zerok.lighthub.map

import android.content.Context
import android.location.Location
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import com.amap.api.location.AMapLocationClient
import com.amap.api.location.AMapLocationClientOption
import com.amap.api.maps.AMap
import com.amap.api.maps.AMapOptions
import com.amap.api.maps.LocationSource
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.MapsInitializer
import com.amap.api.maps.model.BitmapDescriptor
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.CameraPosition
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.MyLocationStyle
import com.amap.api.services.core.LatLonPoint
import com.amap.api.services.core.ServiceSettings
import com.amap.api.services.geocoder.GeocodeSearch
import com.amap.api.services.geocoder.RegeocodeQuery
import com.amap.api.services.poisearch.PoiSearchV2
import com.zerok.lighthub.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 标注位图的缓存 key：名称参与 key，改名会生成新图，旧图由缓存上限淘汰。 */
private data class IconKey(
    val kind: MarkerKind,
    val selected: Boolean,
    val level: MarkerLevel,
    val icon: String?,
    val label: String?,
)

/** 一次渲染快照，用于差量判断：分组 / 档位 / 气泡可见性没变就不重绘这枚图钉。 */
private data class RenderedState(
    val group: MarkerGroup,
    val level: MarkerLevel,
    val showLabel: Boolean,
)

/** 高德地图实现。根据应用外观切换底图并复用当前视角。 */
class AMapEngine(private val context: Context, private var dark: Boolean) : MapEngine {

    // 导航底图会额外绘制加油站、道路箭头等 POI；点位管理只需要标准/夜间底图。
    private fun mapType(): Int = if (dark) AMap.MAP_TYPE_NIGHT else AMap.MAP_TYPE_NORMAL

    override fun setDarkAppearance(dark: Boolean) {
        if (this.dark == dark) return
        this.dark = dark
        aMap?.let { map ->
            map.mapType = mapType()
            configureBaseMap(map)
        }
    }

    override val available: Boolean = true

    private var mapView: MapView? = null
    private var aMap: AMap? = null
    private val markers = mutableMapOf<String, Pair<RenderedState, Marker>>()
    private val iconCache = HashMap<IconKey, BitmapDescriptor>()
    private val clusterIconCache = HashMap<Int, BitmapDescriptor>()
    /** 上层给的全量点位。相机变化要重新聚合，不能只存上一次 addMarker 的结果。 */
    private var latestMarkers: List<MapMarker> = emptyList()
    /** 当前渲染出的分组；点聚合点时靠它反查中心与成员。 */
    private val renderedGroups = HashMap<String, MarkerGroup>()
    /** 当前已渲染的档位。相机每帧都回调，只在跨阈值时重绘，别把 setIcon 放进每帧路径。 */
    private var renderedLevel: MarkerLevel? = null
    private var markerClick: (String) -> Unit = {}
    private var mapClick: (GeoPoint) -> Unit = {}
    private var mapLongPress: (GeoPoint) -> Unit = {}
    private var centerMoving: ((GeoPoint) -> Unit)? = null
    private var centerChanged: (GeoPoint, Float) -> Unit = { _, _ -> }
    private var loaded: () -> Unit = {}
    private var locationChanged: (LocationFix) -> Unit = {}
    private var bearingChanged: (Float) -> Unit = {}
    private var mapGesture: () -> Unit = {}
    private var resumed = false
    private var visible = true
    private var running = false
    private var mapResumed = false
    private var locationEnabled = false
    private var locationFollow = LocationFollow.FREE
    private var locationIcon: BitmapDescriptor? = null
    private var externalLocationClient: AMapLocationClient? = null
    private var sourceListener: LocationSource.OnLocationChangedListener? = null
    private var configuredFollow: LocationFollow? = null
    /** 最近一次给定位图层用的位置。图层重新激活时直接补上，不重新定位。 */
    private var lastDisplayFix: Location? = null

    /**
     * 高德地图图层按 Location.accuracy 画精度圆，误差几十米时就会盖住半屏。
     * 自定义定位源向图层提供 accuracy 接近 0 的副本，真实误差仍通过 [locationChanged] 上报。
     */
    private val locationSource = object : LocationSource {
        // 只接管图层，不在这里启动定位：定位只由用户点按钮触发（[requestLocation]）。
        override fun activate(listener: LocationSource.OnLocationChangedListener) {
            sourceListener = listener
            lastDisplayFix?.let(listener::onLocationChanged)
        }

        override fun deactivate() {
            sourceListener = null
        }
    }

    /** 待恢复的相机位置。attach 时从 [PlaceMapSession] 取，地图加载完成后贴回去。 */
    private var pendingCamera: CameraPosition? = null

    /** 地图还没加载完之前不往外报相机变化：那时报的是高德默认视角，会把缓存冲掉。 */
    private var mapReady = false

    override fun attach(container: ViewGroup) {
        if (mapView != null) return
        // 合规接口：必须在创建 MapView 之前调用，否则底图不渲染。
        runCatching {
            MapsInitializer.updatePrivacyShow(context, true, true)
            MapsInitializer.updatePrivacyAgree(context, true)
            // 只要平面：关掉地形起伏与等高线，既符合「不用 3D」的诉求，也少一层渲染。
            MapsInitializer.setTerrainEnable(false)
            MapsInitializer.setContourLIneEnable(false)
            // 海外（如东京）底图默认关闭，不开就只有空白网格。还需要 Key 开通海外地图服务。
            MapsInitializer.loadWorldVectorMap(true)
        }
        val initialCamera = pendingCamera ?: PlaceMapSession.camera?.let { camera(it, PlaceMapSession.zoom) }
            ?: PlaceMapSession.recentFix()?.let { camera(it, PlaceMapSession.DEFAULT_ZOOM) }
        val options = AMapOptions()
            .mapType(mapType())
            .zoomControlsEnabled(false)
            .scaleControlsEnabled(false)
            .compassEnabled(false)
            .rotateGesturesEnabled(true)
            .tiltGesturesEnabled(false)
        initialCamera?.let(options::camera)
        // SurfaceView 比 TextureView 少一次 GPU 合成；底图全屏时上层 Compose 控件仍可正常覆盖。
        val view = MapView(container.context, options)
        view.onCreate(null)
        container.addView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        mapView = view
        mapReady = false
        aMap = view.map?.apply {
            setRenderFps(RENDER_FPS)
            uiSettings.isMyLocationButtonEnabled = false
            uiSettings.isIndoorSwitchEnabled = false
            // 只做平面图：双指上下拖不再抬相机，同时关掉 3D 楼块（省 GPU，也更像一张平面地图）。
            uiSettings.isTiltGesturesEnabled = false
            showBuildings(false)
            showIndoorMap(false)
            // 替换 SDK 内部定位源：只喂给它极小 accuracy，从根源上消除巨型精度盘。
            setLocationSource(locationSource)
            val slop = ViewConfiguration.get(container.context).scaledTouchSlop.toFloat()
            var downX = 0f
            var downY = 0f
            var gestureReported = false
            setOnMapTouchListener { event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        gestureReported = false
                    }
                    MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_MOVE -> {
                        val dx = event.x - downX
                        val dy = event.y - downY
                        if (!gestureReported && (event.pointerCount > 1 || dx * dx + dy * dy > slop * slop)) {
                            gestureReported = true
                            mapGesture()
                        }
                    }
                }
            }
            setOnMapClickListener { if (mapReady && it != null) mapClick(GeoPoint(it.latitude, it.longitude)) }
            setOnMapLongClickListener { if (mapReady && it != null) mapLongPress(GeoPoint(it.latitude, it.longitude)) }
            setOnMarkerClickListener { marker ->
                if (mapReady) {
                    val id = marker.title.orEmpty()
                    val group = renderedGroups[id]
                    if (group != null && group.isCluster) {
                        // 聚合点内部消化：放大到能散开的比例尺，不把合成 id 抛给上层业务。
                        val next = ((aMap?.cameraPosition?.zoom ?: DEFAULT_ZOOM) + CLUSTER_ZOOM_STEP)
                            .coerceAtMost(ZOOM_CLUSTER_MAX)
                        aMap?.animateCamera(
                            CameraUpdateFactory.newCameraPosition(camera(group.point, next)),
                            250L,
                            null,
                        )
                    } else {
                        markerClick(id)
                    }
                }
                true // 消费点击，避免再弹出自带的 InfoWindow
            }
            setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
                override fun onCameraChange(position: CameraPosition?) {
                    if (!mapReady || pendingCamera != null || position == null) return
                    onZoomChanged(position.zoom)
                    bearingChanged(position.bearing)
                    centerMoving?.invoke(GeoPoint(position.target.latitude, position.target.longitude))
                }

                override fun onCameraChangeFinish(position: CameraPosition?) {
                    // 加载完 + 恢复完之前的变化都是 SDK 自己的默认视角，报出去只会污染缓存。
                    if (!mapReady || pendingCamera != null) return
                    position ?: return
                    // 平面模式的兜底：任何来源（手势残留、saved state）产生的俯仰都压回 0。
                    if (position.tilt > 0.01f) {
                        runCatching { aMap?.moveCamera(CameraUpdateFactory.changeTilt(0f)) }
                    }
                    // 相机稳定后用最终 zoom/中心重算聚合与名称避让；拖动过程中不跑这段。
                    refreshAll()
                    bearingChanged(position.bearing)
                    centerChanged(GeoPoint(position.target.latitude, position.target.longitude), position.zoom)
                }
            })
            // 地图加载完再把待恢复的相机贴回去。attach 时直接 moveCamera 会被首帧的默认视角覆盖。
            // 注意必须直接操作 aMap：走 moveCamera() 时 mapReady 还是 false，会把相机又塞回
            // pendingCamera 然后原样返回 —— 底图就永远停在 SDK 默认的全城视角。
            setOnMapLoadedListener {
                val requested = pendingCamera
                pendingCamera = null
                mapReady = true
                requested?.let { position ->
                    aMap?.moveCamera(CameraUpdateFactory.newCameraPosition(position))
                }
                // 底图加载完后恢复 POI 文字与图标；showMapText 必须在 onMapLoaded 之后调用。
                aMap?.let(::configureBaseMap)
                // setMarkers 可能在加载完成前跑过（那时 mapReady=false 被跳过），这里补一次全量渲染。
                refreshAll()
                (requested ?: initialCamera)?.let { position ->
                    centerChanged(GeoPoint(position.target.latitude, position.target.longitude), position.zoom)
                    bearingChanged(position.bearing)
                }
                loaded()
            }
        }
    }

    override fun resume() {
        resumed = true
        syncRender()
    }

    override fun pause() {
        resumed = false
        syncRender()
    }

    override fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        syncRender()
    }

    /**
     * 切页隐藏时只降帧，不调 onPause：onPause 会让 SurfaceView/底图瓦片重新初始化，
     * 返回地点页时表现为一片空白、拖动时再慢慢加载。只有 Activity 真正退到后台才暂停生命周期。
     */
    private fun syncRender() {
        val view = mapView ?: return
        val shouldRun = resumed && visible
        val needLifecyclePause = !shouldRun && !resumed && mapResumed
        if (shouldRun == running && !needLifecyclePause) return
        running = shouldRun
        if (shouldRun) {
            if (!mapResumed) {
                view.onResume()
                mapResumed = true
            }
            view.visibility = View.VISIBLE
            aMap?.setRenderFps(RENDER_FPS)
        } else {
            view.visibility = View.INVISIBLE
            aMap?.setRenderFps(HIDDEN_RENDER_FPS)
            if (needLifecyclePause) {
                view.onPause()
                mapResumed = false
            }
        }
        applyLocationStyle()
    }

    override fun destroy() {
        pause()
        stopExternalLocationClient()
        sourceListener = null
        markers.clear()
        iconCache.clear()
        clusterIconCache.clear()
        renderedGroups.clear()
        latestMarkers = emptyList()
        renderedLevel = null
        locationIcon = null
        lastDisplayFix = null
        configuredFollow = null
        mapReady = false
        pendingCamera = null
        running = false
        mapResumed = false
        mapView?.onDestroy()
        mapView = null
        aMap = null
    }

    override fun onLoaded(handler: () -> Unit) {
        loaded = handler
        if (mapReady) handler()
    }

    private fun camera(target: GeoPoint, zoom: Float, bearing: Float = 0f) =
        CameraPosition.builder().target(LatLng(target.lat, target.lng)).zoom(zoom).bearing(bearing).tilt(0f).build()

    /**
     * 底图配置。§4.15 起恢复高德标准的 POI 图标与地名文字：找拍摄机位需要地标参照，
     * 「简洁」交给标注侧的聚合与气泡避让负责（见 `reference-app-pitravel-5.20.0.md` §1/§2）。
     *
     * 仍然关掉的只有导航类叠加层与 3D 楼块，与地标/文字无关：路况、道路箭头、施工路段
     * 会把底图变成导航图；3D 楼块既费 GPU 也破坏「平面图」诉求。POI 保持不可点，
     * 避免与我们的 marker 点击 / 长按标注抢手势。`showBuildings(false)` 在 attach 里设置。
     */
    private fun configureBaseMap(map: AMap) {
        runCatching {
            map.showMapText(true)
            map.clearPoiFilter() // 不再添加全屏避让框，底图 POI 图标自然显示
            map.setTrafficEnabled(false)
            map.setConstructingRoadEnable(false)
            map.setRoadArrowEnable(false)
            map.setTouchPoiEnable(false)
        }
    }

    override fun moveCamera(target: GeoPoint, zoom: Float, animate: Boolean, northUp: Boolean) {
        val position = camera(target, zoom, if (northUp) 0f else aMap?.cameraPosition?.bearing ?: 0f)
        if (!mapReady) {
            pendingCamera = position
            return
        }
        val map = aMap ?: return
        val update = CameraUpdateFactory.newCameraPosition(position)
        if (animate) map.animateCamera(update, 250L, null) else map.moveCamera(update)
    }

    override fun resetNorth() {
        val target = center() ?: return
        moveCamera(target, zoom(), northUp = true)
    }

    override fun followLocation(mode: LocationFollow) {
        if (locationFollow == mode) return
        locationFollow = mode
        applyLocationStyle()
    }

    override fun requestLocation() = startExternalLocationClient()

    override fun onLocationChanged(handler: (LocationFix) -> Unit) { locationChanged = handler }
    override fun onBearingChanged(handler: (Float) -> Unit) { bearingChanged = handler }
    override fun onMapGesture(handler: () -> Unit) { mapGesture = handler }

    override suspend fun search(keyword: String): List<MapSearchResult> {
        val near = center()
        return searchPoi(PoiSearchV2.Query(keyword, "").apply {
            pageSize = 12
            location = near?.let { LatLonPoint(it.lat, it.lng) }
        })
    }

    override suspend fun searchNearby(radiusMeters: Int): List<MapSearchResult> {
        val near = center() ?: return emptyList()
        // shortcut: 只取高德分类 110000「风景名胜」（含公园广场）；要加桥梁、建筑等类别时再扩。
        val query = PoiSearchV2.Query("", "110000").apply { pageSize = 20 }
        return searchPoi(query, PoiSearchV2.SearchBound(LatLonPoint(near.lat, near.lng), radiusMeters))
    }

    override suspend fun reverseGeocode(point: GeoPoint): String? = withContext(Dispatchers.IO) {
        ServiceSettings.updatePrivacyShow(context, true, true)
        ServiceSettings.updatePrivacyAgree(context, true)
        runCatching {
            GeocodeSearch(context)
                .getFromLocation(RegeocodeQuery(LatLonPoint(point.lat, point.lng), 100f, GeocodeSearch.AMAP))
                ?.formatAddress?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private suspend fun searchPoi(query: PoiSearchV2.Query, bound: PoiSearchV2.SearchBound? = null): List<MapSearchResult> =
        withContext(Dispatchers.IO) {
            ServiceSettings.updatePrivacyShow(context, true, true)
            ServiceSettings.updatePrivacyAgree(context, true)
            // 高德 POI 坐标本身就是 GCJ-02，直接入库，不再转换
            PoiSearchV2(context, query).apply { bound?.let { setBound(it) } }.searchPOI()?.pois.orEmpty().mapNotNull { poi ->
                val point = poi.latLonPoint ?: return@mapNotNull null
                val name = poi.title?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                MapSearchResult(name, poi.snippet.orEmpty(), GeoPoint(point.latitude, point.longitude))
            }
        }

    override fun setMyLocationEnabled(enabled: Boolean) {
        if (locationEnabled == enabled) return
        locationEnabled = enabled
        applyLocationStyle()
    }

    private fun applyLocationStyle() {
        val map = aMap ?: return
        val enabled = locationEnabled && running
        // 先切换图层状态：这会触发自定义 LocationSource 的 activate/deactivate。
        if (map.isMyLocationEnabled != enabled) map.isMyLocationEnabled = enabled
        if (!enabled) {
            configuredFollow = null
            return
        }
        // 启用定位图层可能重置样式，因此放在 isMyLocationEnabled 之后重新设置。
        if (configuredFollow == locationFollow) return
        val type = when (locationFollow) {
            LocationFollow.FREE -> MyLocationStyle.LOCATION_TYPE_LOCATION_ROTATE_NO_CENTER
            LocationFollow.NORTH_UP -> MyLocationStyle.LOCATION_TYPE_LOCATION_ROTATE
            LocationFollow.HEADING_UP -> MyLocationStyle.LOCATION_TYPE_MAP_ROTATE
        }
        val icon = locationIcon ?: BitmapDescriptorFactory.fromBitmap(locationDot()).also { locationIcon = it }
        map.myLocationStyle = MyLocationStyle()
            .myLocationType(type)
            .myLocationIcon(icon)
            .anchor(0.5f, 0.5f)
            .strokeColor(0x01000000)
            .radiusFillColor(0x01000000)
            .strokeWidth(0f)
        configuredFollow = locationFollow
    }

    private fun startExternalLocationClient() {
        stopExternalLocationClient()
        if (BuildConfig.AMAP_KEY.isBlank()) return
        runCatching {
            AMapLocationClient.updatePrivacyShow(context, true, true)
            AMapLocationClient.updatePrivacyAgree(context, true)
            AMapLocationClient.setApiKey(BuildConfig.AMAP_KEY)
            val client = AMapLocationClient(context.applicationContext)
            val option = AMapLocationClientOption().apply {
                setLocationMode(AMapLocationClientOption.AMapLocationMode.Hight_Accuracy)
                // 单次定位：只在用户点定位按钮时跑一次，拿到结果就停，不在后台刷新。
                setOnceLocation(true)
                // 地址只在第一次成功拿到之前反查，之后不再为它发网络请求。
                setNeedAddress(PlaceMapSession.address == null)
                setHttpTimeOut(10_000L)
            }
            client.setLocationOption(option)
            client.setLocationListener { fix ->
                if (externalLocationClient !== client || fix == null || fix.errorCode != 0) return@setLocationListener
                val lat = fix.latitude
                val lng = fix.longitude
                if (!lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) return@setLocationListener
                // 业务层用真实误差和地址；地图图层用 0.1m 的副本，精度圆就只有一个像素。
                locationChanged(LocationFix(GeoPoint(lat, lng), fix.accuracy, fix.address ?: fix.poiName))
                val displayFix = Location(fix.provider ?: "lighthub").apply {
                    setLatitude(lat)
                    setLongitude(lng)
                    setAccuracy(0.1f)
                    setBearing(fix.bearing)
                    setTime(fix.time)
                    fix.extras?.let { setExtras(android.os.Bundle(it)) }
                }
                lastDisplayFix = displayFix
                sourceListener?.onLocationChanged(displayFix)
                stopExternalLocationClient()
            }
            externalLocationClient = client
            client.startLocation()
        }
    }

    private fun stopExternalLocationClient() {
        val client = externalLocationClient ?: return
        externalLocationClient = null
        runCatching { client.stopLocation() }
        runCatching { client.onDestroy() }
    }

    private fun locationDot(): Bitmap {
        val size = (64 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val center = size / 2f
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cone = size * 0.48f
        paint.shader = RadialGradient(center, center, cone, 0xB0007AFF.toInt(), 0x00007AFF, Shader.TileMode.CLAMP)
        canvas.drawArc(RectF(center - cone, center - cone, center + cone, center + cone), -124f, 68f, true, paint)
        paint.shader = null
        paint.color = android.graphics.Color.WHITE
        paint.setShadowLayer(size * 0.018f, 0f, size * 0.012f, 0x550A253E)
        canvas.drawCircle(center, center, size * 0.142f, paint)
        paint.clearShadowLayer()
        paint.color = 0xFF007AFF.toInt()
        canvas.drawCircle(center, center, size * 0.106f, paint)
        return bitmap
    }

    // ---- 标注渲染（聚合 + 分级 + 名称避让）----------------------------------

    override fun setMarkers(markers: List<MapMarker>, onMarkerClick: (String) -> Unit) {
        markerClick = onMarkerClick
        latestMarkers = markers
        refreshAll()
    }

    /**
     * 一次完整刷新：重新聚合 → 重新做名称避让 → 差量同步覆盖物。
     * 调用点只有三处：点位数据变化、缩放跨档、相机移动结束；onCameraChange 每帧不会走这里。
     */
    private fun refreshAll() {
        val map = aMap ?: return
        if (!mapReady) return // 加载完成前投影无效，onMapLoaded 会补一次
        val zoom = map.cameraPosition?.zoom ?: DEFAULT_ZOOM
        val level = markerLevelFor(zoom)
        renderedLevel = level
        val groups = clusterMarkers(latestMarkers, zoom, CLUSTER_RADIUS_DP)
        renderedGroups.clear()
        groups.forEach { renderedGroups[it.id] = it }
        syncGroups(map, groups, level, resolveVisibleLabels(groups, level))
    }

    /**
     * 把地理坐标投到屏幕，按占位框做名称避让。框覆盖「气泡 + 圆头 + 尖脚」，
     * 用固定 dp 近似即可，不做逐字测量。
     *
     * 聚合点自己不显示名称，但它的数字圆会压住别人的气泡，所以也生成一个**障碍框**
     * 参与避让（`CLUSTER_OBSTACLE_PRIORITY`，低于选中点的 100，选中气泡永远优先）。
     * 返回的集合里即使含聚合组 id 也无副作用：`syncGroups` 里 `!group.isCluster` 会把它滤掉。
     */
    private fun resolveVisibleLabels(groups: List<MarkerGroup>, level: MarkerLevel): Set<String> {
        val map = aMap ?: return emptySet()
        val d = context.resources.displayMetrics.density
        val boxes = groups.mapNotNull { group ->
            val screen = runCatching {
                map.projection.toScreenLocation(LatLng(group.point.lat, group.point.lng))
            }.getOrNull() ?: return@mapNotNull null
            if (group.isCluster) {
                val half = CLUSTER_BOX_DP * d / 2f
                LabelBox(
                    id = group.id,
                    left = screen.x - half,
                    top = screen.y - CLUSTER_BOX_TOP_DP * d,
                    right = screen.x + half,
                    bottom = screen.y - CLUSTER_BOX_BOTTOM_DP * d,
                    priority = CLUSTER_OBSTACLE_PRIORITY,
                )
            } else {
                val marker = group.representative
                // 选中的点不受档位限制，始终参与避让（且优先级最高）。
                if (!(marker.selected || level == MarkerLevel.NAME)) return@mapNotNull null
                if (marker.label.isNullOrBlank()) return@mapNotNull null
                val halfW = LABEL_BOX_W_DP * d / 2f
                LabelBox(
                    id = group.id,
                    left = screen.x - halfW,
                    top = screen.y - LABEL_BOX_H_DP * d,
                    right = screen.x + halfW,
                    bottom = screen.y + LABEL_BOX_FOOT_DP * d,
                    priority = labelPriorityOf(marker),
                )
            }
        }
        return resolveLabelCollisions(boxes, LABEL_PADDING_DP * d)
    }

    /** 差量同步：分组 / 档位 / 气泡可见性没变就不 setIcon，也不 remove/add。 */
    private fun syncGroups(map: AMap, groups: List<MarkerGroup>, level: MarkerLevel, labels: Set<String>) {
        val desired = groups.mapTo(HashSet()) { it.id }
        val iterator = markers.iterator()
        while (iterator.hasNext()) {
            val (id, entry) = iterator.next()
            if (id !in desired) {
                entry.second.remove()
                iterator.remove()
            }
        }
        groups.forEach { group ->
            val rep = group.representative
            val showLabel = !group.isCluster && group.id in labels
            val state = RenderedState(group, level, showLabel)
            val entry = markers[group.id]
            if (entry == null) {
                val pin = map.addMarker(
                    MarkerOptions()
                        .position(LatLng(group.point.lat, group.point.lng))
                        .icon(descriptorFor(group, level, showLabel))
                        .anchor(0.5f, 1f)
                        .zIndex(if (rep.selected) 1f else 0f)
                        .title(group.id),
                ) ?: return@forEach
                markers[group.id] = state to pin
            } else {
                val (previous, pin) = entry
                if (previous.group.point != group.point) {
                    pin.position = LatLng(group.point.lat, group.point.lng)
                }
                pin.zIndex = if (rep.selected) 1f else 0f
                if (previous != state) {
                    pin.setIcon(descriptorFor(group, level, showLabel))
                    markers[group.id] = state to pin
                }
            }
        }
    }

    private fun descriptorFor(group: MarkerGroup, level: MarkerLevel, showLabel: Boolean): BitmapDescriptor =
        if (group.isCluster) clusterIcon(group.count) else icon(group.representative, level, showLabel)

    /**
     * 缩放跨过阈值时整体刷新（名称气泡出现/消失、聚合半径随之变化）。
     * onCameraChange 每帧都进来，但 markerLevelFor 是纯数值比较，真正重绘只在跨阈值时发生。
     */
    private fun onZoomChanged(zoom: Float) {
        if (markerLevelFor(zoom) != renderedLevel) refreshAll()
    }

    override fun onMapClick(handler: (GeoPoint) -> Unit) {
        mapClick = handler
    }

    override fun onMapLongPress(handler: (GeoPoint) -> Unit) {
        mapLongPress = handler
    }

    override fun onCenterMoving(handler: ((GeoPoint) -> Unit)?) {
        centerMoving = handler
    }

    override fun onCenterChanged(handler: (GeoPoint, Float) -> Unit) {
        centerChanged = handler
    }

    override fun center(): GeoPoint? =
        if (mapReady) aMap?.cameraPosition?.target?.let { GeoPoint(it.latitude, it.longitude) } else null

    override fun zoom(): Float =
        if (mapReady) aMap?.cameraPosition?.zoom ?: DEFAULT_ZOOM else pendingCamera?.zoom ?: DEFAULT_ZOOM

    // ---- 自绘标记 ----------------------------------------------------------

    private fun colorFor(kind: MarkerKind): Int = when (kind) {
        MarkerKind.MINE -> COLOR_MINE
        MarkerKind.STAR -> COLOR_STAR
        MarkerKind.CURATED -> COLOR_CURATED
        MarkerKind.DRAFT -> COLOR_DRAFT
        MarkerKind.STUDIO_WHITE -> COLOR_WHITE_STUDIO
        MarkerKind.STUDIO_SET -> COLOR_SET_STUDIO
    }

    private fun icon(marker: MapMarker, level: MarkerLevel, showLabel: Boolean): BitmapDescriptor {
        // 选中的点不受 zoom 阈值限制，始终出名称气泡；未选中只有 NAME 档才出。
        // showLabel 来自避让结果：被抑制的点回落成不带名称的圆点/emoji，图钉本身仍在。
        val label = if (showLabel) marker.label?.takeIf { it.isNotBlank() } else null
        val key = IconKey(marker.kind, marker.selected, level, marker.icon, label)
        iconCache[key]?.let { return it }
        val descriptor = BitmapDescriptorFactory.fromBitmap(markerBitmap(marker, level, label))
        // 名称各异，缓存会随点位增长；超过上限直接清掉（marker 已持有自己的 descriptor）。
        if (iconCache.size >= ICON_CACHE_MAX) iconCache.clear()
        iconCache[key] = descriptor
        return descriptor
    }

    /** 聚合点：蓝色数字圆，数量 >99 显示 99+。复用 markerBitmap 的水滴几何，锚点保持一致。 */
    private fun clusterIcon(count: Int): BitmapDescriptor {
        clusterIconCache[count]?.let { return it }
        val dummy = MapMarker(id = "cluster", point = GeoPoint(0.0, 0.0))
        val descriptor = BitmapDescriptorFactory.fromBitmap(
            markerBitmap(dummy, MarkerLevel.ICON, label = null, clusterCount = count),
        )
        if (clusterIconCache.size >= CLUSTER_ICON_CACHE_MAX) clusterIconCache.clear()
        clusterIconCache[count] = descriptor
        return descriptor
    }

    /**
     * 分级自绘标注，从上到下是「名称气泡（可选）→ 类型色圆点/emoji → 尖脚」。
     * 对应圆周旅迹 `hideBubbleZoomLevel` / `littleBubbleZoomLevel` 两个阈值：
     *
     * | 档位 | zoom | 形态 |
     * |---|---|---|
     * | DOT  | < 13   | 24dp 小圆点，无 emoji 无名称，城市级不糊成一片 |
     * | ICON | 13~15.5 | 28dp 圆底 + emoji（无图标时回落白点） |
     * | NAME | >= 15.5 | 28dp 圆底 + 12sp 白描边名称气泡（单行省略，宽 ≤108dp） |
     *
     * 选中的点统一放大到 40dp 并强制出气泡；[clusterCount] > 0 时画成 36dp 蓝色数字圆。
     * 锚点固定在尖脚尖端（anchor 0.5,1），切档只换 bitmap，不需要改 anchor，也不 remove/add 覆盖物。
     */
    private fun markerBitmap(
        marker: MapMarker,
        level: MarkerLevel,
        label: String?,
        clusterCount: Int = 0,
    ): Bitmap {
        val d = context.resources.displayMetrics.density
        val selected = marker.selected
        val dotD = (when {
            clusterCount > 0 -> 36f
            selected -> 40f
            level == MarkerLevel.DOT -> 24f
            else -> 28f
        }) * d
        val radius = dotD / 2f
        val tailH = dotD * 0.16f
        val pad = 3f * d
        val gap = 3f * d
        val bubbleH = (if (selected) 28f else 24f) * d
        val labelTextSize = 12f * d
        val labelTypeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val measurePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = labelTextSize
            typeface = labelTypeface
        }
        // 名称按 12sp 测量并省略，气泡宽度跟着文字走，上限 108dp。
        val text = label?.let {
            TextUtils.ellipsize(it, measurePaint, (108f - 16f) * d, TextUtils.TruncateAt.END).toString()
        }
        val textW = text?.let { measurePaint.measureText(it) } ?: 0f
        val bubbleW = if (text == null) 0f else (textW + 16f * d).coerceAtMost(108f * d)

        val width = (maxOf(dotD, bubbleW) + pad * 2f).toInt().coerceAtLeast(1)
        val height = (dotD + tailH + (if (text == null) 0f else bubbleH + gap) + pad * 2f)
            .toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = width / 2f
        val cy = height - pad - tailH - radius

        // 名称气泡：近白底 + 细边框，文字深色 + 白色描边，任意底图配色下都可读。
        if (text != null) {
            val rect = RectF(cx - bubbleW / 2f, pad, cx + bubbleW / 2f, pad + bubbleH)
            val bubble = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2FFFFFF.toInt() }
            canvas.drawRoundRect(rect, 8f * d, 8f * d, bubble)
            bubble.style = Paint.Style.STROKE
            bubble.strokeWidth = 1f * d
            bubble.color = 0x33000000.toInt()
            canvas.drawRoundRect(rect, 8f * d, 8f * d, bubble)

            val baseline = pad + bubbleH / 2f - (measurePaint.ascent() + measurePaint.descent()) / 2f
            val strokeText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = labelTextSize
                typeface = labelTypeface
                style = Paint.Style.STROKE
                strokeWidth = 2f * d
                color = Color.WHITE
            }
            val fillText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = labelTextSize
                typeface = labelTypeface
                color = 0xFF333333.toInt()
            }
            canvas.drawText(text, cx - textW / 2f, baseline, strokeText)
            canvas.drawText(text, cx - textW / 2f, baseline, fillText)
        }

        // 水滴本体：圆头 + 尖脚 + 白描边，保持改动前的形态；聚合点换成蓝色。
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = if (clusterCount > 0) CLUSTER_COLOR else colorFor(marker.kind)
        }
        val tail = Path().apply {
            moveTo(cx, height - pad)
            lineTo(cx - radius * 0.42f, cy + radius * 0.82f)
            lineTo(cx + radius * 0.42f, cy + radius * 0.82f)
            close()
        }
        canvas.drawPath(tail, fill)
        canvas.drawCircle(cx, cy, radius, fill)

        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (if (selected) 2f else 1.4f) * d
            this.color = if (selected) 0xFFFFFFFF.toInt() else 0xE6FFFFFF.toInt()
        }
        canvas.drawCircle(cx, cy, radius, ring)

        // 聚合数字 > emoji > 白点。DOT 档只画中心白点，城市级不糊成一片。
        val emoji = if (clusterCount == 0 && (selected || level == MarkerLevel.ICON || level == MarkerLevel.NAME)) {
            marker.icon
        } else {
            null
        }
        when {
            clusterCount > 0 -> {
                val number = if (clusterCount > 99) "99+" else clusterCount.toString()
                val numberPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    typeface = labelTypeface
                    textSize = (if (clusterCount > 99) 12f else 15f) * d
                    textAlign = Paint.Align.CENTER
                }
                val baseline = cy - (numberPaint.ascent() + numberPaint.descent()) / 2f
                canvas.drawText(number, cx, baseline, numberPaint)
            }
            !emoji.isNullOrBlank() -> {
                val emojiPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
                var size = 15f * d
                emojiPaint.textSize = size
                while (emojiPaint.measureText(emoji) > radius * 1.5f && size > 8f * d) {
                    size -= d
                    emojiPaint.textSize = size
                }
                val emojiW = emojiPaint.measureText(emoji)
                val baseline = cy - (emojiPaint.ascent() + emojiPaint.descent()) / 2f
                // 系统字体会 fallback 到 emoji 字体；个别 ROM 显示为方框也不影响标注可用性。
                canvas.drawText(emoji, cx - emojiW / 2f, baseline, emojiPaint)
            }
            else -> {
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt() }
                canvas.drawCircle(cx, cy, radius * 0.34f, dot)
            }
        }
        return bitmap
    }

    companion object {
        const val DEFAULT_ZOOM = 16f
        private const val RENDER_FPS = 30
        /** 名称各异，标注位图缓存设上限，避免点位多时无限增长。 */
        private const val ICON_CACHE_MAX = 128
        private const val CLUSTER_ICON_CACHE_MAX = 64
        private const val HIDDEN_RENDER_FPS = 1
        /** 名称避让的屏幕占位框（dp）：覆盖气泡 + 圆头 + 尖脚，固定近似即可。 */
        private const val LABEL_BOX_W_DP = 108f
        private const val LABEL_BOX_H_DP = 56f
        private const val LABEL_BOX_FOOT_DP = 8f
        private const val LABEL_PADDING_DP = 4f
        /** 聚合数字圆的障碍框（dp）。数字圆约 36dp，框略放大以留出间距。 */
        private const val CLUSTER_BOX_DP = 44f
        private const val CLUSTER_BOX_TOP_DP = 46f
        private const val CLUSTER_BOX_BOTTOM_DP = 6f
        /** 障碍框优先级：低于选中点(100)，高于普通点(1~3)，保证选中气泡不被挤掉。 */
        private const val CLUSTER_OBSTACLE_PRIORITY = 90
        private val CLUSTER_COLOR = 0xFF0A84FF.toInt()
        private val COLOR_MINE = 0xFFE33835.toInt()
        private val COLOR_STAR = 0xFFFFD60A.toInt()
        private val COLOR_CURATED = 0xFF0A84FF.toInt()
        private val COLOR_DRAFT = 0xFFFFFFFF.toInt()
        private val COLOR_WHITE_STUDIO = 0xFFF2F2F7.toInt()
        private val COLOR_SET_STUDIO = 0xFFFF9F0A.toInt()
    }
}
