package com.zerok.lighthub.driver.sidus

import com.zerok.lighthub.driver.rust
import com.zerok.lighthub.protocol.ffi.BitField
import com.zerok.lighthub.protocol.ffi.sidusBrightness
import com.zerok.lighthub.protocol.ffi.sidusCct
import com.zerok.lighthub.protocol.ffi.sidusCommandType
import com.zerok.lighthub.protocol.ffi.sidusEffectOff
import com.zerok.lighthub.protocol.ffi.sidusFanQuery
import com.zerok.lighthub.protocol.ffi.sidusFanSpeed
import com.zerok.lighthub.protocol.ffi.sidusGetPower
import com.zerok.lighthub.protocol.ffi.sidusHsi
import com.zerok.lighthub.protocol.ffi.sidusOnOff
import com.zerok.lighthub.protocol.ffi.sidusOperaType
import com.zerok.lighthub.protocol.ffi.sidusPack
import com.zerok.lighthub.protocol.ffi.sidusQuery
import com.zerok.lighthub.protocol.ffi.sidusSleep
import com.zerok.lighthub.protocol.ffi.sidusStandby

/**
 * Sidus Mesh (amaran) vendor payload for opcode 0x26. Always 10 bytes:
 * byte0 = sum(byte1..9) & 0xFF, byte9 bits0-6 = commandType, bit7 = operaType (1 write / 0 read).
 * Bit offset p lives in byte p/8 at bit p%8. Port of com.sidus.link.libmesh.protocol.*Protocol.
 * Packing lives in the Rust protocol core (protocol/src/sidus.rs).
 */
object SidusPayload {
    const val OPCODE = 0x26
    const val FIRMWARE_OPCODE = 0x33

    const val CMD_GET_VER = 0
    const val CMD_HSI = 1
    const val CMD_CCT = 2
    const val CMD_GEL = 3
    const val CMD_RGBW = 4
    const val CMD_XY = 5
    const val CMD_SYSTEM_EFFECT = 7
    const val CMD_FAN_SPEED = 9
    const val CMD_GET_POWER = 10
    const val CMD_SLEEP = 12
    const val CMD_GET_MENU = 14
    const val CMD_BRIGHTNESS = 15
    const val CMD_FACTORY_RESET = 27
    const val CMD_LIGHT_EFFECT_III = 33
    const val CMD_SYSTEM_EFFECT_II = 34
    const val CMD_STAND_BY = 55
    const val CMD_CHECK_FAST_PROVISIONING = 127

    const val EFFECT_OFF = 15

    /** Packs `(value, width)` fields LSB-first into 80 bits; byte 0 becomes the checksum. */
    fun pack(fields: List<Pair<Int, Int>>): ByteArray = rust { sidusPack(fields.map { (v, w) -> BitField(v, w) }) }

    fun onOff(on: Boolean) = rust { sidusOnOff(on) }

    fun brightness(intensity: Int, valueMode: Int = 0) = rust { sidusBrightness(intensity, valueMode) }

    fun cct(intensity: Int, kelvin: Int, gm: Int = 100, gmFlag: Int = 0, sleepMode: Int = 1): ByteArray =
        rust { sidusCct(intensity, kelvin, gm, gmFlag, sleepMode) }

    fun hsi(intensity: Int, hue: Int, saturation: Int, kelvin: Int = 5600, gm: Int = 0, gmFlag: Int = 0, sleepMode: Int = 1): ByteArray =
        rust { sidusHsi(intensity, hue, saturation, kelvin, gm, gmFlag, sleepMode) }

    fun fanSpeed(mode: Int, fixtureSpeed: Int = 0) = rust { sidusFanSpeed(mode, fixtureSpeed) }

    fun fanQuery() = rust { sidusFanQuery() }

    fun sleep(mode: Int) = rust { sidusSleep(mode) }

    fun standby(mode: Int) = rust { sidusStandby(mode) }

    fun effectOff() = rust { sidusEffectOff() }

    /** Generic read request using the VersionProtocol layout. */
    fun query(cmd: Int) = rust { sidusQuery(cmd) }

    fun getPower() = rust { sidusGetPower() }

    fun commandType(params: ByteArray): Int = sidusCommandType(params)

    fun operaType(params: ByteArray): Int = sidusOperaType(params)
}
