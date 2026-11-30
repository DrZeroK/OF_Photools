package com.zerok.lighthub.core.model

enum class Brand(val displayName: String) {
    GCSYNC("INKEE GCSync"),
    SJTY("BSC Link"),
    LTF("轻装时代 / LEDLYD"),
    GODOX("Godox"),
    NANLINK("Nanlink"),
    AMARAN("amaran"),
}

enum class Capability { BRIGHTNESS, CCT, GM, HSI, FAN, EFFECTS }

enum class FanMode { MANUAL, SMART, MAX, OFF, HIGH, MEDIUM, LOW, SILENT }

enum class PowerState { OFF, ON, UNKNOWN }

/** Which control page the lamp is in (LTF: the mode byte of its state frame). */
enum class LightMode { CCT, HSI, EFFECTS }

enum class EffectType(val label: String) {
    FLASH("A-1 Flash"),
    FLASH_FAST("A-2 Flash Fast"),
    TV_SCREEN("A-3 TV Screen"),
    STROBE_1("D-1 StrobeLight1"),
    STROBE_2("D-2 StrobeLight2"),
    STROBE_3("D-3 StrobeLight3"),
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
) {
    fun supports(capability: Capability) = capability in capabilities
}

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Connecting : ConnectionState
    data object Connected : ConnectionState
    data class Failed(val message: String) : ConnectionState
}
