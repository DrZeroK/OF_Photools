package com.zerok.lighthub.driver.nanlink

import com.zerok.lighthub.driver.rust
import com.zerok.lighthub.protocol.ffi.NanlinkProtocolInfo
import com.zerok.lighthub.protocol.ffi.WandEffect
import com.zerok.lighthub.protocol.ffi.nanlinkBrightness
import com.zerok.lighthub.protocol.ffi.nanlinkCct
import com.zerok.lighthub.protocol.ffi.nanlinkCctStandard
import com.zerok.lighthub.protocol.ffi.nanlinkEffect
import com.zerok.lighthub.protocol.ffi.nanlinkFade
import com.zerok.lighthub.protocol.ffi.nanlinkHsi
import com.zerok.lighthub.protocol.ffi.nanlinkProtocolFromUuid
import com.zerok.lighthub.protocol.ffi.nanlinkTint
import com.zerok.lighthub.protocol.ffi.nanlinkWandCctMode

internal data class NanlinkProtocol(
    val channel: Int,
    val lightType: Int,
    val deviceId: String,
    val version: Int,
) {
    val wandCctMode: Boolean get() = nanlinkWandCctMode(toFfi())

    fun toFfi() = NanlinkProtocolInfo(channel, lightType, deviceId, version)

    companion object {
        // FeasyDeviceInfo reads these fields from the mesh device UUID.
        fun fromUuid(uuid: String): NanlinkProtocol = rust { nanlinkProtocolFromUuid(uuid) }.let {
            NanlinkProtocol(channel = it.channel, lightType = it.lightType, deviceId = it.deviceId, version = it.version)
        }
    }
}

/** Raw Feasy vendor parameters, following NanCmd and OperateHelper in NANLINK. Encoded in protocol/src/nanlink.rs. */
internal object NanlinkCmd {
    const val CCT = 0x0202
    const val HSI = 0x0301

    fun brightness(roll: Int, percent: Int, protocol: NanlinkProtocol, mode: Int = CCT): ByteArray =
        nanlinkBrightness(roll, percent, protocol.toFfi(), mode)

    fun cct(roll: Int, kelvin: Int, protocol: NanlinkProtocol): ByteArray = nanlinkCct(roll, kelvin, protocol.toFfi())

    fun tint(roll: Int, value: Int, protocol: NanlinkProtocol): ByteArray = nanlinkTint(roll, value, protocol.toFfi())

    /** One full standard-CCT command for device 002006, from assets/002006.json. */
    fun cctStandard(roll: Int, percent: Int, kelvin: Int, protocol: NanlinkProtocol, tint: Int = 0): ByteArray =
        nanlinkCctStandard(roll, percent, kelvin, protocol.toFfi(), tint)

    fun hsi(roll: Int, percent: Int, hue: Int, saturation: Int, protocol: NanlinkProtocol): ByteArray =
        nanlinkHsi(roll, percent, hue, saturation, protocol.toFfi())

    fun effect(roll: Int, percent: Int, effect: NanlinkEffect, protocol: NanlinkProtocol): ByteArray =
        effect(roll, percent, effect, WandEffectSettings.defaults(effect), protocol)

    fun effect(
        roll: Int,
        percent: Int,
        effect: NanlinkEffect,
        settings: WandEffectSettings,
        protocol: NanlinkProtocol,
    ): ByteArray = nanlinkEffect(roll, percent, effect.toFfi(), settings.toFfi(), protocol.toFfi())

    fun fade(roll: Int, percent: Int, seconds: Int, protocol: NanlinkProtocol): ByteArray =
        nanlinkFade(roll, percent, seconds, protocol.toFfi())
}

// Same effects in the same order on both sides.
internal fun NanlinkEffect.toFfi(): WandEffect = WandEffect.entries[ordinal]
