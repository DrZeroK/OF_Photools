# 参考实现：圆周旅迹 5.20.0（com.chaochaoshishi.slytherin）

APK：从一加 12（`d48f0eab`）用 adb 拉取设备上已安装的官方包（126 MB，v5.20.0 / versionCode
5200110，minSdk 21 / targetSdk 34，安装时间 2026-12-01 20:29），单 `base.apk`、无 split。
拆包：`apktool` 解资源 + `jadx` 反编译（29340 个 java，其中业务包 2876 个）。
2026-12-01 静态阅读 + 真机只读截图。**未修改对方 App、未抓包接口、未提取凭证。**

> 注意：`~/Downloads/jfgjx_155181.apk` 不是圆周旅迹，包名 `com.mediastorm.toolbox`
> （影视工具箱：场记板 / 色度键 / EVF / 补光灯），别拿它当参考。圆周旅迹包名见标题，
> 应用商店登记名为「圆周旅迹-智能旅行规划助手」，厂商超超世世科技（上海）有限公司。

## 定位与架构

- **主体是原生 Android**：140 个 Activity、2876 个业务类、`res/layout*` 下 388 个与
  map / marker / collection / poi 相关的布局、大量 ViewBinding/databinding。此前根据
  `libhermes.so` 判断「RN 为主体」是错的 —— RN（Hermes）只承担部分模块
  （`assets/rn/*.7z`，本机 7zz 是失效 shim，未解开；不影响下述结论，地图与合集都在原生层）。
- **地图是高德**：`lib/arm64-v8a/libAMapSDK_MAP_v11_2_101.so`、`APSService`、
  Manifest 里的 `com.amap.api.v2.apikey`。**该 key 明文不记录、不复用**，本项目继续用
  `app/local.properties` 的 `AMAP_KEY`。
- 导航外跳：strings.xml 列出 高德 / 百度 / 腾讯 / Apple / Google / 花瓣，即导航不自研。
- 其它：友盟、Sentry、各家推送、`com.xingin.*`（小红书基建，与「被小红书收购」一致）。
- **更正（2026-12-02）**：业务包确实调了 `setCustomMapStyle`。`il/i.java:191`
  `h(AMap, Context, styleId)` 构造 `CustomMapStyleOptions`，把
  `assets/mapstyle/normal/style.data`、`style_extra.data`（有纹理时再加 `textures.zip`）
  设为离线样式路径，再 `aMap.setCustomMapStyle(...)`；默认 styleId 来自远端配置
  `ok.c.S0`。APK 内 `style.data` 241KB、`style_extra.data` 39KB。所以「简洁」既来自
  业务层标注治理，也来自**离线自定义底图**。样式文件属对方资产，按合规不能复制，
  我们只能自己另做一套。
- `map_assets/` 与 `icons_assets/*.png` 才是高德 SDK 自带资源包（红绿灯、收费、出入口、
  天安门、brand logo 等）。
- 地图初始化（`RecommendTabV3Fragment`、`PlaceCollectionDetailActivity` 等一致）：
  `MapsInitializer.loadWorldVectorMap(true)`、`setZoomControlsEnabled(false)`、
  `setTiltGesturesEnabled(false)`、`setRotateGesturesEnabled(false)`、
  `setLogoBottomMargin(-40)`；最后一项是把高德 logo 往下推。
  我方对照：zoom/scale/compass 均关、tilt 与 rotate 均关（只保留平移缩放）；
  logo 于 2026-12-02 按产品要求对齐为 -40dp（接口单位 px，按 density 换算），
  该值会明显改变 logo 位置，是否满足高德品牌/审图要求需产品与合规确认。
- 定位交互（2026-12-02 已落地）：定位点改为纯圆点，不使用航向箭头；
  `MyLocationStyle` 用 `LOCATION_TYPE_SHOW` / `LOCATION_TYPE_FOLLOW`，不随设备朝向旋转；
  点击定位按当前视野反向切换：当前小范围→zoom 13 大范围，当前大范围→zoom 16 小范围，
  连续点击来回切；指南针 UI 移除。点击定位不再显示转圈；每次点击换 requestId 重新请求，
  定位成功后先退出 FOLLOW 再启动缩放动画，避免定位图层回调把相机拉回导致偶发缩放失效。
- 底部资料卡（2026-12-02 已落地）：影棚卡改成与外景卡同构的两态卡——头部名称/类型/距离、
  收藏/展开/关闭，展开后补规格/价格/地址，底部「详情」「导航」；不再整卡点击进详情。
  影棚右上角补齐与外景同款四按钮：影棚列表、筛选、地点合集、定位。
- 大头针（2026-12-02）：尾部由硬三角改为曲线收口 + 圆点封尖，整体更圆润。

## 1.1 RN 模块与接口面（2026-12-02 补充）

`assets/rn/*.7z` 是 7z 容器，系统 `bsdtar` 解不开；实际用 `py7zr` 解包、`hermes-dec`
反汇编（`hbctool` 不支持 v94）：

1. 三个包：`hammer-app`（main）、`rn-settings`、`slytherin-rn`（business，`business.android.jsbundle.hbc` 4.8 MB）。
2. 都是 Hermes 字节码；字符串可见 `react-navigation`、Reanimated、小红书 APM/基础设施，**没有地图页/MapPage 模块**，
   与“地图在原生层”的判断一致。
3. 业务 RN 覆盖的是：采集/打卡（`capture_item/*`、`poi/checkin/*`、`poi/bind_links`）、行程账本
   （`journey/ledger/expense|settlement|currency|statistics`）、合集（`collection/get_my_collection_list`、
   `collection/operate`、`collection/operate_collection_item`）、热榜（`hot_event/*`）、消息/通知、
   旅行订单（`travel_order/*`）、用户状态（`user/me/v2|v3`、`user/status/report`）、红点树（`red_dot/get_tree`）。
4. 合集运行时是**服务端**：列表、收录、条目操作都有独立 API；`journey_collection|favorite|albumId`
   的字符串组合说明合集/收藏/相册是同一套关系。响应结构与排序未抓包、未观测，按静态证据只确认接口存在。
5. 合规口径不变：只读静态字符串，不发起请求、不记录凭证；本项目仍保持纯本地。

## 结论先行

| 想学的点 | 对方的真实做法 | 对我们的价值 |
|---|---|---|
| 地图简洁 | 主地图用**离线自定义底图样式**（`mapstyle/normal/style.data` + `style_extra.data`），再叠加业务层标注治理；个别页另 `showBuildings(false)` | 标注治理我们已做得更彻底；底图样式仍是默认，缺一套自研样式（对方文件不可复制） |
| 标注简洁 | 标注分级 + zoom 阈值 + 碰撞避让 + 聚合 + 白描边文字 + emoji 图标 | **最值得抄**，见 §2 |
| 地点合集收录 | 「地点合集 / 收藏夹」实体 + 收录弹窗 + 自带备注图片的地点项 + 待规划池 | 正好补上 M3 的精选包，见 §3 |

---

## 1. 地图「简洁」：不是换底图，是治理标注

业务代码里检索到的底图开关只有这些（都在 `biz_tritri/TriTriRouteMapActivity.java`）：
`showMapText(false)`、`setMapType(...)`、`showBuildings(false)`；没有 `setCustomMapStyle`、
没有 `PoiFilter`、没有 `MAP_TYPE_NIGHT`。

对照 `docs/design-places-module.md` §4.10：我们已经做了
`MAP_TYPE_NORMAL/NIGHT` + `showMapText(false)` + `setRoadArrowEnable(false)` +
`PoiFilter` 避让框 + 关 3D 楼块/地形/等高线，还把 `TextureMapView` 换成 `MapView`、
前台 `setRenderFps(30)`。**底图精简这块我们不输，甚至更彻底。**

真正的差距在标注：`maprecommend/` 与 `tab2/map/page/collision/` 两个包，
`MapRecommendOverlay.java` 单文件 289 KB，专门负责「哪些点该显示、以什么形态显示、
重叠了怎么办」。所以**别再去找更简洁的底图样式，该做的是标注侧的分级与避让**。

## 2. 标注「简洁」：可迁移的核心

### 2.1 数据模型已经把分级写死了

`maprecommend/model/RecommendMarker.java` 的关键字段：

```
hideBubbleZoomLevel      // 缩放到哪级就隐藏气泡
littleBubbleZoomLevel     // 缩放到哪级切成小气泡
enableBubble              // 是否允许出气泡
bubbleContent / name / collectionDescription / tags
icon / backgroundColor
emojiItem : EmojiItem      // { color, emoji, key }
markerType / type / style / markerSource
recommendScore            // 排序权重
politicalInfoMarker       // 敏感地点过滤（合规）
```

`EmojiItem` + `androidx.emoji2.text.EmojiCompat` 说明**地点图标可以是 emoji**。
对应文案：`explore_custom_place_icon_desc = 可将地图上的地点展示替换成选择的表情符号`、
`explore_custom_place_icon = 自定义地点图标`、`explore_custom_place_name = 自定义地点名称`。

`RecommendMarker.b` 枚举：`POI / COLLECTION / JOURNEY / USER_COLLECTION`，
`BubbleMarkerCreateNew` 按类型 + `BIG_BUBBLE` 等档位分派不同 marker 形态。

### 2.2 布局实测尺寸（`res/layout-v22/`）

| 布局 | 结构 | 尺寸 / 文字 |
|---|---|---|
| `map_marker_poi_small.xml` | `RoundView` 圆底 + emoji `TextView` + `StrokeTextView` 名称 | 圆 **25dp**、12dp 字、名称 2 行省略 |
| `map_event_marker_unselected.xml` | 圆底 + 序号 + 名称 | 圆 **28dp**、名称宽 **70dp**、2 行省略 |
| `marker_bubble_tab_recommend_subject.xml` | 双层 ImageView（fill + stroke）+ `StrokeTextView` | 气泡 **108×60dp**、12dp 字、ellipsize end |
| `marker_collect_gallery_aggregated.xml` | 图 + 数量圆 + 名称 | 数量圆 **32dp**、16sp 数字、名称 1 行 |
| `poi_bottom_menu_collapse.xml` | 40dp more 按钮 + 「添加到行程」 | 折叠态，几乎不占屏 |
| `poi_bottom_menu_expand.xml` | 加入 / 收藏 / 打车 / 导航 / 打卡 / 移动 / 删除 | 展开态全操作网格 |

### 2.3 类与机制

- `CollectionMarkerView`：自绘 `FrameLayout`，2 个 ImageView + 16sp TextView + `RoundView`
  + `ShadowFrameLayout`，**不用 SDK 默认红图钉**。
- `MarkerNameView`：`StrokeTextView`，12sp、`gray_33`、**白色描边 2dp**、
  `sans-serif-medium`、超长省略 —— 保证任意底图配色下名称都可读。
- `CollectionClusterMarkerView`：内嵌一个 `CollectionMarkerView` + 数量 TextView
  （`Color.rgb(33,33,33)`），密集时聚合成带数字的圆点。
- `tab2/map/page/collision/`：`BubbleMarkerCreateNew` 等，**气泡碰撞避让**。
- `PoiHeartMarkerCreate`、`MapRecommendOverlay`：差量渲染、防重入（`AtomicLong`）。

### 2.4 抽成设计规则（我们可直接用）

1. **三级渲染**：未选中只画 25–28dp 圆点 / emoji → 选中或近 zoom 才出 108×60dp 名称气泡
   → 点气泡出折叠卡 → 展开才是完整操作网格。**不一点就全屏**，地图上下文不丢。
2. **名称一律白描边 + 单行/两行省略**，12sp，不随底图变色。
3. **按 zoom 定阈值**：`hideBubbleZoomLevel` / `littleBubbleZoomLevel` 两个数字就能把
   「街道级看名称、城市级只看点」表达清楚，比动态计算简单得多。
4. **碰撞避让 + 聚合**：密集时合并成带数量的圆点，而不是让气泡互相压。
5. **允许自定义图标**：给 `Spot` 加 `icon: String?`，存 emoji 或自绘图形 ID，
   摄影场景很自然（📷 / 🌅 / 🌊），也是「标注简洁」里最有辨识度的一笔。

### 2.5 气泡状态机与碰撞（2026-12-02 补充）

本轮从 `maprecommend/overlay/MapRecommendOverlay.java`、`tab2/map/page/collision/a.java`、
`b.java` 补齐了标注的运行时规则（不再是只看 model 字段）：

1. **气泡三态**：`HIDE / SMALL_BUBBLE / BIG_BUBBLE`。`zoom <= hideBubbleZoomLevel` → HIDE；
   `zoom > littleBubbleZoomLevel` 且 marker 类型为 `Recommend` → BIG；其余 SMALL。
   两个阈值是每个 marker 的字段（`RecommendMarker.java`），默认 0；但本轮全代码检索只在
   构造器/Parcel 里出现赋值，业务侧没有任何非零写入，5.20.0 里实际退化为
   `Recommend → BIG`、`Default → SMALL`、HIDE 不触发。因此我们**不引入 per-marker 阈值**，
   保留现有 zoom 三档。
2. **碰撞裁决**（`BubbleRank`，`collision/b.java`）：选中/highlight 恒为 BIG；
   `Recommend` 压 `Default`；两个 `Recommend` 相比 `recommendScore`（`s()`），
   高者保 BIG，低者在单次碰撞降 SMALL、深层碰撞转 HIDE；额外的 high-level 标志
   （`f26801o`）优先于普通点。选中 zIndex=10，未选 1。
3. **切换动画**：显示 0→1、300ms；小气泡以 0.3→1、300ms 出现；选中后小气泡放大到
   1.57、大气泡放大到 1.1，也都是 300ms 的 ScaleAnimation。
4. **聚合点击**：命中/展开半径 48dp（`a(1,48)`），在 48dp 方框内找最近的 cluster 中心，
   再按成员经纬度包围盒加边距展开；不是简单地把点击位置当中心。
5. **聚合本身**（`tm/e.java` + `tm/p.java` + `tm/e0.java`，`CollectionClusterCalculator`）：
   - `CollectionClusterConfig.thresholdPx = 14dp`（`h.a(1,14)`），`fitPaddingPx = 30dp`，
     `clusterBadgeTopRightExtraPx = 3dp`，进入动画 300ms；相机移动中默认不重聚
     （`liveReclusterDuringCameraMove=false`，节流 200ms），可见范围 padding 比例 0.25。
   - 投影是 Web Mercator 世界像素（`256 × 2^zoom`）；grid cell 大小 = threshold，只查 3×3 邻域；
   - 合并用 union-find，但合并前检查两个分量的**所有交叉对**距离都小于 threshold
     （直径约束），避免链式相邻形成巨簇；选中点单独成点，不参与聚合；
   - cluster key = 成员 id 排序后逗号拼接（不是空间网格 key）；中心 = 成员经纬度算术平均。

已落到元火摄影箱的改动（本轮行为变更）：`AMapEngine.syncGroups` 选中 zIndex 改为
10/1，并在选中对象变化时播 300ms 1→1.1 缩放；`MarkerLayout.clusterMarkers` 从“44 世界像素
种子贪心”换成与对方同构的 **14dp×density + 3×3 网格 + union-find + 直径约束**，
cluster id 改为 `cluster:` + 成员 id 排序拼接；聚合点点击改为按成员包围盒 +
**30dp padding** 适配相机（包围盒无效或相机调用失败时退回固定 +2 级）。验证：
`compileDebugKotlin` + 251 条 JVM 单测 0 失败（新增直径约束用例），真机重装后地图加载、
点选点位出卡正常；300ms 动画逐帧画面、密集聚合与 cluster 展开的视觉结果未抓到
（ColorOS 限制 `screenrecord`，当前点位也太稀疏，低 zoom 下才可能出 cluster）。

## 3. 地点合集收录

### 3.1 数据结构（原生层，可直接对照设计）

`data/collection/bean/CollectionItem.java`（合集里的一条地点）：

```
collectionId / itemId / poiId / poiName / address / location
category / poiType / distance / coverImages / poiUnavailable
note / noteImages / canEditNote          ← 每条地点自带备注与图片，且区分能否编辑
adderUserId / adderNickname / adderAvatar / addTime   ← 谁加的、何时
```

`tab2/placecollection/viewmodel/`：`PlaceCollectionDetailViewModel`(62 KB)、
`PlaceCollectionListViewModel`、`PlaceCollectionCollaboratorListViewModel`、
`PlaceCollectionMemberViewModel`。列表走 `PagingData<PlaceCollectionItem>`。

### 3.2 交互（strings.xml 的 `explore_*`）

```
explore_collection_title          = 地点合集
explore_explore_collection        = 合集
explore_add_to_collection        = 添加到收藏夹
explore_new_collection           = 新建收藏夹
explore_select_collection        = 选择合集
explore_copy_collection          = 复制收藏夹
explore_join_collection / subscribe_collection
explore_add_remark               = 添加备注
explore_new_place_note            = 新增地点备注/图片
explore_place_dot_count_format   = 地点 · %s
explore_collection_empty_title   = 空空如也，添加一个地点吧
explore_collection_status_private / public / visibility_partial
explore_creator_only_delete_place = 仅能删除自己添加的地点
```

`dialog_add_to_collection.xml`：136dp 固定头 + 50dp「新建收藏夹」按钮 +
108dp 底部操作区（加入 / 完成）—— **一次收录是底部弹窗勾选多个合集，不是逐条跳页**。
`tab2_place_collection_poi_item.xml`：60dp 缩略图 + 16sp 单行名称 + 圆角 18 的备注容器
（带编辑铅笔）。`tab2_join_collection_bar.xml`：110dp 渐变底栏 + 黑色胶囊按钮。

### 3.3 配套的两层，别忽略

- **待规划池**：`journey_delete_date_move_places_to_planning = 仅删除日期，所含地点移入待规划`、
  `journey_notify_add_poi_success_wait_plan = 已加入待规划`。解析/收录来的点先进「候选」，
  不直接塞进某一天 —— 和我们 §5.3 里「B 层只能叫候选，不能叫推荐」是同一个判断。
- **采集 / 足迹**：`capture_*`（拍照采集、AI 识别、分组、
  `capture_auto_collect_journey_cities = 这里会自动收录计划相关城市的采集`）、
  `base_business_checkin*` 与三级统计 `%1$s 国家·%2$s 城市·%3$s 地点`。
  官方博客说的「从攻略提取地点 → 地图上串联」在客户端落地就是这两套。

### 3.4 地点操作面板与打卡（RN bundle 反解，2026-12-02）

RN bundle 是 Hermes v94（`assets/rn/slytherin-rn.7z`），用 py7zr + hermes-dec 解出
8814 个函数和完整 i18n 表；以下为字节码级行为归纳，未复制对方源码。

- 操作项固定 8 个、按优先级排序：`moveToDay`（移动至）、`addTo`（添加至）、
  `navigate`（导航）、`taxi`（打车）、`favorite`（收藏/已收藏）、`checkIn`
  （打卡/再次打卡）、`cancelCheckIn`（取消打卡）、`delete`（删除）。
- 主行只展示前六项；`cancelCheckIn`、`delete` 被过滤进「更多操作」，按钮文案在
  「更多操作 / 收起操作」间切换，收起时横向 ScrollView 复位到 x=0。
- 显示条件：移动至看 `entryPolicy.showMoveTo`；添加至看 `showAddTo && canAddToJourney`；
  导航看 `showNavigate` 或 scene ∈ `poiExplore/magazineDetail/poiMapDetail`；
  打车看 `taxi`；收藏恒显示，星形图标按 `is_collected` 切实心/描边；
  打卡按 `canCheckIn`，已打卡显示「再次打卡」；删除看 `showDelete`。
- 预订是独立按钮（不在操作项里）：`hasBooking` 时显示「预订」+ 图标 + `bookingText`。
- 打卡编辑含时间、心情、文字感受、照片；时间不能晚于当前，非法时提示
  「打卡时间不能晚于当前时间」。
- 打卡请求体（RN `poiService`）：新建
  `{poi_id, timestamp, source, timezone, mood_code, feeling, photos,
  location:{latitude, longitude}}`，无定位时坐标补 `0.0/0.0`；
  编辑把 `poi_id/timestamp/source` 换成 `{checkin_id, check_in_time}` 并与公共字段合并。
  响应必须带 `detail` 或 `poi_checkin_detail` 且含 `checkin_id`，否则报
  「打卡结果不完整，请刷新后查看」。
- 取消打卡只传 `{poi_id}`，语义是**清空该地点的全部打卡记录**，不是删单条；
  单条详情用 `checkin_id` 查 `/poi/checkin/detail`；心情选项由
  `/poi/checkin/mood/list`（POST，无参数）下发，客户端不写死。
- 备注上限 200 字、图片 5 张（提示「备注最多 200 字，图片最多 5 张」）。
- 对照我们：SpotEditor 备注 300 字、参考图 9 张，比对方宽；入口是「布光/导航/编辑」
  三键，不照搬 8 项面板，但可复用「主行 + 更多」的收纳原则。

### 3.5 收录到合集弹窗（运行时，2026-12-02）

`AddToCollectionDialog` + `AddToCollectionViewModel`（Paging 3）：

- 合集列表用 cursor 分页加载，不是一次性拉全；条目来自 `PlaceCollectionItem`。
- 打开时先拉取该地点已属合集做预勾选；勾选/取消只改本地状态（`toggleSelectionLocal`）。
- 每个目标合集可以带**独立的备注和图片**：ViewModel 里有三张按 collectionId 键控的 map
  （备注、图片列表、其它字段），不是所有合集共用一份。
- 提交时不算全量，而是算差异：`removedIds`、`addedUserCreatedIds`、
  `removedUserCreatedIds`、`updatedNoteCount`、`needRefresh`，一次提交；
  任一合集失败会出现「部分合集未保存」提示，说明后端按合集逐条处理，不是原子事务。
- 新建收藏夹走同一弹窗，新增/删除的用户自建合集也进入差异集。

对照我们：我们的合集是「精选包 → 我的点位」单向复制，点只归属一个
`sourceCollectionId`，没有“一个点进多个合集、每个合集不同备注”的模型；
这是产品定位差异，不为了对齐而引入多对多与账号/服务端。

---

## 4. 落到元火摄影箱（M2 / M3）

按 `design-places-module.md` 的现有结构改，不引入导航库、不引入后端、不引入 RN。

| 改动 | 具体做法 | 对应章节 |
|---|---|---|
| 新增 `PlaceCollection` | `id / name / cover / city / description / visibility(先只 PRIVATE) / places:List<Spot> / source / updatedAt`；**合集与「我的点位」是两张表** | §3 数据模型、M3 精选包 |
| 收录动作 | 把合集里的点**复制**成 `source=MINE` 的 `Spot`（不是引用），保留 `sourceCollectionId` 溯源；按 `(lat,lng)` 容差去重；`bestTime / facing / tags / photos` 一并带过来，收录后允许改备注和参考图 | §5.3 A/B 层 |
| `Spot` 加 `icon` | `icon: String?`，emoji 或自绘图形；未选中只画 25dp 圆点，选中才出名称气泡（12sp 白描边、2 行省略） | §2.4 |
| 标注分级 | 抽 `MapMarkerStyle { DOT, NAME_BUBBLE, CLUSTER }` + 两个 zoom 阈值常量，由 `MapEngine.setMarkers()` 统一驱动；碰撞避让与聚合放在 `AMapEngine` 内部 | §4.3 MapEngine、§11 风险表 |
| 底部卡两态 | 现有 130dp 浮动卡再加折叠态（只留「布光 / 导航 / 编辑」），不要一点就进全屏 | §5.1、§6.3 |
| 待规划 | 合集里未收录的点先入待规划池，用户勾选后再落 `visitedAt` / 日程 | §5.3 |
| 统计语义 | 三级统计换成摄影语义：区域 / 城市 / 机位；「一键打卡所有」改成「批量标记已拍」，复用 `Spot.visitedAt` / `Studio.visits` | §3.3 |

**明确不做**：账号体系、多人协作 / 订阅 / 公开权限 / 云同步（§8 红线：只存本机、不上传）、
AI 拍照采集、把 UI 换成 WebView 或 RN。对方这些能力依赖账号与服务端，我们是纯本地单机 App，
抄过来只会把 §8 的合规边界打破。

## 5. 合规边界（本次调研的口径）

- 只做本地静态阅读与交互参考；**不复制**对方 Java/Kotlin 代码、layout XML、drawable、
  emoji 资源、字体、logo、地图样式文件。`icons_assets/*.png` 是高德 SDK 自有资源，有版权。
- Manifest 中存在高德 key 明文，**不记录、不复用、不写入任何文档或代码**；本项目继续用
  自己的 `AMAP_KEY`（`app/local.properties`，仓库只留空占位）。
- 高德 logo 按产品要求 -40dp 下移（2026-12-02 变更，品牌/审图合规需确认）；
  不自行拼接未审图瓦片；坐标仍统一 GCJ-02（§8）。
- RN bundle 未解开且属对方私有实现，不强行破；jadx 有 433 个类报错，个别 API 统计可能
  不全，故文中用「未检索到」而非「没有」。
- 真机截图为只读：启动引导页、自动发现页、以及我们自己的地点页；**没进入圆周旅迹地图主视图**，
  所以视觉结论一律以布局 XML 和模型字段为准，不靠截图臆测。

## 6. 证据索引（临时目录，非交付物）

```
/tmp/pitravel_re/base.apk              官方包（adb pull，一加 12）
/tmp/pitravel_re/decoded/               apktool 资源与 AndroidManifest.xml
/tmp/pitravel_re/jadx/sources/           jadx 反编译源码
/tmp/pitravel_re/decoded/res/values/strings.xml   中文功能文案（3039 条）
/tmp/pitravel_re/decoded/res/layout-v22/ 标注与合集布局
/tmp/pitravel_re/screen_*.png           真机只读截图
/tmp/pitravel_re/rn_arc/*.7z            RN 资产包（Hermes v94）
/tmp/pitravel_re/rn_unpacked/           py7zr 解包 + hermes-dec 产物
  business.android.jsbundle.hbc         4.8MB Hermes 字节码
  business.disasm                       29MB 反汇编（含字符串注释）
  hbc_parse.txt                         头信息/字符串/函数表
```

复现：`uv venv .py7z && uv pip install py7zr hermes-dec`，用 `py7zr` 解出
`output_android_hbc/*.hbc`，再跑 `hbc-disassembler business.android.jsbundle.hbc business.disasm`。
hbctool 不支持 v94，别用；hermes-dec 支持。

## 未决问题（2026-12-02）

- RN 合集接口的响应结构、分页与排序未抓包（合规上不做请求观测），只能按静态接口面确认。
- 对方离线样式文件不能复制；若要做同类简洁底图，需要我们在高德控制台自建样式并导出。
- 真机未在线，标注聚合/气泡动画的视觉验收与地图帧时间对比仍待补。
