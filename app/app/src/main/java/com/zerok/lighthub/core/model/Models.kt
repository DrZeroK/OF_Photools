package com.zerok.lighthub.core.model

enum class Brand(val displayName: String) {
    GCSYNC("INKEE GCSync"),
    SJTY("BSC Link"),
    LTF("轻装时代 / LEDLYD"),
    GODOX("Godox"),
    NANLINK("Nanlink"),
    AMARAN("amaran"),
    ULANZI("Ulanzi"),
    YONGNUO("Yongnuo"),
    LUMIN("Lumin"),
    JINBEI("Jinbei"),
    VILTROX("Viltrox"),
    ZHIYUN("Zhiyun"),
    ELFIN("智能精灵"),
}

enum class Capability { BRIGHTNESS, CCT, GM, HSI, FAN, EFFECTS }

enum class FanMode { MANUAL, SMART, MAX, OFF, HIGH, MEDIUM, LOW, SILENT }

enum class PowerState { OFF, ON, UNKNOWN }

/** Which control page the lamp is in (LTF: the mode byte of its state frame). */
enum class LightMode { CCT, HSI, EFFECTS }

enum class EffectType(
    val label: String,
    /** 影器 GCSync 的特效编号；null = 其它品牌的特效。 */
    val gcsyncIndex: Int? = null,
    /** 仅彩色灯（支持 HSI）可用，即官方 App 的第二组 21..24。 */
    val colorOnly: Boolean = false,
) {
    // 其它品牌（LTF / BSC）原有 6 个
    FLASH("A-1 Flash"),
    FLASH_FAST("A-2 Flash Fast"),
    TV_SCREEN("A-3 TV Screen"),
    STROBE_1("D-1 StrobeLight1"),
    STROBE_2("D-2 StrobeLight2"),
    STROBE_3("D-3 StrobeLight3"),

    // 影器白光组：官方 APK 图标 lighting_effects_01..12.png，帧 cmd A0 / index 1..12
    GC_M01("M1 常亮", 1),
    GC_M02("M2 火花 3", 2),
    GC_M03("M3 火花 2", 3),
    GC_M04("M4 火花 7", 4),
    GC_M05("M5 闪电 3", 5),
    GC_M06("M6 闪电 2", 6),
    GC_M07("M7 闪电 1", 7),
    GC_M08("M8 电视", 8),
    GC_M09("M9 坏灯泡", 9),
    GC_M10("M10 SOS", 10),
    GC_M11("M11 狗仔闪光", 11),
    GC_M12("M12 警报灯", 12),

    // 影器彩色组：官方 APK 图标 lighting_effects_21..24.png，帧 cmd B0 / index 21..24
    GC_M21("M21 HSI 循环", 21, colorOnly = true),
    GC_M22("M22 循环", 22, colorOnly = true),
    GC_M23("M23 警车", 23, colorOnly = true),
    GC_M24("M24 心跳", 24, colorOnly = true),
    ;

    companion object {
        /** 双色温 / 单色温灯只支持到 M12。 */
        val GCSYNC_WHITE: List<EffectType> = entries.filter { it.gcsyncIndex in 1..12 }
        val GCSYNC_COLOR: List<EffectType> = entries.filter { it.colorOnly }
        val LEGACY: List<EffectType> =
            listOf(FLASH, FLASH_FAST, TV_SCREEN, STROBE_1, STROBE_2, STROBE_3)
    }
}

/**
 * 按品牌与灯型给出可用特效：
 * - 影器双色温 / 单色温灯（无 HSI 能力）→ 只到 M12；
 * - 影器彩色灯（有 HSI 能力）→ M1..M12 + 第二组 M21..M24，共 16 个；
 * - 其它品牌 → 原有的 6 个。
 */
fun LightDevice.availableEffects(): List<EffectType> =
    if (brand == Brand.GCSYNC) {
        EffectType.GCSYNC_WHITE +
            if (supports(Capability.HSI)) EffectType.GCSYNC_COLOR else emptyList()
    } else {
        EffectType.LEGACY
    }

/**
 * 影器单个特效开放的可调参数，对应官方 App 的 FX 页：选中某个特效只露出它的几个旋钮。
 * - 白光组 M1..M12：亮度 + 色温
 * - 21 HSI 循环：亮度 + 饱和度 + 色相
 * - 22 循环：亮度 + 速度
 * - 23 警车：亮度 + 类型（8 种配色）
 * - 24 心跳：亮度 + 速度
 */
enum class FxParam { BRIGHTNESS, KELVIN, SPEED, HUE, SATURATION, POLICE_TYPE }

/** 警车特效的 8 种配色，下标即帧里的类型值。 */
val POLICE_TYPES: List<String> = listOf("R+B", "R", "B", "B+W", "B+Y", "Y", "R+W+B", "R+Y+B")

fun EffectType.fxParams(): List<FxParam> = when (gcsyncIndex) {
    in 1..12 -> listOf(FxParam.BRIGHTNESS, FxParam.KELVIN)
    21 -> listOf(FxParam.BRIGHTNESS, FxParam.SATURATION, FxParam.HUE)
    22, 24 -> listOf(FxParam.BRIGHTNESS, FxParam.SPEED)
    23 -> listOf(FxParam.BRIGHTNESS, FxParam.POLICE_TYPE)
    else -> listOf(FxParam.BRIGHTNESS, FxParam.SPEED)
}

/**
 * Unified light state. brightness is 0..1000, kelvin is the white point,
 * greenMagenta is 0..200 with 100 = neutral, hue 0..359, saturation 0..100.
 */
data class LightState(
    val power: PowerState = PowerState.UNKNOWN,
    val brightness: Int? = null,
    val kelvin: Int? = null,
    val greenMagenta: Int? = null,
    val hue: Int? = null,
    val saturation: Int? = null,
    val fanMode: FanMode? = null,
    val mode: LightMode? = null,
    val effect: EffectType? = null,
)

/**
 * 轻装时代 / 利亚迪 LTF「MODE2 遥控广播」地址：频道 CH 1..100 + 分组 A..F。
 *
 * 灯切到 MODE2 后靠这两个值匹配手机发出的 iBeacon 广播，同频道同组的灯一起响应，
 * 不需要扫描、配对或 GATT 连接。MODE1（蓝牙直连）设备此字段为 null。
 */
data class LydAddress(val channel: Int, val group: Char) {
    init {
        require(channel in 1..100) { "CH 必须是 1..100" }
        require(group in 'A'..'F') { "分组必须是 A..F" }
    }

    val label: String get() = "CH${channel.toString().padStart(2, '0')}-$group"
}

data class LightDevice(
    val id: String,
    val name: String,
    val brand: Brand,
    /** BLE MAC or brand specific address (GCSync address, mesh unicast as decimal). Empty = auto detect. */
    val address: String,
    /** SIG Mesh unicast or group address for mesh brands. */
    val meshAddress: Int? = null,
    val capabilities: Set<Capability>,
    val minKelvin: Int = 2700,
    val maxKelvin: Int = 8500,
    /** 非 null = 该设备走 LTF MODE2 广播遥控，而不是 GATT 直连。 */
    val lydAddress: LydAddress? = null,
    /**
     * MODE2 设备当前选中的灯型（[ProductOption.model]）。null = 老数据 / 未指定，
     * 由 `currentLydModel()` 回落为通用全功能型号。型号只影响 App 开放的控制项。
     */
    val model: String? = null,
) {
    fun supports(capability: Capability) = capability in capabilities

    /**
     * 是否能点进控制页。
     * 有 BLE 地址的设备走 GATT 直连；LTF MODE2 设备没有 BLE 地址（只有 CH / Gr），
     * 但走广播遥控，同样必须能进控制页。两者都没有的 GCSync 预设连不上，不给控制页。
     * 早期这里只判断 `address.isBlank()`，导致 MODE2 设备点卡片只触发 connect、
     * 永远进不了控制页（2026-12-01 真机验证发现并修复）。
     */
    val canOpenControl: Boolean
        get() = address.isNotBlank() || lydAddress != null

    /**
     * 灯是否会回传状态。
     *
     * 影器 GCSync 和 LTF MODE2 都是纯单向 BLE 广播：手机是外设、只管往空中发帧，
     * 灯不回任何 ACK、状态包或连接事件。也就是说「是否在线」在协议层就不存在，
     * 界面不能拿本地广播集的状态冒充灯的在线状态（灯断电了 App 也照样显示「已连接」）。
     * 这类设备的控制全靠乐观更新，连接图标 / 「已连接」文案一律不显示。
     *
     * 其余品牌走 GATT 直连（或 Mesh），链路断了能收到回调，才是有意义的在线状态。
     */
    val hasStateFeedback: Boolean
        get() = brand != Brand.GCSYNC && lydAddress == null
}

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Connecting : ConnectionState
    data object Connected : ConnectionState
    data class Failed(val message: String) : ConnectionState
}
