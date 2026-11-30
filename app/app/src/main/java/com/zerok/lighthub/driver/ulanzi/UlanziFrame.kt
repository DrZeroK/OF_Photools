package com.zerok.lighthub.driver.ulanzi

/**
 * 优篮子 Ulanzi（Creator 3.0.4）的蓝牙帧。
 *
 * 链路：GATT，Service `FFF0`，写 `FFF2`，通知 `FFF1`，20 字节包。
 * 帧：`FF opcode len payload... sum  AA`（sum = payload 逐字节求和 & 0xFF）。
 *
 * | opcode | 含义 | 载荷 |
 * | --- | --- | --- |
 * | A1 | 设置 | `00` 开 / `01` 关 / `02` 色温模式 / `03` 彩色模式 / 特效码 |
 * | A2 | 亮度 | `0..100` |
 * | A3 | 色温 | 大端 2 字节，K |
 * | A4 | 彩色 | hue 大端 2 字节 + 饱和度 |
 * | A5 | 绿品红 | `tint+10`（0..20） |
 */
object UlanziFrame {
    const val NAME_TOKEN = "ulanzi"

    const val SETTINGS = 0xA1
    const val BRIGHTNESS = 0xA2
    const val CCT = 0xA3
    const val HSI = 0xA4
    const val TINT = 0xA5

    const val MODE_CCT = 0x02
    const val MODE_HSI = 0x03
    const val POWER_ON = 0x00
    const val POWER_OFF = 0x01

    fun frame(opcode: Int, vararg payload: Int): ByteArray {
        val body = ByteArray(payload.size) { payload[it].toByte() }
        val sum = body.sumOf { it.toInt() and 0xFF } and 0xFF
        return byteArrayOf(0xFF.toByte(), opcode.toByte(), body.size.toByte()) +
            body + byteArrayOf(sum.toByte(), 0xAA.toByte())
    }

    /** 连上后先问一次状态：`FF A1 01 30 30 AA`。 */
    fun query(): ByteArray = frame(SETTINGS, 0x30)

    fun power(on: Boolean): ByteArray = frame(SETTINGS, if (on) POWER_ON else POWER_OFF)

    fun mode(mode: Int): ByteArray = frame(SETTINGS, mode)

    /** @param percent 0..100 */
    fun brightness(percent: Int): ByteArray = frame(BRIGHTNESS, percent.coerceIn(0, 100))

    fun cct(kelvin: Int): ByteArray {
        val k = kelvin.coerceIn(1000, 20000)
        return frame(CCT, k shr 8, k and 0xFF)
    }

    fun hsi(hue: Int, saturation: Int): ByteArray {
        val h = ((hue % 360) + 360) % 360
        return frame(HSI, h shr 8, h and 0xFF, saturation.coerceIn(0, 100))
    }

    /** @param tint −10..10 */
    fun tint(tint: Int): ByteArray = frame(TINT, (tint.coerceIn(-10, 10) + 10) and 0xFF)

    /** 状态回包（`FF B1 <总长 19> ...`），解析失败返回 null。 */
    fun parseStatus(data: ByteArray): UlanziStatus? {
        if (data.size < 19) return null
        if (data[0] != 0xFF.toByte() || data[1] != 0xB1.toByte()) return null
        if ((data[2].toInt() and 0xFF) != data.size) return null
        val power = data[11].toInt()
        if (power != 0 && power != 1) return null
        fun u(i: Int) = data[i].toInt() and 0xFF
        fun word(i: Int) = (u(i) shl 8) or u(i + 1)
        val kelvin = word(4)
        val hue = word(6)
        val sat = u(8)
        val rangeLow = word(12)
        val rangeHigh = word(14)
        return UlanziStatus(
            power = power == 1,
            brightness = u(3).takeIf { it <= 100 },
            kelvin = kelvin.takeIf { it in 1000..20000 },
            hue = hue.takeIf { it <= 360 }?.let { it % 360 },
            saturation = sat.takeIf { it <= 100 },
            effectCode = u(10),
            supportsTint = u(16) == 1,
            tint = if (u(16) == 1 && u(9) <= 20) u(9) - 10 else null,
            minKelvin = rangeLow.takeIf { rangeLow in 1000..20000 && rangeLow <= rangeHigh },
            maxKelvin = rangeHigh.takeIf { rangeHigh in 1000..20000 && rangeLow <= rangeHigh },
            brightnessMax = u(18).takeIf { it in 1..100 },
        )
    }
}

data class UlanziStatus(
    val power: Boolean,
    val brightness: Int?,
    val kelvin: Int?,
    val hue: Int?,
    val saturation: Int?,
    val effectCode: Int,
    val supportsTint: Boolean,
    val tint: Int?,
    val minKelvin: Int?,
    val maxKelvin: Int?,
    val brightnessMax: Int?,
) {
    /** 状态里的特效码 2/3 分别代表色温与彩色模式。 */
    val mode: Int? get() = when (effectCode) {
        UlanziFrame.MODE_CCT -> UlanziFrame.MODE_CCT
        UlanziFrame.MODE_HSI -> UlanziFrame.MODE_HSI
        in 4..46 -> 0x04
        else -> null
    }
}
