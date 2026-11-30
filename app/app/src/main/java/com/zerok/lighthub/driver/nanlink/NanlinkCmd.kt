package com.zerok.lighthub.driver.nanlink

internal data class NanlinkProtocol(
    val channel: Int,
    val lightType: Int,
    val deviceId: String,
    val version: Int,
) {
    val wandCctMode: Boolean get() = deviceId.equals("002006", ignoreCase = true) && version > 0

    companion object {
        // FeasyDeviceInfo reads these fields from the mesh device UUID.
        fun fromUuid(uuid: String): NanlinkProtocol {
            val hex = uuid.replace("-", "")
            require(hex.length == 32) { "南光设备 UUID 格式无效" }
            return NanlinkProtocol(
                channel = hex.substring(12, 16).toInt(16),
                lightType = hex.substring(26, 28).toInt(16) and 1,
                deviceId = hex.substring(20, 26),
                version = hex.substring(16, 20).toInt(16) and 0x03FF,
            )
        }
    }
}

/** Raw Feasy vendor parameters, following NanCmd and OperateHelper in NANLINK. */
internal object NanlinkCmd {
    const val CCT = 0x0202
    const val HSI = 0x0301

    fun brightness(roll: Int, percent: Int, protocol: NanlinkProtocol, mode: Int = CCT): ByteArray =
        fast(roll, 0x01, percent.coerceIn(0, 100), protocol, mode)

    fun cct(roll: Int, kelvin: Int, protocol: NanlinkProtocol): ByteArray =
        fast(roll, 0x03, kelvin, protocol, CCT)

    fun tint(roll: Int, value: Int, protocol: NanlinkProtocol): ByteArray =
        fast(roll, 0x04, value, protocol, CCT)

    private fun fast(roll: Int, option: Int, value: Int, protocol: NanlinkProtocol, mode: Int): ByteArray {
        val lightType = protocol.lightType shl 3
        val function = 0x20 or lightType or (if (protocol.wandCctMode) 0x40 else 0)
        // NanMessage.send replaces the channel with FLM/SLM when withModeCode is set.
        val address = if (protocol.wandCctMode) mode else protocol.channel
        return byteArrayOf(
            (roll and 7).toByte(), function.toByte(), 0x01, option.toByte(),
            high(value), value.toByte(), high(address), address.toByte(),
        )
    }

    /** One full standard-CCT command for device 002006, from assets/002006.json. */
    fun cctStandard(roll: Int, percent: Int, kelvin: Int, protocol: NanlinkProtocol, tint: Int = 0): ByteArray =
        normal(roll, protocol, model = 1, values = byteArrayOf(
            0x0B, 0, percent.toByte(), high(CCT), CCT.toByte(), 1,
            high(kelvin), kelvin.toByte(), high(tint), tint.toByte(), 1,
        ))

    fun hsi(roll: Int, percent: Int, hue: Int, saturation: Int, protocol: NanlinkProtocol): ByteArray =
        normal(roll, protocol, model = 1, values = byteArrayOf(
            8, 0, percent.toByte(), high(HSI), HSI.toByte(), high(hue), hue.toByte(), saturation.toByte(),
        ))

    fun effect(roll: Int, percent: Int, effect: NanlinkEffect, protocol: NanlinkProtocol): ByteArray =
        effect(roll, percent, effect, WandEffectSettings.defaults(effect), protocol)

    fun effect(
        roll: Int,
        percent: Int,
        effect: NanlinkEffect,
        settings: WandEffectSettings,
        protocol: NanlinkProtocol,
    ): ByteArray = normal(roll, protocol, model = 1, values = effect.values(percent, settings))

    fun fade(roll: Int, percent: Int, seconds: Int, protocol: NanlinkProtocol): ByteArray =
        normal(roll, protocol, model = 4, values = byteArrayOf(1, 2, 0, percent.toByte(), high(seconds), seconds.toByte()))

    private fun normal(roll: Int, protocol: NanlinkProtocol, model: Int, values: ByteArray): ByteArray =
        byteArrayOf(
            (roll and 7).toByte(), (0x24 or (protocol.lightType shl 3)).toByte(),
            high(protocol.channel), protocol.channel.toByte(), 1, 1, model.toByte(),
        ) + values

    private fun high(value: Int): Byte = (value shr 8).toByte()
}
