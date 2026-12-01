package com.zerok.lighthub.driver.gcsync

import com.zerok.lighthub.driver.rust
import com.zerok.lighthub.protocol.ffi.gcsyncAddressFromHex
import com.zerok.lighthub.protocol.ffi.gcsyncAddressToHex
import com.zerok.lighthub.protocol.ffi.gcsyncBind
import com.zerok.lighthub.protocol.ffi.gcsyncBrightness
import com.zerok.lighthub.protocol.ffi.gcsyncBuild
import com.zerok.lighthub.protocol.ffi.gcsyncCct
import com.zerok.lighthub.protocol.ffi.gcsyncCctStep
import com.zerok.lighthub.protocol.ffi.gcsyncFan
import com.zerok.lighthub.protocol.ffi.gcsyncFx
import com.zerok.lighthub.protocol.ffi.gcsyncFxColor
import com.zerok.lighthub.protocol.ffi.gcsyncHsi
import com.zerok.lighthub.protocol.ffi.gcsyncOff
import com.zerok.lighthub.protocol.ffi.gcsyncOn
import com.zerok.lighthub.protocol.ffi.gcsyncTurbo
import com.zerok.lighthub.protocol.ffi.gcsyncUnbind

/**
 * GCSync (INKEE GC 系列) 广播负载，作为 Manufacturer Data（company id 0x004E）下发。
 *
 * 16 字节，2026-11-30 通过 GC30 真机 + 官方 App 3.x 的 btsnoop HCI 日志逐帧核对：
 *
 * ```
 * 7F 6D 3F 65 | seq | 06 | addr[3] | group | cmd | params[5]
 * ```
 *
 * - `7F 6D 3F 65`：固定头（旧版 2.x 为 `FE DA 7E CA` + 24 字节帧，本版整体改版）
 * - `seq`：每条命令自增，重启后从 1 开始
 * - `06`：协议版本
 * - `addr[3]`：绑定阶段由手机分配给灯的 3 字节地址，官方 App 实测为 `49 70 01`
 * - `group`：`01` 总控（全部灯），`02` 单灯默认组；绑定帧用 `FE` 表示不限组
 * - `cmd`：命令字
 * - `params`：`00 | mode | v1 | v2 | v3`，mode 为 01 白光/HSI、03 特效、04 未知
 *
 * 广播上限 31 字节：3 字节 Flags + 1 字节长度 + 1 字节类型 + 2 字节厂商 ID + 16 字节负载 = 23，
 * 仍在 legacy 上限内，因此不能附带设备名或 TxPower。
 *
 * 编码在 Rust 协议核心（protocol/src/gcsync.rs）。
 */
object GcsyncFrame {
    const val MANUFACTURER_ID = 0x004E
    val PREFIX = byteArrayOf(0x7F, 0x6D, 0x3F, 0x65)
    const val VERSION = 0x06
    const val FRAME_SIZE = 16

    /** 绑定帧的目标地址：全网广播。 */
    val BROADCAST_ADDRESS = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
    const val GROUP_ANY = 0xFE
    const val GROUP_MASTER = 0x01
    const val GROUP_DEFAULT = 0x02

    /** params[1] 的设备模式。 */
    const val MODE_WHITE = 0x01
    const val MODE_FX = 0x03
    /** 彩色组特效里 HSI 类（21/22）用的 mode；警车/心跳（23/24）仍用 MODE_FX。 */
    const val MODE_FX_HSI = 0x04

    const val CMD_BIND = 0x10
    const val CMD_UNBIND = 0x11
    /**
     * 开关命令字，2026-12-01 用一加 12 做受控空口抓包纠正：
     * 官方原厂 App `com.inkee.gcsync` 与片场灯光台 1.0.22 一致 —— **开 = 41、关 = 42**。
     *
     * 早期写成了 41=关 / 42=开，依据是 `marks.txt` 的人工标注；该标注把两次点击记反了，
     * 当时只对齐了「帧 ↔ 时刻」，没有核对 UI 上开关的实际状态。
     */
    const val CMD_ON = 0x41
    const val CMD_OFF = 0x42
    const val CMD_BRIGHTNESS = 0x43
    const val CMD_CCT = 0x46
    const val CMD_HSI = 0x4A
    const val CMD_FX = 0xA0
    /** 彩色组特效（21..24）。此前文档里记为「B0 未解释」，2026-12-01 真机抓包确认。 */
    const val CMD_FX_COLOR = 0xB0
    const val CMD_TURBO = 0xA1
    const val CMD_FAN = 0xA2

    /** 风扇档位（cmd 0xA2 的 params[2]）。抓包实测：自动 → 05，手动 → 06。 */
    const val FAN_AUTO = 0x05
    const val FAN_MANUAL = 0x06

    const val MIN_KELVIN = 2700
    const val MAX_KELVIN = 6500
    const val KELVIN_STEP = 38

    /** 组装 16 字节负载。[address] 必须是 3 字节，[params] 必须是 5 字节。 */
    fun build(
        seq: Int,
        address: ByteArray,
        group: Int,
        cmd: Int,
        params: ByteArray = ByteArray(5),
    ): ByteArray = rust { gcsyncBuild(seq, address, group, cmd, params) }

    /** 绑定：把 [address] + [group] 写给处于配对窗口（通电 10 秒内）的灯。 */
    fun bind(seq: Int, address: ByteArray, group: Int) = rust { gcsyncBind(seq, address, group) }

    /** 解绑：cmd 0x11，参数与绑定对称，真机抓包确认（`... FE 11 49 70 01 02 00`）。 */
    fun unbind(seq: Int, address: ByteArray, group: Int) = rust { gcsyncUnbind(seq, address, group) }

    fun on(seq: Int, address: ByteArray, group: Int) = rust { gcsyncOn(seq, address, group) }

    fun off(seq: Int, address: ByteArray, group: Int) = rust { gcsyncOff(seq, address, group) }

    /** @param value 亮度百分比 0..100（官方 App 直接下发该值）。 */
    fun brightness(seq: Int, address: ByteArray, group: Int, value: Int) =
        rust { gcsyncBrightness(seq, address, group, value) }

    /** 色温 → 0..100 的档位（2700K → 0、6500K → 0x64）。特效帧里的「色温」参数共用这套映射。 */
    fun cctStep(kelvin: Int): Int = gcsyncCctStep(kelvin)

    /** @param kelvin 2700..6500K，映射为 0..100 的档位（6500K → 0x64）。 */
    fun cct(seq: Int, address: ByteArray, group: Int, kelvin: Int): ByteArray =
        rust { gcsyncCct(seq, address, group, kelvin) }

    /**
     * @param hue 0..360（实测 3° → `00 01 03`），sat / intensity 0..100。
     * 色相高字节放 params[0]：`4A hue>>8 01 hue&FF S I`（LightLink 6.0.1 `sendHsiOfficial`，256°+ 待真机抓包复核）。
     */
    fun hsi(seq: Int, address: ByteArray, group: Int, hue: Int, sat: Int, intensity: Int = 0): ByteArray =
        rust { gcsyncHsi(seq, address, group, hue, sat, intensity) }

    /**
     * 白光组特效（官方图标 01..12，双色温 / 单色温灯只支持这一组）。
     *
     * 官方 App 的 FX 网格按屏幕宽度排 5 或 6 列，但顺序固定：
     * `01..12` 是白光组，`21..24` 是彩色组（见 [fxColor]）。
     * 抓包实测：9 号 → `A0 00 03 09 63 64`，10 号 → `A0 00 03 0A 63 64`。
     *
     * @param index 1..12
     */
    fun fx(seq: Int, address: ByteArray, group: Int, index: Int, brightness: Int = 100, speed: Int = 100): ByteArray =
        rust { gcsyncFx(seq, address, group, index, brightness, speed) }

    /**
     * 彩色组特效（官方图标 21..24，只有彩色灯支持）。
     *
     * 2026-12-01 一加 12 + 官方 App 空口抓包：点 21 HSI 发 `B0 00 04 15 00 64`、
     * 点 23 警车发 `B0 00 03 17 0A 00`；`params[2]` = 官方编号（0x15=21、0x17=23），
     * 每次动作 seq 只递增 1，说明彩色组**不发 A0**，是独立的 B0 帧。
     * 21/22（HSI 类）用 mode 04，23/24 用 mode 03。
     *
     * @param index 21..24
     */
    fun fxColor(seq: Int, address: ByteArray, group: Int, index: Int, brightness: Int = 100, speed: Int = 100): ByteArray =
        rust { gcsyncFxColor(seq, address, group, index, brightness, speed) }

    fun turbo(seq: Int, address: ByteArray, group: Int) = rust { gcsyncTurbo(seq, address, group) }

    /**
     * 风扇。GC30 的风扇面板只有「自动 / 手动」两档，对应 params[2] = 05 / 06：
     * - 自动：`A2 00 01 05 00 00`
     * - 手动：`A2 00 01 06 00 00`
     */
    fun fan(seq: Int, address: ByteArray, group: Int, level: Int) = rust { gcsyncFan(seq, address, group, level) }

    /** 解析 `1A2B3C` / `1A:2B:3C` 为 3 字节地址。 */
    fun addressFromHex(text: String): ByteArray = rust { gcsyncAddressFromHex(text) }

    fun addressToHex(address: ByteArray): String = gcsyncAddressToHex(address)
}
