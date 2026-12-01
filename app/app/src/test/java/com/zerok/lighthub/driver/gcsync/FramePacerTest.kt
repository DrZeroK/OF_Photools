package com.zerok.lighthub.driver.gcsync

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「快捷操作改了亮度但灯没反应」的回归用例。
 *
 * 影器只有一个广播集，换命令靠 `setAdvertisingData` 热更新；两条不同命令挨得太近时，
 * 前一帧还没上空口就被顶掉。这里用假时钟锁住节奏：不同命令之间要等够空口时间，
 * 同一命令（拖动亮度）则必须直通。
 */
class FramePacerTest {
    private val addr = GcsyncFrame.addressFromHex("49:70:01")
    private val group = GcsyncFrame.GROUP_DEFAULT

    private fun on() = GcsyncFrame.on(1, addr, group)
    private fun brightness() = GcsyncFrame.brightness(2, addr, group, 50)
    private fun cct() = GcsyncFrame.cct(3, addr, group, 5600)

    @Test
    fun firstFrameNeverWaits() {
        assertEquals(0L, FramePacer(600).gapBefore(on(), 0L))
    }

    @Test
    fun sameCommandPassesThrough() {
        val pacer = FramePacer(600)
        assertEquals(0L, pacer.gapBefore(brightness(), 0L))
        // 拖动亮度：后一帧本来就该顶掉前一帧，排队只会让滑杆变卡
        assertEquals(0L, pacer.gapBefore(brightness(), 5L))
    }

    @Test
    fun differentCommandWaitsForAirTime() {
        val pacer = FramePacer(600)
        pacer.gapBefore(on(), 0L)
        // 开灯帧刚写进广播 5ms，亮度帧必须等它播够 600ms
        assertEquals(595L, pacer.gapBefore(brightness(), 5L))
    }

    @Test
    fun waitCountsFromTheActualSendTime() {
        val pacer = FramePacer(600)
        pacer.gapBefore(on(), 0L)
        assertEquals(595L, pacer.gapBefore(brightness(), 5L)) // 实际在 600ms 才发出去
        assertEquals(595L, pacer.gapBefore(cct(), 605L))      // 从 600ms 起算，而不是 5ms
    }

    @Test
    fun noWaitWhenAirTimeAlreadyPassed() {
        val pacer = FramePacer(600)
        pacer.gapBefore(on(), 0L)
        assertEquals(0L, pacer.gapBefore(cct(), 1_200L))
    }

    @Test
    fun resetForgetsTheLastFrame() {
        val pacer = FramePacer(600)
        pacer.gapBefore(on(), 0L)
        // 广播停掉后上一帧已经不在空中，下一帧不该再等
        pacer.reset()
        assertEquals(0L, pacer.gapBefore(brightness(), 1L))
    }

    @Test
    fun draggingWhileQueuedKeepsTheQueuedSlot() {
        val pacer = FramePacer(600)
        pacer.gapBefore(on(), 0L)
        assertEquals(595L, pacer.gapBefore(brightness(), 5L)) // 排在 600ms
        // 亮度帧还在排队时又拖了一下：同一命令也得等到 600ms，否则开灯帧还没播够就被顶掉
        assertEquals(590L, pacer.gapBefore(brightness(), 10L))
        // 下一条不同命令从亮度帧的实际发出时刻（600ms）起算
        assertEquals(1_180L, pacer.gapBefore(cct(), 20L))
    }

    @Test
    fun commandIndexMatchesFrameLayout() {
        // 7F 6D 3F 65 | seq | 06 | addr[3] | group | cmd | params[5]
        assertEquals(GcsyncFrame.CMD_ON.toByte(), on()[FramePacer.CMD_INDEX])
        assertEquals(GcsyncFrame.CMD_BRIGHTNESS.toByte(), brightness()[FramePacer.CMD_INDEX])
        assertEquals(GcsyncFrame.CMD_CCT.toByte(), cct()[FramePacer.CMD_INDEX])
    }
}
