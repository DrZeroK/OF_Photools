package com.zerok.lighthub.driver.ltf

import com.zerok.lighthub.core.model.EffectType
import java.util.UUID

/**
 * 轻装时代 (uni.UNI6FB700B "LTF" module) direct-GATT protocol.
 *
 * GATT FFF0, write FFF3 (no response), notify FFF4. The lamp broadcasts a 10-byte state
 * frame periodically; the same frame (without header/checksum) is written to change
 * mode/kelvin/hue. Brightness from the CCT page uses the 6-byte LIGHT frame instead.
 */
object LtfFrame {
    val SERVICE_UUID: UUID = uuid(0xFFF0)
    val WRITE_UUID: UUID = uuid(0xFFF3)
    val NOTIFY_UUID: UUID = uuid(0xFFF4)

    val NAME_PREFIXES = listOf("LTF_MWRGB", "LYD_MWRGB")

    const val HEADER = 0xAA
    const val CMD_LIGHT = 1
    const val CMD_SPEED = 2
    const val CMD_FIXED_MODE = 3
    const val CMD_PALETTE = 4
    const val CMD_MIC = 7
    const val CMD_DEVICE_SWITCH = 8
    const val CMD_RGB_SWITCH = 9
    const val CMD_SET_PWM = 10
    const val CMD_OPEN = 11
    const val CMD_CLOSE = 12

    /** mode byte of the state frame: 0 = off, 1 = CCT page, 2 = HSI page, 3 = effects. */
    const val MODE_OFF = 0
    const val MODE_CCT = 1
    const val MODE_HSI = 2
    const val MODE_EFFECTS = 3

    /**
     * Effect → modsub value from the app's eff-picker: the 24-slot grid maps
     * [1,2,3,6,10,11,7,8,9,12,13,14,4,15,5,16,...,24] onto Flash…Wave2, so
     * Flash=1, Flash2=2, TV=3, Strobe1=12, Strobe2=13, Strobe3=14.
     */
    fun effectModsub(effect: EffectType): Int = when (effect) {
        EffectType.FLASH -> 1
        EffectType.FLASH_FAST -> 2
        EffectType.TV_SCREEN -> 3
        EffectType.STROBE_1 -> 12
        EffectType.STROBE_2 -> 13
        EffectType.STROBE_3 -> 14
        // 影器特效不会传给 LTF 驱动，兜底避免枚举扩展后 when 不穷举。
        else -> 1
    }

    fun effectFromModsub(modsub: Int): EffectType? =
        EffectType.LEGACY.firstOrNull { effectModsub(it) == modsub }

    data class Snapshot(
        val mode: Int,
        val modsub: Int,
        val brightness: Int,
        val kelvin: Int,
        val hue: Int,
        val saturation: Int,
        val flashmod: Int,
        val tnum: Int,
        val freq: Int,
    )

    /** sum = (0xAA + cmd + len + data…) & 0xFF */
    fun check(cmd: Int, vararg data: Int): Int {
        var sum = HEADER + cmd + data.size
        data.forEach { sum += it }
        return sum and 0xFF
    }

    /** @param area 0 = all, 1/2 = zones; [brightness] 0..100 */
    fun light(area: Int, brightness: Int): ByteArray {
        require(area in 0..2) { "area must be 0..2" }
        require(brightness in 0..100) { "brightness must be 0..100" }
        return bytes(HEADER, CMD_LIGHT, 2, area, brightness, check(CMD_LIGHT, area, brightness))
    }

    /** RGB channel switch, the HSI page uses this instead of the state frame. */
    fun rgbSwitch(area: Int, on: Int): ByteArray =
        bytes(HEADER, CMD_RGB_SWITCH, 2, area, on, check(CMD_RGB_SWITCH, area, on))

    fun deviceSwitch(area: Int, on: Int): ByteArray =
        bytes(HEADER, CMD_DEVICE_SWITCH, 2, area, on, check(CMD_DEVICE_SWITCH, area, on))

    fun palette(area: Int, r: Int, g: Int, b: Int): ByteArray =
        bytes(HEADER, CMD_PALETTE, 4, area, r, g, b, check(CMD_PALETTE, area, r, g, b))

    fun speed(area: Int, value: Int): ByteArray =
        bytes(HEADER, CMD_SPEED, 2, area, value, check(CMD_SPEED, area, value))

    fun mic(area: Int, value: Int): ByteArray =
        bytes(HEADER, CMD_MIC, 2, area, value, check(CMD_MIC, area, value))

    fun open(): ByteArray = bytes(HEADER, CMD_OPEN, 1, 0, check(CMD_OPEN, 0))

    fun close(): ByteArray = bytes(HEADER, CMD_CLOSE, 1, 0, check(CMD_CLOSE, 0))

    /** @param kelvin100 kelvin / 100 (25..99) */
    fun stateFrame(
        mode: Int,
        modsub: Int,
        brightness: Int,
        kelvin100: Int,
        hue: Int,
        saturation: Int,
        flashmod: Int,
        tnum: Int,
        freq: Int,
    ): ByteArray = bytes(
        mode, modsub, brightness, kelvin100, hue and 0xFF, (hue shr 8) and 0xFF,
        saturation, flashmod, tnum, freq,
    )

    fun stateFrame(snapshot: Snapshot, mode: Int = snapshot.mode): ByteArray = stateFrame(
        mode = mode,
        modsub = snapshot.modsub,
        brightness = snapshot.brightness,
        kelvin100 = snapshot.kelvin / 100,
        hue = snapshot.hue,
        saturation = snapshot.saturation,
        flashmod = snapshot.flashmod,
        tnum = snapshot.tnum,
        freq = snapshot.freq,
    )

    /**
     * 亮度控制帧。150W 灯接 60W 电源时，"开机 + P=0" 组合会触发电源保护重启：
     * 亮度归零改为下发关灯帧（mode=0），且帧内 P 字节始终 >= 1；
     * 亮度 > 0 时恢复开机模式（无有效模式则用色温页），P 字节也 >= 1。
     *
     * @param value 用户亮度 0..1000
     * @param activeMode 最近一次有效的开机模式
     */
    fun brightnessFrame(snapshot: Snapshot, value: Int, activeMode: Int): ByteArray {
        require(value in 0..1000) { "brightness must be 0..1000" }
        if (value <= 0) {
            return stateFrame(
                snapshot.copy(brightness = snapshot.brightness.coerceAtLeast(1)),
                mode = MODE_OFF,
            )
        }
        val percent = ((value + 5) / 10).coerceIn(1, 100)
        val mode = if (activeMode > 0) activeMode else MODE_CCT
        return stateFrame(snapshot.copy(brightness = percent), mode = mode)
    }

    fun parse(bytes: ByteArray): Snapshot? {
        if (bytes.size < 10) return null
        return Snapshot(
            mode = bytes[0].toInt() and 0xFF,
            modsub = bytes[1].toInt() and 0xFF,
            brightness = bytes[2].toInt() and 0xFF,
            kelvin = (bytes[3].toInt() and 0xFF) * 100,
            hue = (bytes[4].toInt() and 0xFF) or ((bytes[5].toInt() and 0xFF) shl 8),
            saturation = bytes[6].toInt() and 0xFF,
            flashmod = bytes[7].toInt() and 0xFF,
            tnum = bytes[8].toInt() and 0xFF,
            freq = bytes[9].toInt() and 0xFF,
        )
    }

    private fun uuid(short: Int): UUID =
        UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", short))

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
}
