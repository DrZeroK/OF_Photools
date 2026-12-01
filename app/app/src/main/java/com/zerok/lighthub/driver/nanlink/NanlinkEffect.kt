package com.zerok.lighthub.driver.nanlink

import com.zerok.lighthub.protocol.ffi.nanlinkEffectValues

/** Standard wand presets in assets/002006.json, in the app's display order. */
internal enum class NanlinkEffect(val label: String, code: Int, private val parameters: String) {
    HUE_LOOP("颜色循环", 0x04, "0000 0168 64 08 02 01 03E8 32 28 32"),
    FLASH("闪烁", 0x07, "01 15E0 0000 0000 64 03E8 32 01"),
    PULSE("脉冲", 0x08, "01 15E0 0000 0000 64 28"),
    STORM("雷电", 0x09, "01 15E0 02 06 03 06 01"),
    POLICE("警车", 0x0A, "04 02 32"),
    TV("电视", 0x0B, "01 15E0 0000 0000 64 0258 003C 32 0028"),
    PAPARAZZI("狗仔队", 0x0C, "15E0 0000 32"),
    FIRE("蜡烛／火焰", 0x0D, "01 0A8C 0000 0000 64 0258 003C 32 0028 01"),
    PARTY("派对", 0x0E, "07 09 03 32 0000 001E 003C 005A 0078 0096 64 64 64 64 64 64 64"),
    BAD_BULB("坏灯泡", 0x0F, "01 15E0 0000 0000 64 32 32"),
    FIREWORK("烟花", 0x10, "07 09 03 32 32 15E0 0000 0258 0000 001E 003C 005A 0078 0096 64 64 64 64 64 64 64"),
    EXPLOSION("爆炸", 0x11, "01 01 15E0 0000 0000 64 32 32");

    val mode = 0x0700 or code

    fun values(percent: Int): ByteArray = values(percent, WandEffectSettings.defaults(this))

    /** Encoded in protocol/src/nanlink.rs. */
    fun values(percent: Int, settings: WandEffectSettings): ByteArray = nanlinkEffectValues(toFfi(), percent, settings.toFfi())
}
