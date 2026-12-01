package com.zerok.lighthub.driver.gcsync

/**
 * 单向广播的帧节奏：保证每条命令都在空中待够，再让下一条把它顶掉。
 *
 * 影器只有一个广播集，换命令靠 `setAdvertisingData` 热更新，控制器按 100~131ms 的间隔
 * 重复播发当前数据。两条不同命令挨得太近（几毫秒）时，前一帧可能一次都没上过空口就被覆盖，
 * 灯自然收不到 —— 快捷操作里「开灯 → 亮度 → 色温」三帧连发，灯只执行了最后一条色温，
 * 亮度看着完全没反应，就是这个原因。
 *
 * 同一命令的连续帧（拖动亮度滑杆）不排队：后一帧本来就该覆盖前一帧，排队只会让拖动变卡。
 */
internal class FramePacer(
    /** 一条帧需要占用的空口时长（毫秒）。 */
    private val airMillis: Long,
) {
    private var lastCommand = -1
    private var lastSentAt: Long? = null

    /**
     * 记录 [frame] 即将上空口，返回它在真正写进广播前还要等多久。
     *
     * @param nowMillis 单调时钟（[android.os.SystemClock.elapsedRealtime]），只用来算差值。
     */
    fun gapBefore(frame: ByteArray, nowMillis: Long): Long {
        require(frame.size > CMD_INDEX) { "帧太短，取不到 cmd" }
        val command = frame[CMD_INDEX].toInt() and 0xFF
        val previousAt = lastSentAt
        val wait = if (previousAt == null || command == lastCommand) {
            0L
        } else {
            (airMillis - (nowMillis - previousAt)).coerceAtLeast(0L)
        }
        lastCommand = command
        // 排队等待的时间也算进「这一帧开始播发的时刻」，后面的帧接着往后排。
        lastSentAt = nowMillis + wait
        return wait
    }

    /** 停广播 / 重连后清空节奏，避免把上一轮的计时带过来。 */
    fun reset() {
        lastCommand = -1
        lastSentAt = null
    }

    companion object {
        /** cmd 在 16 字节负载里的下标：`7F 6D 3F 65 | seq | 06 | addr[3] | group | cmd | params[5]`。 */
        const val CMD_INDEX = 10
    }
}
