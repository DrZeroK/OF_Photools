package com.zerok.lighthub.driver.nanlink

import com.zerok.lighthub.protocol.ffi.WandSettings
import com.zerok.lighthub.protocol.ffi.wandDefaults
import com.zerok.lighthub.protocol.ffi.wandSettingsEncode

/**
 * Editable parameters for the wand effects shown in the NANLINK app.
 *
 * Each effect owns a different subset of the parameter block stored in
 * assets/002006.json. Defaults below are decoded from those blocks, so
 * [encode] of [defaults] reproduces the official frame byte for byte.
 * The byte layout lives in the Rust protocol core (protocol/src/nanlink.rs).
 */
internal sealed interface WandEffectSettings {
    fun toFfi(): WandSettings

    fun encode(): ByteArray = wandSettingsEncode(toFfi())

    companion object {
        /** Official defaults, from the Rust core (`WandEffectSettings::defaults`). */
        fun defaults(effect: NanlinkEffect): WandEffectSettings = wandDefaults(effect.toFfi()).toModel()

        private fun WandSettings.toModel(): WandEffectSettings = when (this) {
            is WandSettings.HueLoop -> HueLoop(listOf(hueFrom, hueTo), saturation, seconds, direction, addOn)
            is WandSettings.Flash -> Flash(colorMode, kelvin, greenMagenta, hue, saturation, intervalMs, ratio, pause)
            is WandSettings.Pulse -> Pulse(colorMode, kelvin, greenMagenta, hue, saturation, rate)
            is WandSettings.Storm -> Storm(trigger, kelvin, intervalFirst..intervalLast, flashesFirst..flashesLast, pause)
            is WandSettings.Police -> Police(color, flashes, speed)
            is WandSettings.Tv -> Tv(
                colorMode, kelvin, greenMagenta, hue, saturation, kelvinOffset, hueOffset, speed,
                brightnessFirst..brightnessLast,
            )
            is WandSettings.Paparazzi -> Paparazzi(kelvin, greenMagenta, speed)
            is WandSettings.Fire -> Fire(
                colorMode, kelvin, greenMagenta, hue, saturation, kelvinOffset, hueOffset, speed,
                brightnessFirst..brightnessLast, flicker,
            )
            is WandSettings.Party -> Party(source, count, speed, saturation, hues, saturations)
            is WandSettings.BadBulb -> BadBulb(colorMode, kelvin, greenMagenta, hue, saturation, intensity, speed)
            is WandSettings.Firework -> Firework(
                source, count, speed, afterglow, kelvin, greenMagenta, kelvinOffset, saturation, hues, saturations,
            )
            is WandSettings.Explosion -> Explosion(trigger, colorMode, kelvin, greenMagenta, hue, saturation, speed, afterglow)
        }
    }
}

/** Color loop: hue range, saturation, speed, cycle direction and add-on effect. */
internal data class HueLoop(
    val hues: List<Int>,
    val saturation: Int,
    val seconds: Int,
    val direction: Int,
    val addOn: Int,
) : WandEffectSettings {
    override fun toFfi() = WandSettings.HueLoop(hues[0], hues[1], saturation, seconds, direction, addOn)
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
    override fun toFfi() = WandSettings.Flash(colorMode, kelvin, greenMagenta, hue, saturation, intervalMs, ratio, pause)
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
    override fun toFfi() = WandSettings.Pulse(colorMode, kelvin, greenMagenta, hue, saturation, rate)
}

/** Storm: trigger, temperature and randomized interval/flash-count ranges. */
internal data class Storm(
    val trigger: Int = 1,
    val kelvin: Int,
    val interval: IntRange,
    val flashes: IntRange,
    val pause: Int,
) : WandEffectSettings {
    override fun toFfi() =
        WandSettings.Storm(trigger, kelvin, interval.first, interval.last, flashes.first, flashes.last, pause)
}

/** Police: preset color, flash pattern and speed. */
internal data class Police(
    val color: Int,
    val flashes: Int,
    val speed: Int,
) : WandEffectSettings {
    override fun toFfi() = WandSettings.Police(color, flashes, speed)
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
    override fun toFfi() = WandSettings.Tv(
        colorMode, kelvin, greenMagenta, hue, saturation, kelvinOffset, hueOffset, speed,
        brightness.first, brightness.last,
    )
}

/** Paparazzi: temperature, green/magenta balance and speed. */
internal data class Paparazzi(
    val kelvin: Int,
    val greenMagenta: Int = 0,
    val speed: Int,
) : WandEffectSettings {
    override fun toFfi() = WandSettings.Paparazzi(kelvin, greenMagenta, speed)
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
    override fun toFfi() = WandSettings.Fire(
        colorMode, kelvin, greenMagenta, hue, saturation, kelvinOffset, hueOffset, speed,
        brightness.first, brightness.last, flicker,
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
    override fun toFfi() = WandSettings.Party(source, count, speed, saturation, hues, saturations)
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
    override fun toFfi() = WandSettings.BadBulb(colorMode, kelvin, greenMagenta, hue, saturation, intensity, speed)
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
    override fun toFfi() = WandSettings.Firework(
        source, count, speed, afterglow, kelvin, greenMagenta, kelvinOffset, saturation, hues, saturations,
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
    override fun toFfi() = WandSettings.Explosion(trigger, colorMode, kelvin, greenMagenta, hue, saturation, speed, afterglow)
}
