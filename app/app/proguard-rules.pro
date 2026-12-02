# ============================================================================
# Release (R8) keep 规则
# 默认规则来自 proguard-android-optimize.txt；本文件只补项目与第三方 SDK 的反射/JNI 边界。
# 验证方式：:app:assembleRelease 后看 build/outputs/mapping/release/{seeds,usage,mapping}.txt。
# ============================================================================

# ---- 通用：崩溃堆栈可读 + 泛型/注解保留（Gson / Room / Compose 需要） ----
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ---- 本项目：枚举常量名是 SharedPreferences 里的持久化 key，必须保留 ----
# SpotKind.fromName()/SpotSource.valueOf() 按名字字符串回读点位类型与来源；
# 一旦被重命名，已存点位会全部退化成 OTHER / MINE。
-keep class com.zerok.lighthub.core.model.SpotKind { *; }
-keep class com.zerok.lighthub.core.model.SpotSource { *; }

# Manifest 声明的组件（含 activity-alias 指向的 Activity / Application）
-keep class com.zerok.lighthub.LightHubActivity { *; }
-keep class com.zerok.lighthub.LightHubApp { *; }

# ---- JNI：native 方法名不能重命名 ----
-keepclasseswithmembernames class * {
    native <methods>;
}

# ============================================================================
# 高德 SDK 合包：3D 地图 + 定位 + 搜索（3dmap-location-search）
# 依据高德官方 FAQ「制作 Release 包后启动崩溃」：
# https://lbs.amap.com/faq/1000077887/1000077888/1060856466
# 这些类通过反射/资源名/JNI 加载，混淆后表现为黑屏、定位失败或初始化崩溃。
# ============================================================================
# 3D 地图（V5.0.0+）
-keep class com.amap.api.maps.** { *; }
-keep class com.amap.api.mapcore.** { *; }
-keep class com.amap.api.offlineservice.** { *; }
-keep class com.amap.api.trace.** { *; }
-keep class com.autonavi.** { *; }
# 定位
-keep class com.amap.api.location.** { *; }
-keep class com.amap.api.fence.** { *; }
-keep class com.autonavi.aps.amapapi.model.** { *; }
-keep class com.loc.** { *; }
# 搜索（PoiSearchV2 / 逆地理编码）
-keep class com.amap.api.services.** { *; }
# 合包 SDK 的内部实现（com.amap.api.col.3sl / 3dl …）不在官方 FAQ 的清单里，但被 R8 改名、删类后
# release 包右下角会冒出已关闭的缩放按钮（2026-12-02 一加 12 实测）。整包保留，按官方 SDK 原样运行。
-keep class com.amap.api.col.** { *; }

# ============================================================================
# Nordic Mesh 3.3.7 传递依赖：Gson 2.11.0 / Room 2.5.1
# - Mesh AAR 自带 proguard.txt，会全 keep no.nordicsemi.android.mesh.** 与 spongycastle；
# - Gson jar 自带 META-INF/proguard/gson.pro，Room AAR 自带 consumer rules；
# 二者由 AGP 自动合并，这里不重复声明，避免规则冲突。
# ============================================================================
