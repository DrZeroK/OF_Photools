package com.zerok.lighthub.map

import android.content.Context
import android.location.Location
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import com.amap.api.location.AMapLocationClient
import com.amap.api.location.AMapLocationClientOption
import com.amap.api.maps.AMap
import com.amap.api.maps.AMapOptions
import com.amap.api.maps.LocationSource
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapsInitializer
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.BitmapDescriptor
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.CameraPosition
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.MyLocationStyle
import com.amap.api.services.core.LatLonPoint
import com.amap.api.services.core.ServiceSettings
import com.amap.api.services.poisearch.PoiSearchV2
import com.zerok.lighthub.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 高德地图实现。根据应用外观切换底图并复用当前视角。 */
class AMapEngine(private val context: Context, private var dark: Boolean) : MapEngine {

    private fun mapType(): Int = if (dark) AMap.MAP_TYPE_NAVI_NIGHT else AMap.MAP_TYPE_NAVI

    override fun setDarkAppearance(dark: Boolean) {
        if (this.dark == dark) return
        this.dark = dark
        aMap?.mapType = mapType()
    }

    override val available: Boolean = true

    private var mapView: TextureMapView? = null
    private var aMap: AMap? = null
    private val markers = mutableMapOf<String, Pair<MapMarker, Marker>>()
    private val iconCache = HashMap<Pair<MarkerKind, Boolean>, BitmapDescriptor>()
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
    private var locationEnabled = false
    private var locationFollow = LocationFollow.FREE
    private var locationIcon: BitmapDescriptor? = null
    private var externalLocationClient: AMapLocationClient? = null
    private var sourceListener: LocationSource.OnLocationChangedListener? = null
    private var configuredFollow: LocationFollow? = null

    /**
     * 高德地图图层按 Location.accuracy 画精度圆，误差几十米时就会盖住半屏。
     * 自定义定位源向图层提供 accuracy 接近 0 的副本，真实误差仍通过 [locationChanged] 上报。
     */
    private val locationSource = object : LocationSource {
        override fun activate(listener: LocationSource.OnLocationChangedListener) {
            sourceListener = listener
            startExternalLocationClient()
        }

        override fun deactivate() {
            sourceListener = null
            stopExternalLocationClient()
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
        val view = TextureMapView(container.context, options)
        view.onCreate(null)
        container.addView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        mapView = view
        mapReady = false
        aMap = view.map?.apply {
            setRenderFps(60)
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
                if (mapReady) markerClick(marker.title.orEmpty())
                true // 消费点击，避免再弹出自带的 InfoWindow
            }
            setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
                override fun onCameraChange(position: CameraPosition?) {
                    if (!mapReady || pendingCamera != null || position == null) return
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

    /** 只有「页面可见 + Activity 在前台」时才让 MapView 跑渲染循环。 */
    private fun syncRender() {
        if (mapView == null) return
        val shouldRun = resumed && visible
        if (shouldRun == running) return
        running = shouldRun
        if (shouldRun) mapView?.onResume() else mapView?.onPause()
        applyLocationStyle()
    }

    override fun destroy() {
        pause()
        stopExternalLocationClient()
        sourceListener = null
        markers.clear()
        iconCache.clear()
        locationIcon = null
        configuredFollow = null
        mapReady = false
        pendingCamera = null
        running = false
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

    override fun onLocationChanged(handler: (LocationFix) -> Unit) { locationChanged = handler }
    override fun onBearingChanged(handler: (Float) -> Unit) { bearingChanged = handler }
    override fun onMapGesture(handler: () -> Unit) { mapGesture = handler }

    override suspend fun search(keyword: String): List<MapSearchResult> {
        val near = center()
        return withContext(Dispatchers.IO) {
            ServiceSettings.updatePrivacyShow(context, true, true)
            ServiceSettings.updatePrivacyAgree(context, true)
            val query = PoiSearchV2.Query(keyword, "").apply {
                pageSize = 12
                location = near?.let { LatLonPoint(it.lat, it.lng) }
            }
            PoiSearchV2(context, query).searchPOI()?.pois.orEmpty().mapNotNull { poi ->
                val point = poi.latLonPoint ?: return@mapNotNull null
                val name = poi.title?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                MapSearchResult(name, poi.snippet.orEmpty(), GeoPoint(point.latitude, point.longitude))
            }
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
                setOnceLocation(false)
                setNeedAddress(true)
                setSensorEnable(true)
                setHttpTimeOut(10_000L)
                setInterval(2_000L)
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
                sourceListener?.onLocationChanged(displayFix)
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

    override fun setMarkers(markers: List<MapMarker>, onMarkerClick: (String) -> Unit) {
        markerClick = onMarkerClick
        val map = aMap ?: return
        val visibleIds = markers.mapTo(HashSet()) { it.id }
        val existing = this.markers.iterator()
        while (existing.hasNext()) {
            val (id, entry) = existing.next()
            if (id !in visibleIds) {
                entry.second.remove()
                existing.remove()
            }
        }
        markers.forEach { marker ->
            val entry = this.markers[marker.id]
            if (entry == null) {
                val pin = map.addMarker(
                    MarkerOptions()
                        .position(LatLng(marker.point.lat, marker.point.lng))
                        .icon(icon(marker.kind, marker.selected))
                        .anchor(0.5f, 1f)
                        .zIndex(if (marker.selected) 1f else 0f)
                        .title(marker.id),
                ) ?: return@forEach
                this.markers[marker.id] = marker to pin
            } else {
                val (previous, pin) = entry
                if (marker.point != previous.point) pin.position = LatLng(marker.point.lat, marker.point.lng)
                if (marker.selected != previous.selected) pin.zIndex = if (marker.selected) 1f else 0f
                if (marker.kind != previous.kind || marker.selected != previous.selected) {
                    pin.setIcon(icon(marker.kind, marker.selected))
                }
                if (marker != previous) this.markers[marker.id] = marker to pin
            }
        }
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

    private fun icon(kind: MarkerKind, selected: Boolean): BitmapDescriptor {
        val key = kind to selected
        iconCache[key]?.let { return it }
        val color = when (kind) {
            MarkerKind.MINE -> COLOR_MINE
            MarkerKind.STAR -> COLOR_STAR
            MarkerKind.CURATED -> COLOR_CURATED
            MarkerKind.DRAFT -> COLOR_DRAFT
            MarkerKind.STUDIO_WHITE -> COLOR_WHITE_STUDIO
            MarkerKind.STUDIO_SET -> COLOR_SET_STUDIO
        }
        val descriptor = BitmapDescriptorFactory.fromBitmap(pinBitmap(color, selected))
        iconCache[key] = descriptor
        return descriptor
    }

    /**
     * 水滴形图钉：圆头 + 尖脚 + 白描边 + 白点。
     * 不用 SDK 自带的默认红色图钉，那个配色在暗色底图上太扎眼。
     */
    private fun pinBitmap(color: Int, selected: Boolean): Bitmap {
        val density = context.resources.displayMetrics.density
        val width = ((if (selected) 40 else 32) * density).toInt().coerceAtLeast(1)
        val height = (width * 1.08f).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val radius = width * 0.34f
        val cx = width / 2f
        val cy = width * 0.45f

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val tail = Path().apply {
            moveTo(cx, height - 1f)
            lineTo(cx - radius * 0.60f, cy + radius * 0.58f)
            lineTo(cx + radius * 0.60f, cy + radius * 0.58f)
            close()
        }
        canvas.drawPath(tail, fill)
        canvas.drawCircle(cx, cy, radius, fill)

        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (if (selected) 2f else 1.4f) * density
            this.color = if (selected) 0xFFFFFFFF.toInt() else 0xE6FFFFFF.toInt()
        }
        canvas.drawCircle(cx, cy, radius, ring)

        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt() }
        canvas.drawCircle(cx, cy, radius * 0.34f, dot)
        return bitmap
    }

    companion object {
        const val DEFAULT_ZOOM = 16f
        private val COLOR_MINE = 0xFFE33835.toInt()
        private val COLOR_STAR = 0xFFFFD60A.toInt()
        private val COLOR_CURATED = 0xFF0A84FF.toInt()
        private val COLOR_DRAFT = 0xFFFFFFFF.toInt()
        private val COLOR_WHITE_STUDIO = 0xFFF2F2F7.toInt()
        private val COLOR_SET_STUDIO = 0xFFFF9F0A.toInt()
    }
}
