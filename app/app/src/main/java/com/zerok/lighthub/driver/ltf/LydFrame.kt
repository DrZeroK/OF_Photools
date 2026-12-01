package com.zerok.lighthub.driver.ltf

import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.LydAddress
import kotlin.math.roundToInt

/**
 * 轻装时代 / 利亚迪 LTF「MODE2 遥控广播」帧（iBeacon 形态）。
 *
 * 官方 App 把 MODE2 标为「遥控广播」：手机变成 iBeacon 发射端，灯按 CH 频道 + A..F 分组
 * 匹配广播。协议此前在项目文档 §1.1 里标为「尚未逆向」，本次依据竞品
 * 「片场灯光台」1.0.20 / 1.0.22 的 `assets/lyd.js`（`encode`）与 native
 * `lydBroadcast` / `validLydFrame`（正则 `0215faa5...`）交叉还原，两者字节布局完全一致。
 *
 * 23 字节厂商数据（Manufacturer ID `0xFFFF`）：
 * ```
 * 02 15 FA A5 00 00 11 11 AB CD 01 23 BE 89 | CH(4, BE) | major(2, BE) | minor(2, BE) | P(1)
 * ```
 * - 前 14 字节固定头；
 * - CH：频道 1..100，uint32 大端；
 * - major：低 3 位恒为分组下标（`A`=0 .. `F`=5），native 用 `(major & 7) >= 6` 校验；
 *   - CCT：`major = group`；
 *   - HSI：`major = 0x8000 + (S << 8) + group`；
 *   - FX ：`major = effectId * 8 + group`；
 * - minor：CCT = `(K/100)*512`，HSI = 色相 0..360，FX = 0；
 * - P：亮度 0..100，关灯（或黑场）时恒为 0。
 *
 * 与 GCSync 的关键区别：这是**全量状态帧**而不是命令帧，灯靠持续收到同一帧维持状态，
 * 所以驱动每次状态变化都要重编码整帧，且广播需持续占用（见 [LydBroadcastDriver]）。
 */
object LydFrame {
    const val MANUFACTURER_ID = 0xFFFF
    const val FRAME_SIZE = 23
    const val GROUPS = "ABCDEF"
    const val MIN_KELVIN = 2500
    const val MAX_KELVIN = 9900

    private val HEADER = byteArrayOf(
        0x02, 0x15, 0xFA.toByte(), 0xA5.toByte(), 0x00, 0x00, 0x11, 0x11,
        0xAB.toByte(), 0xCD.toByte(), 0x01, 0x23, 0xBE.toByte(), 0x89.toByte(),
    )

    enum class Mode { CCT, HSI, FX }

    /** 一次广播代表灯的完整目标状态，缺一不可。 */
    data class State(
        val power: Boolean = true,
        /** 0..100 */
        val brightness: Int = 100,
        val mode: Mode = Mode.CCT,
        val kelvin: Int = 5600,
        /** 0..360 */
        val hue: Int = 0,
        /** 0..100 */
        val saturation: Int = 100,
        val effect: EffectType = EffectType.FLASH,
    )

    /** 竞品 `temperature()`：按 100K 取整，钳到 2500..9900。 */
    fun temperature(kelvin: Int): Int =
        ((kelvin / 100.0).roundToInt() * 100).coerceIn(MIN_KELVIN, MAX_KELVIN)

    /**
     * 竞品的 effectId 与本项目 [LtfFrame.effectModsub] 恰好一一对应
     * （Flash=1 / Flash2=2 / TV=3 / Strobe1..3=12..14），直接复用。
     */
    fun effectId(effect: EffectType): Int = LtfFrame.effectModsub(effect)

    fun encode(address: LydAddress, state: State): ByteArray {
        val frame = ByteArray(FRAME_SIZE)
        HEADER.copyInto(frame)
        putU32(frame, 14, address.channel)

        val group = GROUPS.indexOf(address.group)
        require(group >= 0) { "分组必须是 A..F" }
        var major = group
        var minor = 0
        when (state.mode) {
            Mode.CCT -> minor = temperature(state.kelvin) / 100 * 512
            Mode.HSI -> {
                major += 0x8000 + (state.saturation.coerceIn(0, 100) shl 8)
                minor = state.hue.coerceIn(0, 360)
            }
            Mode.FX -> major += effectId(state.effect) * 8
        }
        putU16(frame, 18, major)
        putU16(frame, 20, minor)
        frame[22] = (if (state.power) state.brightness.coerceIn(0, 100) else 0).toByte()
        return frame
    }

    fun hex(frame: ByteArray): String = frame.joinToString("") { "%02x".format(it) }

    private fun putU16(b: ByteArray, offset: Int, value: Int) {
        b[offset] = (value ushr 8).toByte()
        b[offset + 1] = value.toByte()
    }

    private fun putU32(b: ByteArray, offset: Int, value: Int) {
        b[offset] = (value ushr 24).toByte()
        b[offset + 1] = (value ushr 16).toByte()
        b[offset + 2] = (value ushr 8).toByte()
        b[offset + 3] = value.toByte()
    }
}
