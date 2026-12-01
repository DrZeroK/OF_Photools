package com.zerok.lighthub.driver.gcsync

import com.zerok.lighthub.driver.rust
import com.zerok.lighthub.protocol.ffi.BroadcastPacer

/**
 * 单向广播的帧节奏：保证每条命令都在空中待够，再让下一条把它顶掉。
 *
 * 影器只有一个广播集，换命令靠 `setAdvertisingData` 热更新，控制器按 100~131ms 的间隔
 * 重复播发当前数据。两条不同命令挨得太近（几毫秒）时，前一帧可能一次都没上过空口就被覆盖，
 * 灯自然收不到 —— 快捷操作里「开灯 → 亮度 → 色温」三帧连发，灯只执行了最后一条色温，
 * 亮度看着完全没反应，就是这个原因。
 *
 * 同一命令的连续帧（拖动亮度滑杆）不排队：后一帧本来就该覆盖前一帧，排队只会让拖动变卡。
 * 节奏规则在 Rust 协议核心里（protocol/src/pacer.rs）。
 */
internal class FramePacer(
    /** 一条帧需要占用的空口时长（毫秒）。 */
    airMillis: Long,
) {
    private val pacer = BroadcastPacer(airMillis)

    /**
     * 记录 [frame] 即将上空口，返回它在真正写进广播前还要等多久。
     *
     * @param nowMillis 单调时钟（[android.os.SystemClock.elapsedRealtime]），只用来算差值。
     */
    fun gapBefore(frame: ByteArray, nowMillis: Long): Long = rust { pacer.gapBefore(frame, nowMillis) }

    /** 停广播 / 重连后清空节奏，避免把上一轮的计时带过来。 */
    fun reset() = pacer.reset()

    companion object {
        /** cmd 在 16 字节负载里的下标：`7F 6D 3F 65 | seq | 06 | addr[3] | group | cmd | params[5]`。 */
        const val CMD_INDEX = 10
    }
}
