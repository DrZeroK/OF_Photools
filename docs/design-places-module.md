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

`aMap.mapType = AMap.MAP_TYPE_NIGHT`，底座直接是深色路网，不需要样式 ID、不压暗文字。标记全部自绘（水滴形 + 白描边），橙色是我自己的点位、黄色是收藏，与 App 的 `Accent` 一致。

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

- 用独立 `AMapLocationClient` 持续定位，保留真实 `accuracy`、地址和逆地理信息给业务层。
- 交给地图图层的 `Location` 副本把 `accuracy` 固定为 `0.1f`，精度圆因此只有一个像素。
- 原生蓝点、方向锥、跟随模式和指南针全部保留；图层样式仍设 `strokeWidth(0f)` 兜底。
- 定位源随 `activate/deactivate` 启停，并过滤偶发的 `(0,0)` 坐标；销毁地图时释放客户端。

真机复测覆盖「冷启动首次进入 → 切页返回 → 朝向跟随 → 恢复北朝上」：圆盘未再出现，
蓝点、定位居中、附近街区视角及底部控件均正常。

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
│   └── GeoUtils.kt           # WGS84↔GCJ02、haversine、方位角、顺逆光（纯函数）
├── core/model/PlaceModels.kt # Spot / SpotKind / SpotSource / JSON / parseTags
├── data/places/PlaceRepository.kt  # SharedPreferences + filesDir 参考图压缩导入
└── ui/places/
    ├── PlacesScreen.kt       # 第 4 页签内容：外景/影棚分段、地图/列表、准星标注
    └── SpotEditorScreen.kt   # 新建/编辑表单（名称、类型、时段、朝向、标签、参考图、场景）
```

三星 SM-T733 上的点位标注表单。

![点位标注表单](screenshots/places-editor.png)

后面 M2/M3 预计新增：`data/places/Studio*.kt`、`ui/places/StudioDetailScreen.kt`、
`core/sun/SunCalc.kt`、`assets/places/*_seed.json`。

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
| **M2 影棚** | 白棚/置景棚分类、种子数据、标点、浮动卡、详情页、收藏 | 点标记出卡、进详情、导航唤起第三方地图 | 未开始（页签内是占位说明） |
| **M3 推荐** | 精选包导入、POI 关键词候选、日出日落卡片、筛选排序 | 卡片正确显示今日日落与顺逆光提示 | 未开始 |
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
2. **影棚数据来源**：自建收藏夹（无合规负担），还是要公开目录（需要商家授权与维护流程）？

另外两个小尾巴：参考图导入还没在真机上点过（相册无素材）；debug APK 因高德 so 已到 ~71 MB，真要分发时按 abi 拆包。

默认建议：精选包留空骨架、用 POI 候选顶上；影棚先做「私有收藏 + 少量示例」，M2 再决定要不要公开。
