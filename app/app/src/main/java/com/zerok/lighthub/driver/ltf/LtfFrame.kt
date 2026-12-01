package com.zerok.lighthub.driver.ltf

import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.driver.rust
import com.zerok.lighthub.driver.toModel
import com.zerok.lighthub.driver.toProtocol
import com.zerok.lighthub.protocol.ffi.LtfSnapshot
import com.zerok.lighthub.protocol.ffi.ltfBrightnessFrame
import com.zerok.lighthub.protocol.ffi.ltfCheck
import com.zerok.lighthub.protocol.ffi.ltfClose
import com.zerok.lighthub.protocol.ffi.ltfDeviceSwitch
import com.zerok.lighthub.protocol.ffi.ltfEffectFromModsub
import com.zerok.lighthub.protocol.ffi.ltfEffectModsub
import com.zerok.lighthub.protocol.ffi.ltfLight
import com.zerok.lighthub.protocol.ffi.ltfMic
import com.zerok.lighthub.protocol.ffi.ltfOpen
import com.zerok.lighthub.protocol.ffi.ltfPalette
import com.zerok.lighthub.protocol.ffi.ltfParse
import com.zerok.lighthub.protocol.ffi.ltfRgbSwitch
import com.zerok.lighthub.protocol.ffi.ltfSpeed
import com.zerok.lighthub.protocol.ffi.ltfStateFrame
import java.util.UUID

/**
 * 轻装时代 (uni.UNI6FB700B "LTF" module) direct-GATT protocol.
 *
 * GATT FFF0, write FFF3 (no response), notify FFF4. The lamp broadcasts a 10-byte state
 * frame periodically; the same frame (without header/checksum) is written to change
 * mode/kelvin/hue. Brightness from the CCT page uses the 6-byte LIGHT frame instead.
 * Encoding lives in the Rust protocol core (protocol/src/ltf.rs).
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
    fun effectModsub(effect: EffectType): Int = ltfEffectModsub(effect.toProtocol())

    fun effectFromModsub(modsub: Int): EffectType? = ltfEffectFromModsub(modsub)?.toModel()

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
    fun check(cmd: Int, vararg data: Int): Int = ltfCheck(cmd, data.toList())

    /** @param area 0 = all, 1/2 = zones; [brightness] 0..100 */
    fun light(area: Int, brightness: Int): ByteArray = rust { ltfLight(area, brightness) }

    /** RGB channel switch, the HSI page uses this instead of the state frame. */
    fun rgbSwitch(area: Int, on: Int): ByteArray = ltfRgbSwitch(area, on)

    fun deviceSwitch(area: Int, on: Int): ByteArray = ltfDeviceSwitch(area, on)

    fun palette(area: Int, r: Int, g: Int, b: Int): ByteArray = ltfPalette(area, r, g, b)

    fun speed(area: Int, value: Int): ByteArray = ltfSpeed(area, value)

    fun mic(area: Int, value: Int): ByteArray = ltfMic(area, value)

    fun open(): ByteArray = ltfOpen()

    fun close(): ByteArray = ltfClose()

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
    ): ByteArray = ltfStateFrame(
        LtfSnapshot(mode, modsub, brightness, kelvin100 * 100, hue, saturation, flashmod, tnum, freq),
        mode,
    )

    fun stateFrame(snapshot: Snapshot, mode: Int = snapshot.mode): ByteArray = ltfStateFrame(snapshot.toFfi(), mode)

    /**
     * 亮度控制帧。150W 灯接 60W 电源时，"开机 + P=0" 组合会触发电源保护重启：
     * 亮度归零改为下发关灯帧（mode=0），且帧内 P 字节始终 >= 1；
     * 亮度 > 0 时恢复开机模式（无有效模式则用色温页），P 字节也 >= 1。
     *
     * @param value 用户亮度 0..1000
     * @param activeMode 最近一次有效的开机模式
     */
    fun brightnessFrame(snapshot: Snapshot, value: Int, activeMode: Int): ByteArray =
        rust { ltfBrightnessFrame(snapshot.toFfi(), value, activeMode) }

    fun parse(bytes: ByteArray): Snapshot? = ltfParse(bytes)?.let {
        Snapshot(it.mode, it.modsub, it.brightness, it.kelvin, it.hue, it.saturation, it.flashmod, it.tnum, it.freq)
    }

    private fun Snapshot.toFfi() = LtfSnapshot(mode, modsub, brightness, kelvin, hue, saturation, flashmod, tnum, freq)

    private fun uuid(short: Int): UUID =
        UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", short))
}
