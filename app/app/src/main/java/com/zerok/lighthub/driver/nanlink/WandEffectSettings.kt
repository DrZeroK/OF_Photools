package com.zerok.lighthub.driver.nanlink

/**
 * Editable parameters for the wand effects shown in the NANLINK app.
 *
 * Each effect owns a different subset of the parameter block stored in
 * assets/002006.json. Defaults below are decoded from those blocks, so
 * [encode] of [defaults] reproduces the official frame byte for byte.
 */
internal sealed interface WandEffectSettings {
    fun encode(): ByteArray

    companion object {
        fun defaults(effect: NanlinkEffect): WandEffectSettings = when (effect) {
            NanlinkEffect.HUE_LOOP -> HueLoop(hues = listOf(0, 360), saturation = 100, seconds = 8, direction = 2, addOn = 1)
            NanlinkEffect.FLASH -> Flash(kelvin = 5600, saturation = 100, intervalMs = 1000, ratio = 50, pause = 1)
            NanlinkEffect.PULSE -> Pulse(kelvin = 5600, saturation = 100, rate = 40)
            NanlinkEffect.STORM -> Storm(kelvin = 5600, interval = 2..6, flashes = 3..6, pause = 1)
            NanlinkEffect.POLICE -> Police(color = 4, flashes = 2, speed = 50)
            NanlinkEffect.TV -> Tv(
                kelvin = 5600, saturation = 100, kelvinOffset = 600, hueOffset = 60,
                speed = 50, brightness = 0..40,
            )
            NanlinkEffect.PAPARAZZI -> Paparazzi(kelvin = 5600, speed = 50)
            NanlinkEffect.FIRE -> Fire(
                kelvin = 2700, saturation = 100, kelvinOffset = 600, hueOffset = 60,
                speed = 50, brightness = 0..40, flicker = 1,
            )
            NanlinkEffect.PARTY -> Party(
                source = 7, count = 9, speed = 50, saturation = 100,
                hues = listOf(0, 30, 60, 90, 120, 150), saturations = List(7) { 100 },
            )
            NanlinkEffect.BAD_BULB -> BadBulb(kelvin = 5600, saturation = 100, intensity = 50, speed = 50)
            NanlinkEffect.FIREWORK -> Firework(
                source = 7, count = 9, speed = 50, afterglow = 50, kelvin = 5600,
                kelvinOffset = 600, saturation = 100,
                hues = listOf(0, 30, 60, 90, 120, 150), saturations = List(7) { 100 },
            )
            NanlinkEffect.EXPLOSION -> Explosion(trigger = 1, kelvin = 5600, saturation = 100, speed = 50, afterglow = 50)
        }
    }
}

private fun u16(value: Int): ByteArray = byteArrayOf((value shr 8).toByte(), value.toByte())
private fun bytes(vararg parts: Any): ByteArray = buildList {
    parts.forEach { part ->
        when (part) {
            is Int -> add(part.toByte())
            is Byte -> add(part)
            is ByteArray -> addAll(part.asList())
        }
    }
}.toByteArray()

/** Color loop: hue range, saturation, speed, cycle direction and add-on effect. */
internal data class HueLoop(
    val hues: List<Int>,
    val saturation: Int,
    val seconds: Int,
    val direction: Int,
    val addOn: Int,
) : WandEffectSettings {
    override fun encode(): ByteArray = bytes(
        u16(hues[0]), u16(hues[1]), saturation, seconds, direction, addOn,
        u16(1000), 50, 40, 50,
    )
}

/** Flash: interval, duty ratio, play state and temperature/color channel. */
internal data class Flash(
    val colorMode: Int = 1,
    val kelvin: Int,
    val greenMagenta: Int = 0,
    val hue: Int = 0,
    val saturation: Int,
    val intervalMs: Int,
    val ratio: Int,
    val pause: Int,
) : WandEffectSettings {
    override fun encode(): ByteArray = bytes(
        colorMode, u16(kelvin), u16(greenMagenta and 0xFFFF), u16(hue), saturation,
        u16(intervalMs), ratio, pause,
    )
}

/** Pulse: pulses per minute with the shared temperature/color header. */
internal data class Pulse(
    val colorMode: Int = 1,
    val kelvin: Int,
    val greenMagenta: Int = 0,
    val hue: Int = 0,
    val saturation: Int,
    val rate: Int,
) : WandEffectSettings {
    override fun encode(): ByteArray = bytes(
        colorMode, u16(kelvin), u16(greenMagenta and 0xFFFF), u16(hue), saturation, rate,
    )
}

/** Storm: trigger, temperature and randomized interval/flash-count ranges. */
internal data class Storm(
    val trigger: Int = 1,
    val kelvin: Int,
    val interval: IntRange,
    val flashes: IntRange,
    val pause: Int,
) : WandEffectSettings {
    override fun encode(): ByteArray = bytes(
        trigger, u16(kelvin), interval.first, interval.last, flashes.first, flashes.last, pause,
    )
}

/** Police: preset color, flash pattern and speed. */
internal data class Police(
    val color: Int,
    val flashes: Int,
    val speed: Int,
) : WandEffectSettings {
    override fun encode(): ByteArray = bytes(color, flashes, speed)
}

/** TV simulation: brightness range, speed, color and temperature/hue offsets. */
internal data class Tv(
    val colorMode: Int = 1,
    val kelvin: Int,
    val greenMagenta: Int = 0,
    val hue: Int = 0,
    val saturation: Int,
    val kelvinOffset: Int,
    val hueOffset: Int,
    val speed: Int,
    val brightness: IntRange,
) : WandEffectSettings {
    override fun encode(): ByteArray = bytes(
        colorMode, u16(kelvin), u16(greenMagenta and 0xFFFF), u16(hue), saturation,
        u16(kelvinOffset), u16(hueOffset), speed, brightness.first, brightness.last,
    )
}

/** Paparazzi: temperature, green/magenta balance and speed. */
internal data class Paparazzi(
    val kelvin: Int,
    val greenMagenta: Int = 0,
    val speed: Int,
) : WandEffectSettings {
    override fun encode(): ByteArray = bytes(u16(kelvin), u16(greenMagenta and 0xFFFF), speed)
}

/** Candle / flame: brightness range, speed, flicker and color channels. */
internal data class Fire(
    val colorMode: Int = 1,
    val kelvin: Int,
    val greenMagenta: Int = 0,
    val hue: Int = 0,
    val saturation: Int,
    val kelvinOffset: Int,
    val hueOffset: Int,
    val speed: Int,
    val brightness: IntRange,
    val flicker: Int,
) : WandEffectSettings {
    override fun encode(): ByteArray = bytes(
        colorMode, u16(kelvin), u16(greenMagenta and 0xFFFF), u16(hue), saturation,
        u16(kelvinOffset), u16(hueOffset), speed, brightness.first, brightness.last, flicker,
    )
}

/** Party: preset/manual palette, color count and saturation. */
internal data class Party(
    val source: Int,
    val count: Int,
    val speed: Int,
    val saturation: Int,
    val hues: List<Int>,
    val saturations: List<Int>,
) : WandEffectSettings {
    override fun encode(): ByteArray = bytes(
        source, count, 3, speed,
        *hues.take(6).map { u16(it).asList() }.flatten().toTypedArray(),
        *saturations.take(7).toTypedArray(),
    )
}

/** Bulb failure: intensity, speed and color channels. */
internal data class BadBulb(
    val colorMode: Int = 1,
    val kelvin: Int,
    val greenMagenta: Int = 0,
    val hue: Int = 0,
    val saturation: Int,
    val intensity: Int,
    val speed: Int,
) : WandEffectSettings {
    override fun encode(): ByteArray = bytes(
        colorMode, u16(kelvin), u16(greenMagenta and 0xFFFF), u16(hue), saturation, intensity, speed,
    )
}

/** Firework: afterglow, color source and optional temperature mode. */
internal data class Firework(
    val source: Int,
    val count: Int,
    val speed: Int,
    val afterglow: Int,
    val kelvin: Int,
    val greenMagenta: Int = 0,
    val kelvinOffset: Int,
    val saturation: Int,
    val hues: List<Int>,
    val saturations: List<Int>,
) : WandEffectSettings {
    override fun encode(): ByteArray = bytes(
        source, count, 3, speed, afterglow, u16(kelvin), u16(greenMagenta and 0xFFFF),
        u16(kelvinOffset), *hues.take(6).map { u16(it).asList() }.flatten().toTypedArray(),
        *saturations.take(7).toTypedArray(),
    )
}

/** Explosion: trigger, speed, afterglow and color channels. */
internal data class Explosion(
    val trigger: Int,
    val colorMode: Int = 1,
    val kelvin: Int,
    val greenMagenta: Int = 0,
    val hue: Int = 0,
    val saturation: Int,
    val speed: Int,
    val afterglow: Int,
) : WandEffectSettings {
    override fun encode(): ByteArray = bytes(
        trigger, colorMode, u16(kelvin), u16(greenMagenta and 0xFFFF), u16(hue),
        saturation, speed, afterglow,
    )
}
