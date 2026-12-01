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
- `assets/mapstyle/normal/style.data` + `map_assets/` + `icons_assets/*.png` 是**高德 SDK
  自带资源包**（图标图集里是红绿灯、收费、出入口、天安门、各类 brand logo，非业务标注）。
  业务包内未检索到 `setCustomMapStyle` 调用，所以「简洁」不是靠自定义底图样式换来的。

## 结论先行

| 想学的点 | 对方的真实做法 | 对我们的价值 |
|---|---|---|
| 地图简洁 | 底图保持高德标准资源，只在个别页 `showMapText(false)` / `showBuildings(false)`；**主要靠业务层治理标注** | 我们 §4.10 已做得更彻底，方向对；缺的是下面这条 |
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
- 不隐藏或改动高德 logo / 审图号；不自行拼接未审图瓦片；坐标仍统一 GCJ-02（§8）。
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
```
