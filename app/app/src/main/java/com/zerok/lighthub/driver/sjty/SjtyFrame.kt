package com.zerok.lighthub.driver.sjty

import com.zerok.lighthub.driver.rust
import com.zerok.lighthub.protocol.ffi.sjtyBrightness
import com.zerok.lighthub.protocol.ffi.sjtyBuild
import com.zerok.lighthub.protocol.ffi.sjtyCct
import com.zerok.lighthub.protocol.ffi.sjtyGreenMagenta
import com.zerok.lighthub.protocol.ffi.sjtyPower
import com.zerok.lighthub.protocol.ffi.sjtyQuery
import java.util.UUID

/**
 * LEDLYD / BSC Link GATT frame: CC cmd + 8 param bytes (zero padded) + FF. No CRC.
 * Reconstructed from com.sjty.bs_lamp1.ble.SjtyBleDevice / SendData.
 * Encoding lives in the Rust protocol core (protocol/src/sjty.rs).
 */
object SjtyFrame {
    val SERVICE_UUID: UUID = uuid(0xFFF0)
    val NOTIFY_UUID: UUID = uuid(0xFFF1)
    val WRITE_UUID: UUID = uuid(0xFFF2)

    /** LEDLYD scans by name (SjtyBleDevice.BLE_NAME_WARM_COOL), not by service UUID. */
    val NAME_TOKENS = listOf("BF", "BSC")

    const val HEADER = 0xCC
    const val TAIL = 0xFF

    const val CMD_POWER = 0xF1
    const val CMD_FAN = 0xF2
    const val CMD_BRIGHTNESS = 0xF3
    const val CMD_CCT = 0xF4
    const val CMD_GM = 0xF5
    const val CMD_RGB = 0xF6
    const val CMD_FX1 = 0xF7
    const val CMD_FX2 = 0xF8
    const val CMD_SPEED = 0xF9
    const val CMD_HSL = 0xFA
    const val CMD_YW = 0xFB
    const val CMD_RHYTHM = 0xFC
    const val CMD_QUERY = 0xFD
    const val CMD_PAGE = 0xFE

    fun build(cmd: Int, vararg params: Int): ByteArray = rust { sjtyBuild(cmd, params.toList()) }

    fun power(on: Boolean) = sjtyPower(on)

    /** @param value 0..100 */
    fun brightness(value: Int) = sjtyBrightness(value)

    /** @param progress 0..100, mapped to the lamp's 0..1 range */
    fun cct(progress: Int) = sjtyCct(progress)

    /** @param value 0..100 → sent as value + 50 */
    fun greenMagenta(value: Int) = sjtyGreenMagenta(value)

    fun query() = sjtyQuery()

    private fun uuid(short: Int): UUID =
        UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", short))
}
