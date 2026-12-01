package com.zerok.lighthub.driver.ltf

import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.LydAddress
import com.zerok.lighthub.driver.rust
import com.zerok.lighthub.driver.toProtocol
import com.zerok.lighthub.protocol.ffi.LydMode
import com.zerok.lighthub.protocol.ffi.LydState
import com.zerok.lighthub.protocol.ffi.lydEffectId
import com.zerok.lighthub.protocol.ffi.lydEncode
import com.zerok.lighthub.protocol.ffi.lydTemperature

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
 *
 * 编码在 Rust 协议核心（protocol/src/lyd.rs）。
 */
object LydFrame {
    const val MANUFACTURER_ID = 0xFFFF
    const val FRAME_SIZE = 23
    const val GROUPS = "ABCDEF"
    const val MIN_KELVIN = 2500
    const val MAX_KELVIN = 9900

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
    fun temperature(kelvin: Int): Int = lydTemperature(kelvin)

    /**
     * 竞品的 effectId 与本项目 [LtfFrame.effectModsub] 恰好一一对应
     * （Flash=1 / Flash2=2 / TV=3 / Strobe1..3=12..14），直接复用。
     */
    fun effectId(effect: EffectType): Int = lydEffectId(effect.toProtocol())

    fun encode(address: LydAddress, state: State): ByteArray = rust {
        lydEncode(
            address.channel,
            address.group.toString(),
            LydState(
                power = state.power,
                brightness = state.brightness,
                mode = LydMode.entries[state.mode.ordinal],
                kelvin = state.kelvin,
                hue = state.hue,
                saturation = state.saturation,
                effect = state.effect.toProtocol(),
            ),
        )
    }

    fun hex(frame: ByteArray): String = frame.joinToString("") { "%02x".format(it) }
}
