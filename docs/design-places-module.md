# 拍摄地点模块设计 · 外景点位 & 影棚推荐

> 版本 v0.3（M0 + M1 已实现并真机验证，M2 起待做）
> 目标：在元火摄影箱里加一块「去哪拍、在哪拍」的地图能力，并把点位变成可复用的拍摄档案。
> 现状：第 4 个页签「地点」已上线；外景点位可准星标注、可编辑、可列表浏览、可关联灯光场景；影棚页是占位说明。
> 地图用高德（key 已在 `app/local.properties` 配好，夜间底图 + 定位 + 相机恢复均已真机跑通），无 key 时自动降级为列表。

---

## 1. 定位

两块功能共用一个地图底座，但回答的是两个不同问题：

| 模块 | 用户问题 | 数据性质 | 主要交互 |
| --- | --- | --- | --- |
| 外景点位 | 「这附近有什么能拍的地方？我去过的那块礁石在哪？」 | 公开地物 + **我的私有标注** | 地图浏览 / 长按标注 / 建档 |
| 影棚推荐 | 「附近有白棚吗？多大、多少钱、怎么联系？」 | 商家目录（人工维护） | 分类筛选 / 标点 → 详情卡 |

两者共享：地图渲染、定位、标记与聚合、图片存储、暗色样式、坐标转换。差异只在**数据表**和**详情字段**，所以底座做一次，上层分两条列表。

外景点位的核心不是「推荐」，而是**回访**：摄影师第二次去同一个地方，想要的是上次的机位、朝向、日落时刻和布光参数。这正好接上 README 里那句「把拍摄点位和参考参数记在 App 里，下次回同一个地方拍时可以翻出来看」。所以点位从第一天就设计成「坐标 + 档案」，不是「书签」。

---

## 2. 接入现有 App

现状（读代码确认）：

- 单 `MainActivity`，`selectedId == null` 显示 `HomeScreen`，否则 `ControlScreen`；二级页靠 `HomeScreen` 内部的 `sealed interface Overlay` 切换，**没有 navigation-compose**。
- 首页结构：大标题「元火摄影箱」+ `TopTabs(设备 / 场景 / 快捷操作)` + 右侧图标；内容区是 `LazyVerticalGrid(Adaptive(330.dp))`。
- 纯暗色：`Accent = #FF9F0A`，`Fill1 = #1C1C1E`，`Fill2 = #2C2C2E`，`SecondaryLabel = #8E8E93`，全局字号 ×0.88。
- 持久化：`SharedPreferences` + `org.json`，模型自带 `toJson/fromJson`。

结论：**不引入导航库**，沿用「顶层页签 + 局部 overlay」的既有风格，避免为两个模块重构整棵 UI 树。

### 入口

顶部页签加第 4 项「地点」，与设备 / 场景 / 快捷操作并列：

```
设备   场景   快捷操作   地点
```

进入「地点」后是地图为主体的页面，页签下方不再保留大标题（把纵向空间让给地图）。如果嫌 4 个页签在窄屏上拥挤，退路是把「地点」做成标题右侧的地图图标按钮，打开全屏 overlay —— 但可发现性会差很多，**推荐前者**。

### 页内导航（局部状态机，不新增路由）

```kotlin
private sealed interface PlacesRoute {
    data object Map : PlacesRoute                                  // 地图模式
    data object List : PlacesRoute                                 // 列表模式
    data class EditSpot(val draft: Spot?) : PlacesRoute            // 新建 / 编辑点位
    data class StudioDetail(val id: String) : PlacesRoute          // 影棚详情
}
```

「外景 / 影棚」用顶部胶囊分段切换，是页面内状态而不是路由。

### 地图 / 列表双模式（关键取舍）

**不要用 `BottomSheetScaffold` 包住 MapView**：底部抽屉的竖向拖拽会和地图平移抢手势，实测很难调平（`nestedScroll` + 地图自己消费触摸事件）。

改为行业常见做法：

- **地图模式**：全屏地图 + 选中点浮动卡片（约 130dp 高）+ 右上角「列表」按钮。
- **列表模式**：全屏列表按距离排序 + 筛选条，点条目回到地图并居中该点。

手势零冲突，代码量也更小。

---

## 3. 数据模型

两张表，都用 `org.json` 持久化（与 `HomeRepository` 一致），图片存 `filesDir/places/`。

```kotlin
// core/model/PlaceModels.kt
enum class SpotKind { SEASCAPE, MOUNTAIN, CITY, RUIN, PARK, NIGHT, OTHER }
enum class SpotSource { MINE, CURATED }        // 我的标注 / 内置精选

data class Spot(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: SpotKind = SpotKind.OTHER,
    val icon: String? = null,                    // 地图上的 emoji 图标，见 §4.14
    val lat: Double,                            // GCJ-02
    val lng: Double,
    val address: String = "",
    val source: SpotSource = SpotSource.MINE,
    val tags: List<String> = emptyList(),       // 礁石 / 逆光 / 需徒步
    val bestTime: String = "",                  // 「日落前 30 分钟」
    val facing: Int? = null,                    // 相机朝向 0..359，用于提示顺光/逆光
    val note: String = "",
    val photos: List<String> = emptyList(),     // 相对 filesDir 的文件名，≤9 张
    val sceneId: String? = null,                // 关联的灯光场景
    val star: Boolean = false,
    val visitedAt: Long? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val sourceCollectionId: String? = null,     // 从哪个合集收录；见 §4.16
)

// 第二张表：地点合集（模板，不上图）。收录后复制成 source=MINE 的 Spot。
data class PlaceCollection(
    val id: String, val name: String, val city: String = "",
    val description: String = "", val cover: String? = null,
    val visibility: CollectionVisibility = CollectionVisibility.PRIVATE,
    val source: CollectionSource = CollectionSource.MINE,
    val places: List<Spot> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
)

enum class StudioKind { WHITE, SET }            // 白棚 / 置景棚

data class Studio(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: StudioKind,
    val lat: Double,                            // GCJ-02，楼栋级精度
    val lng: Double,
    val address: String,
    val floor: String = "",                     // 「B1 / 3F 东侧」
    val entrance: String = "",                  // 「货梯上 3 楼，蓝色卷帘门」
    val areaSqm: Int? = null,
    val ceilingM: Float? = null,
    val cycWall: String = "",                   // 「6×4m 弧形无影墙」
    val power: String = "",                     // 「220V 32A，可拉三相」
    val naturalLight: Boolean = false,
    val priceNote: String = "",                 // 「¥280/时起 · 全天 ¥1800（不含灯）」
    val phone: String = "",
    val wechat: String = "",
    val bookingUrl: String = "",
    val parking: String = "",
    val gearRental: Boolean = false,
    val photos: List<String> = emptyList(),
    val star: Boolean = false,
    val visits: Int = 0,                        // 我去过几次（私有）
    val myNote: String = "",                    // 私有备注
    val updatedAt: Long = 0L,                   // 信息最后更新，必须展示
    val source: String = "seed",                // seed / mine / 用户提交
)
```

约定：

- **坐标统一 GCJ-02**，入库前转换。相机 EXIF 是 WGS-84，导入参考图时必须过一次 `GeoUtils.wgs84ToGcj02()`（纯函数，可单测）。
- 价格、电话这类易过期字段一律配 `updatedAt`，UI 上显示「信息更新于 X」；没有更新时间的影棚不展示价格，只写「价格请咨询」。
- `myNote / visits / star` 是本机私有字段，导出分享时剔除。
- `sourceCollectionId` 只是溯源标记，合集被删不影响已收录的点（复制语义，见 §4.16）；
  收录去重按 20 m 坐标容差，不按名称。

---

## 4. 地图与定位底座

### 4.1 供应商：最终选高德

只接**通过审图的地图服务**（高德 / 腾讯 / 百度 / 天地图），不用 Google Maps、Apple Maps、Mapbox、境外 OSM 瓦片。

选高德而不是腾讯的原因，按重要性排：

1. **底图夜间模式是 SDK 内置的**（`AMap.MAP_TYPE_NIGHT`），一行代码，不用去控制台做个性化样式、不用等审核。腾讯没有夜间地图类型，必须走「个性化样式 + 审核」。
2. **定位与逆地理编码到楼栋**。影棚在楼里，需要「XX 大厦」这种地址，高德的室内/基站融合更稳。
3. **POI 周边搜索有客户端 SDK**，后续做「附近可拍地点」候选时直接调，不需要起后端。腾讯的检索主要走 WebService，客户端直连要处理签名，对纯本地 App 是硬伤。
4. 个人开发者免费额度足够这个量级。

腾讯的优势是生态（微信分享页、小程序可复用同一套 key）；如果以后要做分享页，分享页单独用腾讯 GL JS 即可 —— 两边坐标都是 GCJ-02，点位数据可以直接复用，不影响原生端。

依赖：

```kotlin
// app/build.gradle.kts
implementation("com.amap.api:3dmap:10.0.600")
```

**坑（已踩）**：3dmap 这个 aar 里已经内置了完整的 `com.amap.api.location`（`AMapLocationClient` / `AMapLocation` / `APSService` / `CoordinateConverter` 等）。如果再按老教程加 `com.amap.api:location`，打包时会报一串 `Duplicate class` 并失败。**只引 3dmap 一个就够**。

### 4.2 Key 管理（不写死、不入库）

- key 在高德开放平台申请，类型选 Android 平台，绑定**包名 `com.zerok.lighthub` + 签名 SHA1**，debug / release 各一把。
- 本地写进 `app/local.properties`（已在 `.gitignore`），构建时注入：

```kotlin
// app/build.gradle.kts
val amapKey = Properties().apply { local.inputStream().use { load(it) } }.getProperty("AMAP_KEY").orEmpty()
defaultConfig {
    buildConfigField("String", "AMAP_KEY", "\"$amapKey\"")
    manifestPlaceholders["AMAP_KEY"] = amapKey
}
```

```xml
<meta-data android:name="com.amap.api.v2.apikey" android:value="${AMAP_KEY}" />
```

- 仓库里只有一行空占位：`AMAP_KEY=`。**代码库中不出现任何可用 key。**
- 没 key 时 `MapEngines.create()` 返回 `NoMapEngine`：地图位置显示一张说明卡，列表与已存点位照常可用，只是不能新增标点。CI 和没配 key 的贡献者也能编译运行。
- 高德要求**调隐私合规接口**（`MapsInitializer.updatePrivacyShow/updatePrivacyAgree`、`AMapLocationClient.updatePrivacyShow/updatePrivacyAgree`），且必须在创建 `MapView` 之前调用，否则底图不渲染、定位直接失败。

### 4.3 抽象一层 MapEngine

唯一直接 import 高德 SDK 的地方是 `AMapEngine`，换供应商只改这一个文件：

```kotlin
// map/MapEngine.kt（已实现）
interface MapEngine {
    val available: Boolean                       // 没有 key 时为 false，界面走降级
    fun attach(container: ViewGroup)
    fun resume(); fun pause(); fun destroy()      // 与 Compose 生命周期对齐
    fun moveCamera(target: GeoPoint, zoom: Float = 16f, animate: Boolean = true)
    fun setMyLocationEnabled(enabled: Boolean)
    fun setMarkers(markers: List<MapMarker>, onMarkerClick: (String) -> Unit)
    fun onMapClick(handler: (GeoPoint) -> Unit)
    fun onMapLongPress(handler: (GeoPoint) -> Unit)
    fun onCenterChanged(handler: (GeoPoint, Float) -> Unit)
    fun center(): GeoPoint?
    fun zoom(): Float
}
```

Compose 侧用 `AndroidView` + `DisposableEffect` + `LifecycleEventObserver` 转发 `onResume/onPause`，`onDispose` 里 `destroy()`，否则 MapView 会漏内存并在后台继续画。

### 4.4 暗色地图

深色用 `AMap.MAP_TYPE_NIGHT`、浅色用 `AMap.MAP_TYPE_NORMAL`，都是标准底图而非导航底图；底座直接提供对应色调，不需要样式 ID、不压暗文字。标记全部自绘（水滴形 + 白描边），橙色是我自己的点位、黄色是收藏，与 App 的 `Accent` 一致。

### 4.5 定位

- 权限：`ACCESS_FINE_LOCATION` + `ACCESS_COARSE_LOCATION`（清单里原来那条是给 BLE 用的 `maxSdkVersion=30`，已换成不带上限的新声明），加上 `INTERNET` / `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` / `CHANGE_WIFI_STATE`。**不申请后台定位**。
- 三档降级：授权 → 蓝点 + 罗盘（不画大精度圈）；拒绝 → 顶部提示「可长按地图手动标注」；无 key → 不弹权限框、不请求定位（拿不到结果只会变噪音）。
- 精度必须显式展示：标注栏写「GPS 精度 ±12 m」，编辑页在精度 > 20 m 时提示「建议回到地图用准星再对一次」；地图上的圆盘会在高缩放级别遮住道路，故不再用图形表达误差。
- 室内（影棚）GPS 只能到楼栋：详情必须有 `floor / entrance` 两个字段，导航只导到楼，最后一段靠文字 + 入口照片。

### 4.6 相机与会话状态（真机上抓出来的坑）

进「标注点位」表单时整页替换地点页，`PlacesScreen` 被销毁 → `engine.destroy()` → 回来时是一张全新的 MapView。高德新图的默认视角是北京 zoom 10，定位还要再等几秒，于是**保存完点位就看见地图自己缩到城市级、蓝点消失**。

修法是 `map/PlaceMapSession.kt`：进程内记住最后一次相机（点 + zoom）、最后一次定位（60 秒内可复用）、当前选中点位。三个细节缺一不可：

1. 恢复必须放在 `setOnMapLoadedListener` 里。`attach()` 之后立刻 `moveCamera` 会被首帧的默认视角覆盖。
2. 地图加载完之前**不往外报相机变化**。否则默认视角那次回调会先把缓存写成「北京 zoom 10」，恢复到的是被污染的值。
3. 恢复期间也不报（`pendingCamera != null` 时直接 return），避免恢复动作本身触发一次「用户移动了地图」的误判。

另外，从表单返回时不应该再无条件 `moveCamera` 到定位点 —— 用户可能正停在某个点位上做决定。所以 `requestFix(centerOnFix)` 只在首次定位和手动点「我的位置」时为 true。

### 4.7 只做平面图（2026-12-01）

需求：不要 3D 倾斜，只要平面。四道开关一起关，缺一层都可能漏出斜视：

1. `AMapOptions.tiltGesturesEnabled(false)` —— 建图时声明。
2. `uiSettings.isTiltGesturesEnabled = false` —— 建图后再钉一次；只设 options 时偶尔会被后续
   手势设置覆盖，双指上下拖仍能把相机抬起来。
3. `showBuildings(false)` + `MapsInitializer.setTerrainEnable(false)` + `setContourLIneEnable(false)`
   —— 关掉 3D 楼块、地形起伏和等高线。这一步对流畅度的帮助比关俯仰更大，高缩放级别下
   楼块是最贵的一层。
4. 兜底：`onCameraChangeFinish` 里若 `position.tilt > 0.01f`，直接 `CameraUpdateFactory.changeTilt(0f)`。
   saved state、系统恢复之类绕过手势的俯仰也能压回平面。

相机全部用 `CameraPosition.builder().tilt(0f)` 构造，避免「没设”被解释成「保持上次的倾斜」。

**关于旋转**：这次只关俯仰，双指旋转（bearing）和指南针仍然保留——旋转后的地图依旧是平面。
如果要求「永远北朝上」，把 `rotateGesturesEnabled` 一起关掉即可，指南针和朝向跟随要同时下线。

### 4.8 卡顿排查结论

先量再改，别凭感觉。测量方式：`screenrecord` 录屏 → 抽帧 PTS → 统计帧间隔分布。
同一台 SM-T733、同一段拖动手势下：

| 版本 | 中位帧间隔 | >33 ms 帧占比 | 最大间隔 |
| --- | --- | --- | --- |
| 全城视角（zoom≈11） | 18 ms | 13% | 46 ms |
| 街道视角（zoom≈16.5） | 20–22 ms | 16–21% | 87–127 ms |
| 关闭地形/等高线后 | 22 ms | 21% | 87 ms |

同时 `dumpsys gfxinfo` 显示 Compose 层 0 个卡顿帧、每帧 5–9 ms。结论：

- **瓶颈不在 Compose**，在高德的 GL 渲染线程（TextureMapView 按 1600×2560 全分辨率画矢量底图）。
  改 UI 结构、拆重组、加 `remember` 都不会有可测量的收益。
- 关闭 3D 楼块/地形是唯一能确定减少 GPU 工作量的开关；其余差异都在录屏噪声范围内。
- 能继续做的：`setRenderFps(30)` 换取稳定帧率（会牺牲顺滑感）、换更轻的底图样式、
  或隐藏底图 POI 文字（会伤可用性）。这三个都是取舍，不是纯优化。
  （注：这三项连同 `MapView`/SurfaceView 切换已在 §4.10 落地，此处保留的是当时的排查记录。）

顺带修掉两个真 bug：

1. **进地图总是全城视角**：`setOnMapLoadedListener` 里恢复相机时调用了公开的 `moveCamera()`，
   而它在 `mapReady` 还是 false 时会把相机又塞回 `pendingCamera` 然后直接 return —— 相机永远不生效。
   改成在回调里直接 `aMap.moveCamera(...)`。
2. **定位图层会打断相机动画**：启定位（`isMyLocationEnabled = true`）会取消正在跑的
   `animateCamera`，于是「居中到自己位置」停在原地。居中一律走 `animate = false`。
3. **高德偶发 (0,0) 定位**：位置层重启时先回调一次 `lat=0,lng=0`，会被当成有效修复写进会话缓存，
   下次进地图可能直接跳到几内亚湾。现在过滤掉 (0,0)。

### 4.9 巨型定位精度盘修复（2026-12-01）

OPPO PJD110 真机上，定位误差几十米时，高德按 `Location.accuracy` 画出的蓝紫圆盘会盖住半屏。
实测三个无效方案：把填充/描边 alpha 调低（新版 SDK 会忽略 alpha）、`strokeWidth(0f)`、
`showMyLocation(false)`（只隐藏蓝点，精度盘仍绘制）。

最终改为**自定义 `LocationSource`**：

- 用独立 `AMapLocationClient` 持续定位，把真实 `accuracy` 交给业务层；连续定位关闭逆地理编码以节省网络。
- 交给地图图层的 `Location` 副本把 `accuracy` 固定为 `0.1f`，精度圆因此只有一个像素。
- 原生蓝点、方向锥、跟随模式和指南针全部保留；图层样式仍设 `strokeWidth(0f)` 兜底。
- 定位源随 `activate/deactivate` 启停，并过滤偶发的 `(0,0)` 坐标；销毁地图时释放客户端。

真机复测覆盖「冷启动首次进入 → 切页返回 → 朝向跟随 → 恢复北朝上」：圆盘未再出现，
蓝点、定位居中、附近街区视角及底部控件均正常。

### 4.10 精简底图与拖动卡顿修复（2026-12-01）

> **后续变更（§4.15）**：本节的 `showMapText(false)` 与全屏 `PoiFilter` 已在 §4.15 撤销
> （恢复底图 POI 文字与图标），改由点聚合 + 名称气泡避让治理标注密度。第 1、3 条的
> 生命周期、SurfaceView、`setRenderFps(30)` 与单次定位改动仍然有效。

用户反馈拖动后瓦片加载慢、画面卡，并出现突兀的加油站图标。原因分两层：

1. **每次切页都 `MapView.onPause()`**：Surface/Texture 与瓦片缓存被重置，返回地点页先白屏、
   拖动时才重新下载。现在「切页隐藏」只把视图设为 INVISIBLE + `setRenderFps(1)`，
   只有 Activity 真正退到后台才 `onPause()`；返回地点页立即恢复原底图。
2. **导航底图把加油站、道路箭头和大量 POI 文字一起画出来**：改用标准/夜间底图
   （`MAP_TYPE_NORMAL` / `MAP_TYPE_NIGHT`），加载完成后 `showMapText(false)`、
   `setRoadArrowEnable(false)`、`setConstructingRoadEnable(false)`，并添加覆盖常用纬度范围的
   `PoiFilter.FilterTypePoi` 避让框。摄影点位只需要路网和自绘图钉，不再显示底图 POI 图标。
3. **渲染减负**：`TextureMapView` 改为 `MapView`（SurfaceView，少一次 GPU 合成），
   前台 `setRenderFps(30)`；连续定位改为 5 秒间隔且不再每轮逆地理编码，避免和瓦片抢网络。

OPPO PJD110 真机验证：浅色/深色底图均无加油站和 POI 图标；连续六次拖动后瓦片保持完整，
没有空白重载；切到其他页签再返回底图立即显示。`dumpsys gfxinfo` 在拖动样本里
50th percentile 约 11ms，GPU 50th 约 3ms。注意：测试深色模式时 USB 曾断开，
未能自动把设备上的「外观」选项切回浅色，重连后在「我的 → 外观」手动恢复即可。

### 4.11 lovelymaid 设计语言移植（2026-12-01）

用户要求「使用 lovelymaid 的 iOS 26 风格组件库」，但只读核对后确认：对方是 Vue 3 SFC + CSS，
我们是原生 Kotlin/Compose，**代码不可直接复用**；字面移植只能整页换 WebView（会引入 JS Bridge、
包体、离线、隐私合规和未验证的 WebView 帧率）。因此决策为：**保留原生，只移植设计语言**，
同时明确「不用 AI」（不引入 `@lovelymai/agent`、后端、DeepSeek、`MapCommand`）。

落地在 `ui/theme/LovelyTokens.kt`，把原先散落在各文件里的魔法值收敛成一处：

| 类别 | token | 值 / 来源 |
| --- | --- | --- |
| 形状 | `PanelShape` / `ControlShape` / `SegmentShape` / `PillShape` / `CompassShape` | 20 / 12 / 13 / 16 / 24 dp，对齐 `SideBar.vue`、`ContentBar` |
| 形状 | `TagShape` / `SmallTagShape` / `FieldShape` / `EditorCardShape` / `SelectedShape` | 8 / 6 / 10 / 14 / 12 dp |
| 尺寸 | `TouchTarget` / `SearchBarHeight` / `ButtonStackWidth` / `PanelElevation` | 44 / 46 / 44 / 12 dp |
| 伪玻璃 | `PanelAlpha` / `ScrimAlpha` / `ShadowAmbient` / `ShadowSpot` | 0.96 / 0.10 / 黑 10% / 黑 22% |
| 交互色 | `ColorScheme.interactiveBlue` | 明 `#007AFF` / 暗 `#0A84FF`，只用于定位与状态指示 |
| 语义色 | `NorthRed` | `#FF3B30`，指南针北向标记 |
| 动效 | `FadeInMs` … `TabSelectMs` | 沿用改动前已调好的时长，仅集中管理，不改变观感 |

引用方：`PlacesScreen.kt`（`mapPanel()`、圆角、阴影、蓝色定位按钮、全部 `tween` 时长）、
`SpotEditorScreen.kt`（表单/参考图圆角）、`PlaceSearchDialog.kt`（0.1 alpha 遮罩 + 20dp 面板）、
`HomeScreen.kt`（底部导航选中态 12dp 胶囊，只做 opacity 过渡）。元火红主色保持不变。

**性能红线**：地图是每帧重绘的 GL Surface，对方 `main.css` 的
`backdrop-filter: blur(10px)` 叠上去会让每层浮板每帧重做模糊合成，是卡顿放大器。
本项目一律用 `surface.copy(alpha = 0.96f)` 伪玻璃 + 一次性软阴影，**禁止引入
`Modifier.blur` / `RenderEffect`**。动效只作用于 alpha / translation，不改布局属性。

**与性能的关系（重要）**：本节是纯 UI 规范化，**不解决也不声称解决卡顿**。经核对，
§4.10 中 `MapView`(SurfaceView)、前台 `setRenderFps(30)`、隐藏时 `setRenderFps(1)`、
标准/夜间底图与 `showMapText(false)` 均已在工作树落地（`showMapText(false)` 一项已在
§4.15 撤销，此处保留当时记录），本轮不重复改动 `AMapEngine.kt`。
§4.8 的真机结论仍然成立：Compose 层 0 卡顿帧、5–9ms/帧，瓶颈在高德 GL 底图绘制。

**待真机 A/B**：已在 §4.12 于 OnePlus PJD110 真机完成（RENDER_FPS 30/60 对比、
加载遮罩验证、冒烟截图）。③ ABI 拆包与 `release isMinifyEnabled` 已在 §4.13 完成
（含高德 keep 规则与真机验证）。**不同时改多个性能变量**，否则无法归因。

验证（本轮）：`:app:compileDebugKotlin` + `:app:testDebugUnitTest` 通过，171 条单测 0 失败；
仅有 3 条与本次改动无关的既有警告（`when` 冗余 `else`、两处 `BluetoothAdapter.getDefaultAdapter` 弃用）。

### 4.12 真机 A/B：RENDER_FPS 与加载遮罩（2026-12-01）

同一台 OnePlus PJD110（Android 16，当次处于 60Hz 渲染模式）、完全相同的流程
（冷启动 → 地点页 → 6 次固定拖动手势），单变量对比 `RENDER_FPS`：

| 档位 | 实测渲染帧率 | 波动 | 说明 |
| --- | --- | --- | --- |
| 30 | 恒定 ~29.5 fps | 静止/拖动无差异 | 节流器生效，无掉帧 |
| 60 | 实际 ~39.5 fps | 静止/拖动无差异 | 上限放开后受单帧渲染耗时（~25ms）限制，达不到 60 |

测量方法（这台设备的 screenrecord 被 ColorOS SELinux 拦截，`gfxinfo` 对 SurfaceView
恒为 0 帧，SF `--latency`/`--timestats` 亦不可用）：改用每 ~0.9s 采样
`dumpsys SurfaceFlinger` 中 `SurfaceView[…](BLAST)` layer 的 `frame=` 累计提交计数，
Δframe/Δt 即地图 GL 的实际渲染帧率。

结论与决策：两档都无抖动；60 档顺滑感更高但 GPU 帧渲染量 +34%。用户选定 **30fps**。
另发现：页面可见但静止时，高德 SDK 仍以满档帧率持续渲染（无静止降帧），属 SDK 行为。

加载遮罩修复（`PlacesScreen.kt`）：原 `view.alpha` 加在承载 SurfaceView 的父容器上，
而 SurfaceView 内容走独立 Surface 合成，父容器 alpha 对其无效——加载完成前的空底图
可能露出黑块。改为在 Compose 层 `if (!loaded)` 叠一层不透明 `surface` 遮罩
（`onMapLoaded` 或 3 秒兜底后移除），复用已真机验证的「Compose 浮层可覆盖 SurfaceView」
路径。真机缓存命中下加载窗口 <0.5s 无法截到加载帧，按覆盖路径判定有效。

验证：171 条单测全绿；最终 30fps 包安装后冒烟截图 `output/ab-13-final-30fps.png`
（底图、图钉、浮层正常）。中间产物 `output/ab-perf/frames_{30,60}fps.txt`。

### 4.13 ABI 拆包与 release 混淆（2026-12-01）

**ABI 拆包**（`build.gradle.kts`）：高德地图 so 只提供 `arm64-v8a`（31MB）与
`armeabi-v7a`（23MB）——现有 universal 包里 x86/x86_64 目录只有 androidx 的 so，
模拟器本来跑不了高德。因此 `splits.abi` 只含这两个 ABI + `isUniversalApk = true`，
对 debug/release 都生效，`:app:assembleDebug` 从单一 APK 变为三个产物：

| 产物 | 体积 | 说明 |
| --- | --- | --- |
| debug（原单包） | 80M | 现拆为下面三个 |
| app-arm64-v8a-debug | 57M | 真机日常安装用这个 |
| app-armeabi-v7a-debug | 49M | 32 位旧设备 |
| app-universal-debug | 79M | 兜底 |

release 经 R8 后：arm64 **46M** / v7a **38M** / universal **68M**。

**keep 规则**（`proguard-rules.pro`，R8 全程无警告）：

- 高德合包按官方 FAQ 全 keep：`com.amap.api.maps/mapcore/offlineservice/trace/.**`、
  `com.autonavi.**`、`com.amap.api.location/fence/services.**`、`com.loc.**`、
  `com.autonavi.aps.amapapi.model.**`——这些类走反射/资源名/JNI，混淆即黑屏或初始化崩溃。
- **枚举常量名是持久化 key**：`SpotKind.fromName()` / `SpotSource.valueOf()` 按名字字符串
  回读 SharedPreferences，混淆会让已存点位全部退化成 OTHER/MINE，因此整类 keep。
- 通用：`SourceFile,LineNumberTable`（堆栈可读）、`Signature`/`*Annotation*`（Gson/Room）、
  `-keepclasseswithmembernames` 保护 JNI native 方法。
- 不重复声明：Nordic Mesh AAR 自带规则已全 keep `no.nordicsemi.android.mesh.**` +
  spongycastle；Gson jar 自带 `META-INF/proguard/gson.pro`；Room AAR 自带 consumer rules。

**真机验证**（OnePlus PJD110，release 未签名 → `zipalign` + 本地 debug keystore
`apksigner` 签名后覆盖安装）：冷启动无崩溃（crash buffer 0 条 FATAL）；
首页 BLE 设备列表正常（Mesh/Room/Gson 数据链路 OK）；地图底图、图钉渲染正常；
点开既有点位卡片类型显示「城市」——枚举 keep 生效的直接证据；POI 搜索 coffee
返回 5 条真实结果——搜索 SDK keep 生效。验证后已装回 debug 包。

**注意**：release 当前无 signingConfig（产出 unsigned APK），构建脚本刻意不写死
签名材料；正式发布前必须配置 release 签名，且高德 key 要按正式签名 SHA1 重新登记。
`isShrinkResources` 刻意保持 false（高德 assets/反射资源多），留待单独一轮验证。

### 4.14 标注分级渲染与自定义图标（2026-12-01）

来源：`docs/reference-app-pitravel-5.20.0.md` §2.4。对方 `RecommendMarker` 用
`hideBubbleZoomLevel` / `littleBubbleZoomLevel` 两个阈值 + `EmojiItem` 实现「城市级只看点、
街道级看名称」，**不是换一张更简洁的底图**。本轮只做参考笔记 §4 里的两行
（`Spot` 加 `icon` + 分级渲染），底图开关、`RENDER_FPS=30`、定位与生命周期一律不动，
保持单变量可归因。

#### 数据链路

| 位置 | 改动 |
|---|---|
| `core/model/PlaceModels.kt` | `Spot.icon: String?`（emoji）；`toJson()` 用 `putOpt`（null 不写字段）、`fromJson()` 判 `isNull`；新增 `SPOT_ICON_PRESETS` 10 个摄影语义 emoji |
| `map/MapTypes.kt` | `MapMarker.icon` / `MapMarker.label`；新增纯函数 `markerLevelFor(zoom)`、`MarkerLevel{DOT,ICON,NAME}` 与两个阈值 `ZOOM_SHOW_ICON=13f` / `ZOOM_SHOW_LABEL=15.5f` |
| `ui/places/PlacesScreen.kt` | 构造 `MapMarker` 时带 `icon = spot.icon`、`label = spot.name` |
| `ui/places/SpotEditorScreen.kt` | 「地图图标」Section：10 个预设 chip + 「默认」+ 自定义输入（`take(8)`） |
| `map/AMapEngine.kt` | 三档自绘位图 + 跨阈值重绘节流 |

阈值是纯函数，JVM 单测 `MarkerLevelTest` 锁边界；`SpotTest` 锁 icon 的 JSON 往返与
null / 空白回落。**旧数据没有 `icon` 字段，读回来就是 null，不需要迁移。**

#### 三档形态（对齐对方 25/28dp 圆点、108×60dp 气泡、12sp 白描边）

| 档位 | zoom | 形态 |
|---|---|---|
| DOT | < 13 | 24dp 小圆点，无 emoji、无名称，城市级密集时不糊成一片 |
| ICON | 13 ~ 15.5 | 28dp 圆底 + emoji（无图标时回落白点） |
| NAME | ≥ 15.5 | 28dp 圆底 + 名称气泡（12sp、白描边 2dp、单行 ellipsize、宽 ≤108dp） |
| 选中 | 任意 | 40dp 圆 + 强制出气泡（不受阈值限制） |

默认相机 16f 落在 NAME 档，进地图就能看到名称；选中点始终放大出气泡。锚点固定在尖脚尖端
（`anchor(0.5f, 1f)`），切档只换 bitmap，不改 anchor、不 remove/add 覆盖物。
emoji 用系统字体 fallback 绘制，个别 ROM 显示为方框也不影响标注可用性。

#### 性能（§4.8 结论不变）

- `onCameraChange` 每帧都回调，但只做一次 `markerLevelFor` 数值比较；
  **只有跨阈值**才遍历 markers 调 `setIcon`。`setMarkers()` 用同一档位，靠
  `renderedLevel` 差量：marker 自身没变就不重绘。
- 名称气泡按文字宽度动态生成 bitmap，`iconCache` 以
  `IconKey(kind, selected, level, icon, label)` 为 key，上限 128 条，超限直接 `clear()`
  （marker 已持有自己的 descriptor，不受影响）。
- 本轮**没有**改 `MapView` / `setRenderFps` / 底图类型 / `PoiFilter`，
  瓶颈仍在高德 GL 底图绘制，Compose 层不参与。

#### 明确没做（留给后续，别混进同一轮 A/B）

`PlaceCollection` 地点合集、底部卡折叠/展开两态、`StrokeTextView` 组件化。
（碰撞避让与点聚合已在 §4.15 单独一轮落地。）

> 本节「底图开关 / `PoiFilter` 一律不动」是当时为保持单变量而设；§4.15 按参考笔记 §1 的
> 结论恢复底图 POI 文字与图标。两者不矛盾：先用单变量验证标注分级，再治理标注密度。

验证：`:app:compileDebugKotlin` + `:app:testDebugUnitTest` 通过，**178 条单测 0 失败**
（171 → +2 `SpotTest` +5 `MarkerLevelTest`）。

**真机复核（2026-12-01 补做，NDK 阻塞已解除）**：本机 `~/Library/Android/sdk/ndk/` 缺
`28.2.13676358` 时，`cargoBuildAndroid` 报 `NDK is not installed`。国内 Android SDK 镜像
（清华 TUNA、中科大 USTC）对 `android-ndk-r28c-darwin.zip` 均 404，阿里云 / 腾讯云在本机
TLS 握手失败；`sdkmanager`(cmdline-tools 23.0) 已弃用且忽略 `--proxy`，会退回失败的系统代理。
最终经本机 7890 代理从 `dl.google.com` 直下官方包（952,495,160 B，
SHA1 `fc20a6bf15a30fb3428c9b60a7308793a362dc6d`，1m31s / 10.3 MB/s），
`ditto -x -k` 解压后重命名到 `ndk/28.2.13676358`（`source.properties` 的
`Pkg.Revision` 一致）。`:app:assembleDebug` **BUILD SUCCESSFUL in 2m46s**，
`app-arm64-v8a-debug.apk` 装到 OnePlus PJD110 复核：

- 默认 zoom 16（NAME 档）：选中点 40dp 红色水滴 + 白色圆角名称气泡（12sp 深色字 +
  白描边、单行省略），底部折叠详情卡正常；
- 旧数据无 `icon` 字段时圆心回落**白色小点**，不是方框或空图；
- 编辑页「地图图标」选 📷 保存后 `lighthub_places.xml` 落盘 `"icon":"📷"`，
  回地图圆心显示 📷，**真机 emoji 字体正常**；
- `showMapText(false)` + PoiFilter 生效，底图无 POI 文字与图标（**§4.15 已撤销**）。

截图：`output/pitravel-icon-level-name.png`（无 icon，回落白点）、
`output/pitravel-icon-level-emoji.png`（📷）。

**仍未覆盖**：DOT / ICON 两档需要双指缩放手势，`adb input` 无法模拟多点触控，
视觉上未复核；阈值边界由 `MarkerLevelTest` 的 5 条 JVM 单测保证，
等手工捏合时再补。

### 4.15 点聚合、名称气泡避让与底图 POI 恢复（2026-12-01）

来源：`docs/reference-app-pitravel-5.20.0.md` §2.3 / §2.4 剩下的两行
（`CollectionClusterMarkerView` 聚合、`tab2/map/page/collision/` 气泡避让），
以及 §1 的结论「简洁靠治理标注，不靠关底图」。本轮把 §4.10 里为压制导航类 POI 而做的
`showMapText(false)` + 全屏 `PoiFilter` **撤销**，改用标注侧治理接管画面密度。

#### 为什么把底图文字 / 地标加回来

§4.10 当时为消掉「突兀的加油站图标」并减轻拖动负担，关掉了全部底图文字与 POI 图标。
但拆包确认圆周旅迹用的是**高德标准底图**，只在个别页面 `showMapText(false)`；它的清爽
来自 `MapRecommendOverlay` 决定「哪些点显示、以什么形态、重叠了怎么办」。找拍摄机位时
路名、地铁站、地标本身就是参照物，全关掉反而伤可用性（§4.8 也把「隐藏底图 POI 文字」
列为「会伤可用性」的取舍）。所以：底图恢复标准 POI + 地名，简洁交给聚合与避让。

仍然关闭的只有导航类叠加层与 3D 楼块，与地标 / 文字无关：
`setTrafficEnabled(false)` / `setRoadArrowEnable(false)` /
`setConstructingRoadEnable(false)` / `setTouchPoiEnable(false)`，以及 attach 里的
`showBuildings(false)` / `showIndoorMap(false)`。POI 保持不可点，避免和 marker 点击、
长按标注抢手势。`simplifyBaseMap()` 相应改名 `configureBaseMap()`。

#### 纯算法层 `map/MarkerLayout.kt`

刻意不依赖任何 Android 类型，阈值 / 分组 / 碰撞都能在 JVM 单测里锁定，
`AMapEngine` 只负责喂坐标、画 bitmap。

| 函数 / 类型 | 作用 |
| --- | --- |
| `clusterMarkers(markers, zoom, radiusWorldPx)` | Web Mercator 世界像素距离贪心聚合；`CLUSTER_RADIUS_DP = 44f`；组 id 取组内最小成员 id，稳定可复现 |
| `MarkerGroup` | 单点也是一组（`count = 1`），渲染层只有一条代码路径；`representative` 优先取选中点 |
| 选中豁免 | `selected` 的点**永远独立**，否则从列表点开某点会被聚合吞掉、选中气泡消失 |
| `ZOOM_CLUSTER_MAX = 19f` | 到顶不再聚合，保证「点一下散开」有终点；点击聚合点在引擎内部 `zoom + 2` |
| `resolveLabelCollisions(boxes, paddingPx)` | 按 `labelPriorityOf()`（选中 100 > 星标 3 > 精选 2 > 普通 1 > 草稿 0）贪心保留，同优先级按 id 稳定排序 |
| `LabelBox` | 名称气泡 + 圆头 + 尖脚的屏幕占位框（108×56dp 近似），投影用 `projection.toScreenLocation()` |

不用固定网格聚类，是因为网格边界会把两个近点拆开、还得做九宫格合并；本项目点位是手工
标注的几十个量级，O(n²) 完全够用（§11「超 2000 点再优化」的口径不变）。

#### `AMapEngine` 渲染链路

- 收敛成一次 `refreshAll()`：**重新聚合 → 投影算避让 → 差量同步覆盖物**。调用点只有三处：
  点位数据变化、缩放跨档（`onZoomChanged`）、相机移动结束（`onCameraChangeFinish`）。
  `onCameraChange` 每帧只做一次 `markerLevelFor` 数值比较，不跑投影、不跑 O(n²)。
- `markers` 改存 `RenderedState(group, level, showLabel)`，只有分组 / 档位 / 气泡可见性
  变化才 `setIcon`，不 remove/add。被避让抑制的点**回落成不带名称的圆点 / emoji**，图钉仍在。
- 聚合点自绘 36dp 蓝色数字圆（复用 `markerBitmap` 的水滴几何，锚点仍 0.5/1），>99 显示 `99+`；
  点击在引擎内部消化为放大，合成 id 不抛给上层，`MapEngine` 接口与 `PlacesScreen` **零改动**
  （对应参考笔记 §4「碰撞避让与聚合放在 AMapEngine 内部」）。
- 聚合点还生成一个**障碍框**（`CLUSTER_OBSTACLE_PRIORITY = 90`）参与避让：真机发现数字圆
  会压住邻近的名称气泡，光给「要出气泡的点」算框不够。障碍框优先级低于选中点(100)，
  选中气泡永远优先；同时把选中点设为**唯一** zIndex=1，杜绝同层级绘制顺序压字。
- `icon()` 增加 `showLabel` 参数，`IconKey(kind, selected, level, icon, label)` 天然区分
  「同名有气泡 / 无气泡」两张图，缓存无需改结构。

#### 验证

`:app:compileDebugKotlin` + `:app:testDebugUnitTest` + `:app:assembleDebug` 全通过，
**193 条单测 0 失败**（178 → +15 `MarkerLayoutTest`：聚合 8 / 避让 7）。

真机（OnePlus PJD110）：

- 底图地名（北京市 / 海淀区 / 顺义区…）、道路编号（G7 / G45 / S11 / G230…）、POI 图标
  （首都机场、森林公园…）全部恢复，两个自有图钉正常；
- 为触发聚合，临时向 `lighthub_places.xml` 追加 2 个相距约 10m 的探针点（**可逆注入**：
  验证后按字节还原并重启，探针数 0、与原文件 `IDENTICAL`）：3 个近点合并成蓝色数字圆「3」，
  远处另一个点保持独立红点，符合阈值；点击聚合圆地图放大，交互不崩；
- NAME 档选中「朗园天台停车场」：40dp 红水滴 + 📷 + 完整白色名称气泡（未被数字圆压住），
  底图文字与气泡白描边共存仍清晰。

截图：`output/pitravel-cluster-poi-restored.png`、`output/pitravel-cluster-3.png`、
`output/pitravel-cluster-bubble.png`。

#### 明确没做（留给后续）

`StrokeTextView` 组件化、>2000 点时的网格 / 四叉树聚合优化。DOT / ICON 两档仍需
手工捏合缩放复核（`adb input` 无法模拟多点触控）。
**地点合集与底部卡两态已在 §4.16 完成**，不再是待办。

---

### 4.16 地点合集收录与底部卡两态（2026-12-01）

来源：`docs/reference-app-pitravel-5.20.0.md` §3（`CollectionItem` / `explore_*` /
「待规划池」）与 §4 的迁移清单。参考笔记 §2.4 的第 1 条规则——
「不一点就全屏，地图上下文不丢」——是这一轮的交互总纲。

#### 两张表，方向单向

| 表 | key | 内容 | 上图？ |
| --- | --- | --- | --- |
| `spots` | `spots` | 我的点位（含从合集收录来的） | 是 |
| `collections` | `collections` | 地点合集（模板） | **否** |

合集里的 `places: List<Spot>` 只是模板，不参与 `setMarkers()`、不参与筛选与聚合；
只有**收录**（复制）后才成为 `source = MINE` 的 Spot。方向刻意做成单向
「精选包 → 我的点位」：反向「我的点位 → 合集」属于分享 / 协作，会引入账号与服务端，
撞 §8 的纯本地红线，本轮不做。

`PlaceCollection` 字段：`id / name / city / description / cover(emoji) /
visibility(先只 PRIVATE) / source(SEED/MINE) / places / updatedAt`。
封面只存 emoji，不打包图片资源。`Spot` 新增 `sourceCollectionId: String?`，
`toJson()` 用 `putOpt`、`fromJson()` 判 `isNull`，老数据直接回落 null、无需迁移。

#### 收录逻辑（`core/model/CollectionLogic.kt`，纯 Kotlin）

- **复制而非引用**：收录后改备注 / 参考图 / 收藏不影响合集；`asCollectedFrom()`
  把 `source` 改成 `MINE`、带上 `sourceCollectionId`、清掉 `star / visitedAt`，
  但 `bestTime / facing / tags / note / icon / photos` 一并带过来。
- **保留原 id**：两张表 id 空间隔离（种子点 `seed-` 前缀、用户点 UUID），保留 id
  才能幂等判断「已收录」并支持精确取消收录（`id + sourceCollectionId` 双条件）。
- **按坐标容差去重**：`COLLECT_DUPLICATE_RADIUS_M = 20.0`，附近已有点（手动标的或
  别的合集收录的）返回 `DuplicateNearby(name)`，不重复入库。
- **待规划池**：`pending()` = 合集里还没被收录的点，UI 默认显示「待规划」，
  支持单条收录与「全部收录」批量；批量先在内存里算完整结果再写一次盘。
- `CollectOutcome` 是 sealed 而不是 Boolean，UI 能说清「为什么没成功」。

#### 内置精选包

`CollectionCatalog.seed()` 内置 2 个示范合集（北京日落 4 点 / 上海夜景 3 点），
每个点都带时段、朝向、标签、备注——**拍摄档案才是 A 层精选包的价值**，
POI 检索（B 层）只有名字和坐标，按 §5.3 只能叫「候选」。
v1 用代码内置而非 `assets/places/spots_seed.json`：纯本地、可 JVM 单测、不引入打包资源；
`PlaceCollection` 的 JSON 往返已经预留好，后续替换种子只需改 `seed()` 实现。
首次启动写入 `collections` key，此后尊重用户的删除 / 编辑，不再重置
（注意「key 不存在」与「空数组」要区分）。

#### UI

- 右侧按钮栈新增「地点合集」入口（`Lucide.Layers`）。合集是全屏浏览页
  （`ui/places/CollectionsScreen.kt`），放在 `PlacesScreen` 的 Box **最后**，
  用 `pointerInput` 吃掉手势，盖住悬浮控件但保留底部导航；返回键先退详情再退列表。
- 列表显示封面 / 名称 / 城市 / 描述 / `n 个地点 · 已收录 x · 待规划 y`；
  详情逐条显示档案，状态「待规划 / 已收录 · 在地图上可见」，操作「收录 / 取消收录」，
  底部「全部收录（n）」；操作结果用 2.6s 的浮动提示反馈（放底部按钮上方，
  真机发现放顶部会压住描述）。
- **底部卡两态**：`SpotSummaryCard` 默认折叠——名称 + 距离/类型 + 收藏/编辑/
  展开/关闭 +「布光(编辑档案) / 导航」，约 1/8 屏；点 chevron 才展开时段/朝向/精度、
  标签、备注，以及收录点的「取消收录」。选中另一个点时自动收回。
  `AnimatedContent` 的 key 仍是 spot.id，两态只切内容、不进全屏、不引入
  `BottomSheetScaffold`（§11 手势冲突）。`MapEngine` 接口与 `HomeScreen` 零改动。

#### 验证

`compileDebugKotlin` + `testDebugUnitTest` + `assembleDebug` 全绿，
**210 条单测 0 失败**（193 → +9 `CollectionLogicTest` +6 `PlaceCollectionTest` +2 `SpotTest`）。

真机（OnePlus PJD110）：合集列表 2 个 / 详情 4 条待规划 →「全部收录」后 4 条落盘
（`source=MINE`、`sourceCollectionId=seed-bj-sunset`、档案字段齐全）、状态变
「待规划 0 · 已收录 4」；地图上出现新点（含蓝色聚合圆）；选中收录点，
折叠态只显示「公园 · 来自合集」，展开态补出「日落前 · 机位朝西」、标签、备注与
「取消收录」。**测试收录的 7 个点已按字节还原**：备份 `IDENTICAL`、收录点 0、
App 重启同步，设备 `accelerometer_rotation` 恢复为 1。

截图：`output/pitravel-collection-{list,detail,collected,map}.png`、
`output/pitravel-card-{collapsed,expanded}.png`。

#### 明确没做

新建合集 / 把我的点位加进合集（反向）、公开权限、多人协作、云同步、AI 拍照采集、
`StrokeTextView` 组件化、>2000 点的网格聚合。DOT / ICON 两档仍需手工捏合复核。

### 4.17 日出日落卡片（2026-12-01）

`core/sun/SunCalc.kt`：NOAA 太阳计算表算法，只依赖 `kotlin.math` 与 `java.time`（minSdk 26 自带），
不联网、不引第三方天文库。

- `times(lat, lng, date, zone)`：日出 / 日落 / 正午；天顶角取 90.833°（折射 + 视半径），
  赤纬按估出的时刻再迭代一次。时区与经度错位（如 UTC+14 的西经岛屿）时按本地日期差平移 UTC 基准。
  极昼 / 极夜时日出日落为 null，用 `polarDay` 区分。
- `position(lat, lng, instant)`：方位角（0 = 正北，顺时针，与 `GeoUtils.bearingDegrees` 同口径）与高度角。
- `brief(...)`：底部卡展开态一行「日出 07:17 · 日落 16:50 · 日落时逆光」。太阳在地平线上按此刻判光向，
  否则按当天日落时刻；未标朝向只给时间。时间四舍五入到分钟。
- `GeoUtils.lightDirectionLabel` 的 `lightAzimuth` 是**光线行进方向**（太阳方位 + 180°），已在 KDoc 写明；
  直接传太阳方位会把逆光判成顺光。
- 只展示，不写回 `Spot.bestTime`。

验证：`SunCalcTest` 6 条——北京 / 上海 / 广州 × 春分 / 夏至 / 冬至共 9 组日出日落对 timeanddate.com
（±2 分钟；广州三组与北京冬至日落逐条核对过）、夏至北京正午方位 180° 高度 73.5°、北京日落方位
（夏至 302° / 冬至 240°）、奥克兰 / 檀香山 / 洛杉矶 / 基里巴斯事件落在请求的本地日期、特罗姆瑟极昼极夜、
`brief` 文案分支。全量 **224 条单测 0 失败**。

真机（OnePlus PJD110，2026-12-01 23:34）：「北苑高架观景点」（朝向 200°）展开态显示
「日出 07:17 · 日落 16:50 · 日落时逆光」（日落方位约 238°，光向约 58°，夹角 142° → 逆光，正确）。
截图 `output/r1-sun-card.png`。未注入任何数据。

#### 明确没做

蓝调 / 黄金时刻区间、月相、按日期翻看、写回 `bestTime`、地图上画太阳方位线。

### 4.18 POI 候选一键存点位（2026-12-01）

- `MapEngine.searchNearby(radiusMeters = 3000)`：高德 `PoiSearchV2` 周边检索，以**地图中心**为圆心，
  分类只取 `110000` 风景名胜（含公园广场），20 条，按距离排。与关键词搜索共用 `searchPoi()`。
  高德 POI 坐标本身就是 GCJ-02，直接入库。客户端 SDK 完成，不起后端。
- `core/model/PoiLogic.kt`（纯函数）：
  - `duplicateOf(spots, poi)`：同名（忽略首尾空格与大小写）且 < 50 m，或不论名字 < 5 m，视为已有点位，取最近的一个；
  - `toSpot(poi)`：名称 / 地址去首尾空格，`source = MINE`、`kind = OTHER`、不带合集来源。
- `PlaceSearchDialog`：输入框为空时多一个「附近可拍」按钮；地图结果每行尾部是「存为点位」，
  已有对应点位时显示「已标注」并跳到该点。存完留在对话框里，该行随 `spots` 刷新变成「已标注」，可以连续收几个。
  点行本身仍是原来的「在地图上看一眼」。

验证：`PoiLogicTest` 5 条（同名近 / 同名远 / 异名叠点 / 多个命中取最近 / 转换字段），全量 **229 条单测 0 失败**。

真机（OnePlus PJD110，23:39）：「附近可拍」返回景山公园观妙亭、周赏亭、绮望楼等；点「存为点位」后
`lighthub_places.xml` 新增 `景山公园-观妙亭`（39.924613, 116.397681，地址齐全，`source=MINE`），该行变「已标注」。
**测试数据已逐字节还原**：改动前备份 SHA1 `71f322e2…`，force-stop 后拷回、重启 App 后仍一致，观妙亭 0 条，
`accelerometer_rotation` 为 1。设备上留有备份副本 `files/r2a_backup_places.xml`（按本机规则不做删除）。
截图 `output/r2a-{nearby,saved}.png`。

#### 明确没做

POI 分类 → `SpotKind` 自动映射、半径/分类可选、分页加载更多、2000 上限时的失败提示（R2b「假成功」一并修）。
已知小问题：搜索后软键盘不收起（`LocalFocusManager` 在 Dialog 窗口外，改动前就有）。

### 4.19 数据可信度：建点精度地址、上限、参考图事务、重新对位（2026-12-01）

规则集中在 `core/model/SpotRules.kt`（纯函数），UI 只调用。

| 问题（改前） | 修法 |
| --- | --- |
| **新点位精度 / 地址丢失**：`newSpot()` 只建 `Spot(name, lat, lng)`，站在机位上点「就这里」也丢掉定位精度和定位地址；地图上挑的点永远没有地址 | `SpotRules.draftAt(point, fix)`：点落在最近 60 s 定位的精度圈内（至少 10 m）才带上定位精度和地址，否则精度记 0（地图挑点，GPS 精度不适用）。仍没地址时调 `MapEngine.reverseGeocode()`（高德 `GeocodeSearch`，最多等 2 s，失败留空不挡建点）。期间「就这里」显示「读取地址…」并禁用取消 |
| **2000 上限「假成功」**：`upsert` 静默丢弃，编辑页照样关闭并提示「已标注」 | `PlaceRepository.upsert` 返回 Boolean（规则 `SpotRules.upsert` 返回 null 表示拒收）。编辑页 `onSave` 改为 `(Spot) -> Boolean`，失败时留在编辑页提示；R2a 搜索对话框失败时在状态行提示 |
| **参考图非事务**：多选超过 9 张时多出的照样写盘再丢弃；删图立刻删文件，取消编辑后点位指向不存在的图；编辑已有点位时取消会留下本次导入的孤儿文件；系统返回键绕过清理 | 只导入放得下的张数并提示没导入几张；删图只改列表；`SpotRules.orphanPhotos(original, added, kept)` 统一算该删的文件——保存成功删「原有 + 本次导入 − 最终保留」，取消只删本次导入（新建仍删整个目录）；编辑页自带 `BackHandler`，导入中暂不响应返回 |
| **现有点无法重新对位**：编辑页提示「回到地图用准星再对一次」，但没有入口 | 展开态底部卡加「重新对位」：进准星模式（标题带点位名，相机移到原位置），「就这里」后 `SpotRules.repin()` 只改坐标 / 精度 / 地址，标签、备注、参考图、朝向、id 不动；挪动 ≤ 50 m 且没有新地址时保留旧地址，否则逆地理编码重取 |

验证：`SpotRulesTest` 6 条（定位圈内外、10 m 下限、repin 保档案与地址规则、上限拒新收旧、保存 / 取消两种孤儿图计算），
全量 **235 条单测 0 失败**。

真机（OnePlus PJD110，23:45–23:46，先备份 `lighthub_places.xml` SHA1 `71f322e2…`）：
- 「北苑高架观景点」展开 →「重新对位」→ 准星标题「把准星对准「北苑高架观景点」」，拖动后「就这里」：
  坐标 39.998 / 116.402 → 39.998196 / 116.402234，原本空的地址补成「北京市朝阳区大屯街道慧忠北路慧忠里小区」，
  标签与备注不变，卡片自动重开。截图 `output/r2b-repin.png`、`output/r2b-repinned.png`。
- 新建：「+」→「就这里」→ 编辑页「坐标」段直接带出逆地理编码地址；系统返回键关闭编辑页，未写入点位、未生成 `files/places`。
  截图 `output/r2b-new-spot-address.png`。
- 还原：force-stop 后拷回备份，重启 App 后 SHA1 仍为 `71f322e2…`，`accelerometer_rotation` 为 1。

**没在真机上走**：参考图导入（需要从相册选图，涉及个人照片，未操作），上述事务逻辑只由单测覆盖；2000 上限未在真机上灌数据复现。

#### 明确没做

编辑页内直接重新对位（要跨 overlay 回到地图，改走底部卡入口）、批量重新对位、参考图导入中途可取消、上限从 2000 改为可配。

### 4.20 列表筛选与排序（2026-12-01，M3 收口）

`core/model/SpotQuery.kt`（纯函数）：

- `SpotQuery(starOnly, kinds, times, origin)`：维度之间「且」，同一维度多选「或」，空 = 不限。
  时段按包含匹配（「日落前 30 分钟」命中「日落前」）；来源分「我标的」（含 POI 存点）与「合集收录」（`sourceCollectionId != null`）。
- `SpotSort`：距离 / 最近更新 / 类型 / 时段 / 来源。主键相同再按距离、名称、id 比，**结果与输入顺序无关**，
  收藏或重组不会让列表跳动；没定位时「距离」退化为「最近更新」，chip 显示「距离（待定位）」。
  时段按一天先后（`SPOT_TIME_PRESETS` 顺序），自定义文字在后，未填最后。

UI：列表顶部四行横向滚动 chips——排序（单选）/ 筛选（全部、收藏、我标的、合集收录）/ 类型（多选）/ 时段（多选），
右侧让出 64dp 给地图按钮列；chips 是列表第一项，筛到 0 条时仍在，可直接取消。地图与列表共用同一个 `SpotQuery`，
地图按钮列的筛选下拉保留为快捷单选（收藏 / 单一类型），组合筛选时按钮高亮并显示「组合筛选」。排序只作用于列表。
筛选与排序只在内存里，切出地点页后重置，不写盘。

验证：`SpotQueryTest` 5 条（空查询、且/或组合、距离有无定位、类型/时段/来源排序、四种输入顺序下结果一致），
全量 **240 条单测 0 失败**。

真机（OnePlus PJD110，23:52–23:53，只读操作）：列表顶部 chips 正常；选「城市」+「最近更新」得到 4 条城市点、
最近改过的在首位，地图筛选按钮同步高亮；再加「收藏」得到空结果，chips 仍在，点「全部」恢复。
`lighthub_places.xml` 前后 SHA1 一致。截图 `output/r3-{list,filtered,combined}.png`。

> 真机数据说明：本轮开工时 `lighthub_places.xml` 已不是 R2b 还原后的 `71f322e2…`，而是 `af547c05…`。
> 逐条比对后唯一差异是「朗园天台停车场」在 23:50 被改过（朝向 221°、坐标挪约 1–2 m、补了地址），
> 发生在 R2b 还原之后、本轮安装之前，不是测试脚本所为，判断为用户在手机上的真实操作，**未做还原**。

#### 明确没做

筛选 / 排序持久化、按距离分段标题、地图上按排序高亮、名称排序、chips 折叠成「更多」。

### 4.21 影棚公开目录（2026-12-02，M2）

**决策**（§12 第 2 条，用户 2026-12-02 拍板）：影棚做**公开目录**，不做纯私有收藏夹。
在不引入后端 / 账号 / 联网的红线下，「公开」的落地方式是：目录随 App 打包发布，维护者改 JSON、随版本更新。

**数据与校验**（`core/model/Studio.kt`，纯函数）：

- 目录文件 `app/app/src/main/assets/places/studios.json`（JSON 数组）。**正式包目前没有这个文件 = 目录为空**，
  界面显示「目录还没有收录影棚。只收录商家授权、或商家自己公开并注明出处的信息」。
- `StudioDirectory.parse()` 逐条校验，坏条目跳过并记原因，不拖垮整份目录。必须有：`id`（唯一）、`name`、
  `kind`（WHITE / SET）、国内 GCJ-02 坐标、`address`、`updatedAt`（yyyy-MM-dd）、`source`：
  - `AUTHORIZED`（商家授权）必须带 `authorizedAt`；
  - `PUBLIC`（商家自己公开的信息）必须带可核对的 `url`；
  - 其它来源类型（例如爬取）一律拒收。`bookingUrl` 只接受 https。
- `isStale()`：超过 183 天没核对，卡片与详情标红「可能已过期」，详情顶部提示先联系确认。
- `approxDistance()`：楼栋级精度，只给「约 400 m / 约 1.2 km」。
- 单测 `shippedDirectoryFiles_haveNoRejectedEntries` 读正式与调试目录文件：有被拒条目或正式目录混入 `sample` 条目就让构建失败，
  维护者改坏 JSON 不会悄悄少掉影棚。

**调试示例**：`app/app/src/debug/assets/places/studios.json` 两条**虚构**条目（名称、地址都写明「虚构」，无电话，链接只用 example.com，
`sample: true`），只进 debug 包，界面带「示例」徽标与「示例数据（虚构）……不是真实影棚」横幅；第二条故意设为过期，用来看过期样式。

**界面**（`ui/places/StudioScreens.kt`）：

- 「影棚」分段不再是占位页：地图只画影棚标记（白棚白色、置景棚橙色，复用既有 `MarkerKind.STUDIO_*`，同样参与聚合与避让），
  底部是目录面板（家数 + 全部 / 白棚 / 置景棚）。点标记 → 底部卡（名称、类型、示例徽标、约距离、面积 / 层高、核对日期、收藏、详情、导航）。
- 详情全屏：规格 / 价格（无价格写「价格请咨询」）/ 位置（入口说明、导航、复制地址）/ 联系（拨号只打开拨号盘、预约页走外部浏览器，不用 WebView）/
  信息来源（类型、署名、授权日期或「查看出处」）/「信息有误」「申请下架」。
- 纠错与下架：生成文本（条目名、id、核对日期，不含任何本机数据），走系统分享面板，**不预设收件人、不自动发送**；App 不上传任何内容。
- 收藏只存影棚 id（prefs 键 `studio_stars`），与只读目录分开。返回键：先关卡片，再回外景。

**维护流程**（上目录前）：
1. 拿到商家书面授权（记 `authorizedAt`、留存授权材料），或确认信息是商家自己公开的并记下出处链接；
2. 楼栋级手标坐标（GCJ-02），写清 `floor` 与 `entrance`；
3. 填 `updatedAt` 为本次核对日期；按 §8 排除敏感区域；
4. 跑 `:app:testDebugUnitTest`，目录校验测试必须通过；
5. 收到「信息有误 / 申请下架」后核实，改或删条目并随下个版本发布；下架请求优先处理。

验证：`StudioDirectoryTest` 7 条，全量 **247 条单测 0 失败**，`assembleDebug` 通过。

真机（OnePlus PJD110，00:00–00:01，先备份 `lighthub_places.xml` SHA1 `af547c05…`）：影棚分段出现目录面板「2 家」、两枚标记先聚合后展开；
点白棚出卡、收藏后 prefs 写入 `studio_stars`；详情各段与示例横幅正常；「信息有误」弹出系统分享面板、正文预填、取消未发送；
置景棚卡显示「信息核对于 2026-03-01 · 可能已过期」。还原前 diff 只有 `studio_stars` 一处，拷回后 SHA1 复原。
截图 `output/r4-studio-{map,card,detail,correction,stale}.png`。

#### 明确没做 / 待补

- **真实影棚数据**：没有任何商家授权或已核对的公开来源，正式目录保持为空；我不编造真实商家。
- **纠错收件方**：没有维护者邮箱 / 渠道，分享面板由用户自选；定了渠道后可预填收件人。
- 照片与入口照片、微信、价格排序、驾车时间、用户自建影棚（`source = mine`）、打卡次数与私有备注、影棚 ↔ 场景一键布光（R5）。
- 未跑 `assembleRelease` 实际确认示例文件不进正式包（依据是 Gradle 的 debug 源集只进 debug 构建）。

---

## 5. 模块一 · 外景点位

### 5.1 界面元素（地图模式）

```
┌───────────────────────────────────────┐
│  [外景|影棚]              [定位][列表] │  ← 悬浮控件
│  [全部][收藏][海景][山野][城市]…       │  ← 筛选 chips
│              · ·  · ·                 │
│        ● 我的位置                     │
│      📍        📍(选中)                │
│                                       │
│  ┌─────────────────────────────────┐  │
│  │ 西岸灯塔机位           ☆  ✎      │  │  ← 选中浮动卡
│  │ 1.2 km · 海景 · 我的标注         │  │
│  │ ● 日落前 · 机位朝西 · 精度 ±8 m   │  │
│  │ [礁石][逆光]                     │  │
│  │ [ 布光 · 三点光 ]  [ 导航 ]       │  │
│  └─────────────────────────────────┘  │
│                                  (＋)  │
└───────────────────────────────────────┘
```

- 筛选实际上线的是：全部 / 收藏 / 7 个类型 chip；排序在地图页按距离（无定位时按最近修改）。
- 标记样式：我的（橙色水滴）、收藏（黄色），都是自绘 Bitmap，不用 SDK 默认红图钉。
- 「搜索」与「我的 / 精选」暂时没上：没有精选数据源之前，搜索只能搜自己的点位，价值不大（M3 一起做）。

### 5.2 标注流程（核心交互，已实现）

两种入口：

1. **准星模式**（主路径）：点右下角 ＋ → 屏幕中心固定一枚准星，拖地图把准星对到机位 → 底部实时显示坐标与「GPS 精度 ±8 m」→ 点「就这里」。
   比拖手指粗的图钉准得多，这也是 GPS 只有 ±10~50 m 时唯一靠谱的对位方式。
2. **长按地图**：直接以长按点开表单，适合已经大概知道位置的情况。

表单（全屏 overlay，沿用了项目里 `Overlay` 的既有写法）：

- 名称（可留空，保存时回落「未命名点位」）
- 类型 chip 单选（7 类）
- 最佳时段（日出前 / 上午 / 正午 / 日落前 / 蓝调 / 夜间）+ 自由文本
- 机位朝向：0–359 滑杆 + 中文方位（「西 · 260°」），也可选「不标朝向」
- 标签：空格 / 逗号 / 顿号分隔，去重，最多 8 个
- 参考图：系统相册多选，≤9 张，长边压到 1600px 存 `filesDir/places/{id}/`
- 备注、关联灯光场景（下拉选已有 `Scene`，顺带提示「还没有场景」）
- 底部显示坐标、逆地理地址、精度；精度 > 20 m 时提示「回到地图用准星再对一次」

5. **保存** → 写 `PlaceRepository`，列表按距离（或修改时间）插入，地图上出现标记。

编辑复用同一页面（`Overlay.EditSpot(draft, isNew)`）。新建时取消会删掉刚导入的参考图目录，避免孤儿文件。

### 5.3 推荐从哪来（最大风险，分三层）

| 层 | 来源 | 成本 | 覆盖 | v1 是否做 |
| --- | --- | --- | --- | --- |
| A | **内置精选包**：`assets/places/spots_seed.json`，按城市组织，人工整理 20–30 条带样片 | 人工 | 仅做过的城市 | 做骨架 + 1 个城市 |
| B | **地图 POI 检索**：把「观景平台 / 海边栈道 / 废弃工厂 / 天台」等关键词交给 SDK 的检索服务，转成候选点位让用户「收藏为我的点位」 | 零运营，按次计费 | 全国 | 做 |
| C | 社区共享（后端） | 高 | 全国 | 不做，留 schema |

要点：POI 检索结果只有名字和坐标，没有「什么时间拍、朝哪拍」，所以 B 层只能叫「候选」，**不能叫推荐**。真正的推荐必须带创作者视角（时段、朝向、样片），那只能是 A 或 C。v1 的诚实做法是：B 提供覆盖，A 提供质量，卡片上明确标注来源。

### 5.4 一个低成本高价值的功能：太阳位置

纯本地计算，不依赖任何接口，却能直接回答「这个点现在去拍是不是逆光」：

```kotlin
// core/sun/SunCalc.kt（NOAA 算法，纯函数）
data class SunTimes(
    val sunrise: Long?, val sunset: Long?,
    val goldenStart: Long?, val blueStart: Long?,
    val sunsetAzimuth: Float,       // 日落方位角
)
fun sunTimes(date: LocalDate, lat: Double, lng: Double, zone: ZoneId): SunTimes
```

卡片上渲染成一句话：「日落 18:42，方位 248°（画面右侧）· 你的机位朝 260°，接近正逆光」。有 `facing` 就能自动提示顺光 / 侧光 / 逆光。这一条会让整个模块立刻显得「懂摄影」，且离线可用、无接口成本。

---

## 6. 模块二 · 影棚

### 6.1 白棚 vs 置景棚

按**可拍内容**分，不按装修分：

| | 白棚（WHITE） | 置景棚（SET） |
| --- | --- | --- |
| 定义 | 无影墙 / 白墙白地胶 / 纯色背景，可控光 | 实景搭建：家居、办公室、咖啡馆、复古房间等 |
| 典型用途 | 产品、人像、抠像、lookbook | 剧情短片、广告、婚纱、口播 |
| 关键字段 | 无影墙尺寸、地胶颜色、层高、电源 | 场景风格标签、可改造程度、道具、窗/自然光 |
| 用户决策点 | 墙够不够大、灯能不能吊 | 景色对不对味、能不能改 |

地图标记：白棚用白底黑字的圆形标记，置景棚用橙底（`Accent`）。筛选 chips：全部 / 白棚 / 置景棚；排序：距离 / 价格 / 最近更新。

### 6.2 标点规则（影棚的坑）

影棚不是 POI，地图上通常没有。所以：

- 坐标由维护者/用户**在楼栋上手动标**，精度写死为「楼栋级」，UI 不显示「距你 1.2km」这种伪精确距离，改显示「约 1.2 km · 驾车 12 分钟」。
- 必填 `address + floor + entrance`，`entrance` 允许放一张「入口照片」。这是摄影师找棚时真正会卡住的地方。
- 详情页导航按钮走 `Intent` 唤起腾讯/高德地图 URI（`qqmap://map/marker?...` / `androidamap://...`），只导到楼，剩余靠 `entrance` 文字 + 照片。

### 6.3 点击 → 详情

用户要求「点击后弹出详细信息」，分两级，避免一点就全屏丢失地图上下文：

1. **点标记** → 底部浮动卡（约 120dp）：照片缩略 + 名称 + 类型徽标 + 面积/层高 + 距离 + 「详情」。
2. **点卡片** → 全屏详情页（`PlacesRoute.StudioDetail`），纵向分区：

```
[照片横滑 16:9，可全屏看]
光屿白棚  ·  白棚徽标  ·  ☆收藏
────────────────────────
180 ㎡   层高 5.2 m   无影墙 6×4 m
220V 32A · 可拉三相 · 有货梯
────────────────────────
价格   ¥280/时起 · 全天 ¥1800（不含灯）
       信息更新于 2026-11-18 · 信息有误？
────────────────────────
位置   朝阳区××路 8 号院 3 号楼 B1
       货梯下 B1，右转第二个蓝色卷帘门
       [导航]  [复制地址]  [入口照片]
────────────────────────
联系   [拨号]  [微信]  [预约链接]
────────────────────────
我的   去过 3 次 · 备注「灯位靠西墙，插座在柱子后」
       上次布光：场景「白棚三点光」→ 一键应用
────────────────────────
```

最后一块是差异化：影棚详情能直接调用 App 已有的 `Scene`，到场一键把灯调好。这是纯地图类 App 做不到的。

### 6.4 数据从哪来、怎么不过期

影棚信息（价格、电话、是否营业）天然易腐。设计上必须承认这一点：

- v1 只内置**少量示范数据**，字段标注 `source = "seed"`，卡片显著位置写「示例数据，请核对后使用」。
- 用户自建影棚 `source = "mine"`，只在本机，不进公共库。
- 每条详情底部固定「信息有误 / 我来补充」入口，反馈先落本地清单，后续版本再做上报。
- **商业发布前**：公开展示第三方商家名称、电话、价格，需要来源合规（商家授权或公开可查且注明来源），并保留纠错与下架通道。没有授权时，产品形态应退化为「我的影棚收藏夹」，仅本机可见。
- 每张卡必须显示 `updatedAt`，超过 6 个月标灰提示「信息可能已过期」。

---

## 7. 与灯光能力打通

这是把两个模块焊进主产品、而不是做成外挂地图的关键：

1. **点位 → 场景**：`Spot.sceneId` 指向 `HomeRepository.scenes` 里的某个场景。点位页「一键布光」直接复用 `home.apply(actions, drivers)`。
2. **场景 → 点位**：在场景卡片上加「记到点位」，反向建立关联（v2）。
3. **影棚 → 设备清单**：影棚详情显示「建议带：2× GC60 + 1× 柔光箱」（v2，需要器材库）。
4. 删除场景时把 `Spot.sceneId` 置空，避免幽灵引用 —— 已有 `HomeRepository.purgeDevice()` 的先例，加一个 `purgeScene(id)` 即可。

---

## 8. 存储、隐私与合规

### 存储

```kotlin
class PlaceRepository(context: Context) {
    val spots: StateFlow<List<Spot>>
    val studios: StateFlow<List<Studio>>
    fun upsertSpot(spot: Spot)
    fun removeSpot(id: String)          // 同时删 filesDir/places/{id}/ 下的图
    fun upsertStudio(studio: Studio)
    fun importSeedIfFirstRun()          // 首次启动读 assets/places/*.json
}
```

`SharedPreferences("lighthub_places")` + 两个 JSON 数组，与 `HomeRepository` 同一套路。数据量上限：点位 2000 / 影棚 500，超过后提示。

### 合规红线（逐条落到实现）

- 地图只接腾讯 / 高德 / 百度 / 天地图，**不用** Google、Apple、Bing、Mapbox、境外 OSM 瓦片；不自行拼接未审图瓦片。
- 不提供国界/行政区划的自绘或编辑能力；不截取、不修改地图审图号相关内容。
- 不在军事管理区、涉密单位等敏感区域提供标注或推荐；精选包入库前人工过一遍。
- 坐标统一 GCJ-02，不向第三方提供坐标偏移/纠偏能力。
- **我的点位、备注、参考图、影棚打卡记录只存本机**，不上传、不采集他人位置；分享必须是用户主动触发的导出（文本 / 分享码），导出内容不含 `myNote`。
- 位置权限仅「使用时」，不申请后台定位；拒绝后功能降级而非阻断。

---

## 9. 代码落点（M0 / M1 已按此落地）

```
app/app/src/main/java/com/zerok/lighthub/
├── map/
│   ├── MapEngine.kt          # 接口（唯一被 UI 依赖的地图抽象）
│   ├── MapTypes.kt           # GeoPoint / MapMarker / MarkerKind
│   ├── AMapEngine.kt         # 唯一 import 高德 SDK 的文件；夜间底图 + 自绘水滴图钉
│   ├── NoMapEngine.kt        # 无 key 降级
│   ├── MapEngines.kt         # 按 BuildConfig.AMAP_KEY 选实现
│   ├── LocationClient.kt     # 定位接口 + 高德实现 + 无 key 实现
│   ├── PlaceMapSession.kt    # 跨页面记忆相机 / 定位 / 选中项（见 4.6）
│   ├── MarkerLayout.kt       # 点聚合 / 名称气泡避让（纯函数，见 4.15）
│   └── GeoUtils.kt           # WGS84↔GCJ02、haversine、方位角、顺逆光（纯函数）
├── core/sun/SunCalc.kt       # 日出日落 / 太阳方位，本地计算（纯函数，见 4.17）
├── core/model/
│   ├── PlaceModels.kt        # Spot / SpotKind / SpotSource / PlaceCollection / JSON / parseTags
│   ├── CollectionLogic.kt    # 收录复制 / 去重 / 待规划（纯函数，见 4.16）
│   ├── CollectionCatalog.kt  # 内置精选包：2 个示范合集
│   ├── PoiLogic.kt           # POI 候选判重 / 转点位（纯函数，见 4.18）
│   ├── SpotRules.kt          # 建点精度地址 / 上限 / 重新对位 / 参考图孤儿文件（纯函数，见 4.19）
│   ├── SpotQuery.kt          # 列表筛选（且/或组合）与稳定排序（纯函数，见 4.20）
│   └── Studio.kt             # 影棚目录模型、来源校验、过期判断、纠错文本（纯函数，见 4.21）
├── data/places/PlaceRepository.kt  # 两张表 spots + collections；filesDir 参考图压缩导入
└── ui/places/
    ├── PlacesScreen.kt       # 第 4 页签内容：地图/列表、准星标注、底部卡折叠/展开两态
    ├── CollectionsScreen.kt  # 地点合集浏览 / 收录（见 4.16）
    ├── StudioScreens.kt      # 影棚目录面板 / 底部卡 / 详情（见 4.21）
    ├── SpotEditorScreen.kt   # 新建/编辑表单（名称、类型、时段、朝向、标签、参考图、场景）
    └── PlaceSearchDialog.kt  # 点位 / POI 关键词与周边搜索、一键存点位（见 4.18）
```

三星 SM-T733 上的点位标注表单。

![点位标注表单](screenshots/places-editor.png)

M3 的「精选包」已用 `CollectionCatalog` 代码内置落地（§4.16），后续可替换为
assets 下的 seed JSON 而不动数据结构。仍未做：`data/places/Studio*.kt`、
`ui/places/StudioDetailScreen.kt`、`core/sun/SunCalc.kt`。

已改的既有文件：

- `HomeScreen.kt`：第 4 个页签「地点」，`tab == 3` 时收起大标题与右上角工具/加号，内容区渲染 `PlacesScreen`；新增 `Overlay.EditSpot`；删场景时联动 `places.clearSceneRef`。
- `MainActivity.kt` / `LightHubApp.kt`：注入 `PlaceRepository`。
- `AndroidManifest.xml`：`ACCESS_FINE/COARSE_LOCATION` 去掉 `maxSdkVersion=30`，补 `INTERNET` / 网络与 WiFi 权限，加 `com.amap.api.v2.apikey` 的 `meta-data`。
- `app/build.gradle.kts`：`3dmap` 依赖、`AMAP_KEY` 的 `buildConfigField` + `manifestPlaceholders`、`buildFeatures.buildConfig = true`、单测的真实 `org.json`。

单测（全项目 149 条，0 失败）：

- `GeoUtilsTest` — GCJ-02 偏移方向与量级、境外不偏移、haversine、四方位方位角、罗盘标签、顺/侧/逆光判定、距离格式化。
- `SpotTest` — JSON 往返、缺字段容错、JSON null 的 `sceneId` 不当成字符串、标签解析去重与上限。

---

## 10. 里程碑

| 阶段 | 内容 | 验收 | 状态 |
| --- | --- | --- | --- |
| **M0 底座** | 依赖 + key 占位 + 权限 + `MapEngine` + 定位 + 夜间底图 + 第 4 页签 | 真机能进地图、看到自己位置、无 key 时显示降级卡不崩 | ✅ 已完成 |
| **M1 我的点位** | 准星标注 / 长按标注、编辑表单、参考图、列表模式、持久化 | 标点位后杀进程重进仍在；图片重启可读 | ✅ 已完成（真机点过准星标注、拖动对位、保存、卡片、编辑回填、列表筛选、相机恢复） |
| **M2 影棚** | 白棚/置景棚分类、种子数据、标点、浮动卡、详情页、收藏 | 点标记出卡、进详情、导航唤起第三方地图 | **功能完成，目录为空**（2026-12-02，§4.21）：公开目录管线、标记、卡片、详情、收藏、纠错 / 下架入口均已上线；正式包尚无真实影棚，需按维护流程录入 |
| **M3 推荐** | 精选包导入、POI 关键词候选、日出日落卡片、筛选排序 | 卡片正确显示今日日落与顺逆光提示 | **已完成**（2026-12-01）：精选包以「地点合集 + 收录」落地，底部卡折叠/展开两态（§4.16）、日出日落卡片（§4.17）、POI 候选（§4.18）、筛选排序（§4.20） |
| **M4 联动** | 点位 ↔ 场景一键布光、影棚打卡与备注、导出分享文本 | 点位页点「布光」，灯按场景变化 | 半成品：`Spot.sceneId` 与「布光」按钮已接上，尚无场景时会退化为「补充档案」 |

M0 + M1 已在高德 key 下跑通完整链路：夜间底图、WiFi/基站融合定位、蓝点、准星标注、拖动对位（坐标实时刷新）、保存落盘、标记渲染、卡片、编辑回填、列表按距离排序与筛选、从表单返回后的相机恢复。
唯一没在真机上验的是「参考图导入」——平板相册里没有素材，这条仍只有代码路径。

---

## 11. 风险与对策

| 风险 | 影响 | 对策 |
| --- | --- | --- |
| 没有高德 key | 地图不渲染，功能不可用 | `NoMapEngine` 降级为列表模式 + 说明卡；不进定位流程 |
| `3dmap` 与 `location` 重复类 | 打包直接失败 | 只引 `3dmap`（已内置定位全套类），文档里写死这条 |
| 影棚数据过期/未授权 | 误导用户、合规风险 | 显示更新时间、标注来源、纠错入口；无授权时退化为私有收藏 |
| 室内 GPS 只到楼栋 | 用户找不到门 | `floor/entrance` 必填 + 入口照片 + 导航到楼 |
| 地图与底部抽屉抢手势 | 交互卡顿 | 地图/列表双模式，不用 `BottomSheetScaffold` 包地图 |
| 标注点变多后卡顿 | 滚动掉帧 | 先全量绘制（≤2000），超量再接点聚合 |
| 参考图占空间 | 存储膨胀 | 长边 1600px、JPEG 85，单点 ≤9 张；取消新建时删目录 |
| 地图 SDK 生命周期漏回收 | 内存泄漏 / 后台耗电 | `DisposableEffect` 转发 `onResume/onPause`，`onDispose` 里 `destroy()` |
| 进入编辑页会重建地图 | 相机位置与选中态丢失 | 已解决：`PlaceMapSession` 记忆相机 / 定位 / 选中项，加载完再恢复（见 4.6）；仍沿用现有 overlay 架构，不引入路由库 |

---

## 12. 还差的两件事

~~高德 key~~ 已配好（`app/local.properties` 的 `AMAP_KEY=`，32 位），夜间底图、定位、标注都已在三星平板上跑通。

1. **精选数据**：v1 只做「你所在城市 20–30 条」的示范包，还是先只做 POI 候选 + 用户自建？
2. ~~**影棚数据来源**~~ **已定（2026-12-02）：公开目录**，随包发布、来源必填，见 §4.21。

另外两个小尾巴：参考图导入还没在真机上点过（相册无素材）；debug APK 因高德 so 已到 ~71 MB，真要分发时按 abi 拆包。

默认建议：精选包留空骨架、用 POI 候选顶上；影棚先做「私有收藏 + 少量示例」，M2 再决定要不要公开。
