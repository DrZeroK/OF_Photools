package com.zerok.lighthub.driver

import com.zerok.lighthub.core.model.Brand
import com.zerok.lighthub.core.model.EffectType
import com.zerok.lighthub.core.model.LydAddress
import com.zerok.lighthub.core.model.ProductCatalog
import com.zerok.lighthub.core.model.ProductOption
import com.zerok.lighthub.driver.elfin.WftxFrame
import com.zerok.lighthub.driver.gcsync.FramePacer
import com.zerok.lighthub.driver.gcsync.GcsyncFrame
import com.zerok.lighthub.driver.godox.GodoxFrame
import com.zerok.lighthub.driver.godox.GodoxProduct
import com.zerok.lighthub.driver.godox.GodoxProducts
import com.zerok.lighthub.driver.jinbei.JinbeiFrame
import com.zerok.lighthub.driver.ltf.LtfFrame
import com.zerok.lighthub.driver.ltf.LydFrame
import com.zerok.lighthub.driver.lumin.LuminFrame
import com.zerok.lighthub.driver.nanlink.BadBulb
import com.zerok.lighthub.driver.nanlink.Explosion
import com.zerok.lighthub.driver.nanlink.Fire
import com.zerok.lighthub.driver.nanlink.Firework
import com.zerok.lighthub.driver.nanlink.Flash
import com.zerok.lighthub.driver.nanlink.HueLoop
import com.zerok.lighthub.driver.nanlink.NanlinkCmd
import com.zerok.lighthub.driver.nanlink.NanlinkEffect
import com.zerok.lighthub.driver.nanlink.NanlinkFrame
import com.zerok.lighthub.driver.nanlink.NanlinkProtocol
import com.zerok.lighthub.driver.nanlink.Paparazzi
import com.zerok.lighthub.driver.nanlink.Party
import com.zerok.lighthub.driver.nanlink.Police
import com.zerok.lighthub.driver.nanlink.Pulse
import com.zerok.lighthub.driver.nanlink.Storm
import com.zerok.lighthub.driver.nanlink.Tv
import com.zerok.lighthub.driver.nanlink.WandEffectSettings
import com.zerok.lighthub.driver.sidus.SidusPayload
import com.zerok.lighthub.driver.sjty.SjtyFrame
import com.zerok.lighthub.driver.ulanzi.UlanziFrame
import com.zerok.lighthub.driver.viltrox.ViltroxFrame
import com.zerok.lighthub.driver.yongnuo.YongnuoFrame
import com.zerok.lighthub.driver.zhiyun.ZhiyunFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * Golden vectors shared with the Rust protocol crate (`protocol/tests/golden.txt`).
 *
 * Each line is `case|args|output`. The file was first generated from the original Kotlin encoders and is
 * now the frozen reference: this test runs the Kotlin `*Frame` APIs (which call the Rust core through
 * UniFFI) and requires them to equal it, and `cargo test` in `protocol/` checks the Rust core directly.
 * After an intended protocol change, copy `build/protocol-golden.txt` over it.
 */
class ProtocolGoldenTest {
    private val lines = mutableListOf<String>()

    @Test
    fun goldenVectorsMatchCommittedFile() {
        buildCases()
        val text = lines.joinToString("\n", postfix = "\n")
        File("build/protocol-golden.txt").apply { parentFile?.mkdirs() }.writeText(text)
        val golden = File("../../protocol/tests/golden.txt")
        assertTrue("missing ${golden.absolutePath}; copy build/protocol-golden.txt there", golden.exists())
        assertEquals(golden.readText(), text)
    }

    private fun render(v: Any?): String = when (v) {
        null -> "null"
        is ByteArray -> v.joinToString("") { "%02x".format(it) }
        is Pair<*, *> -> "${render(v.first)};${render(v.second)}"
        is Boolean -> if (v) "1" else "0"
        else -> v.toString()
    }

    private fun case(name: String, vararg args: Any, out: () -> Any?) {
        val result = try {
            render(out())
        } catch (_: IllegalArgumentException) {
            "ERR"
        }
        lines += "$name|${args.joinToString(",") { render(it) }}|$result"
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private val bools = listOf(true, false)

    private fun buildCases() {
        gcsync()
        godox()
        jinbei()
        lumin()
        viltrox()
        nanlink()
        sidus()
        sjty()
        ulanzi()
        yongnuo()
        ltf()
        lyd()
        wftx()
        zhiyun()
        catalog()
        godoxProducts()
        pacer()
        wandDefaults()
    }

    private fun option(o: ProductOption) = listOf(
        o.model, o.detail, o.capabilities.sortedBy { it.ordinal }.joinToString("+") { it.name },
        o.minKelvin, o.maxKelvin, o.namePrefix,
    ).joinToString(";") { render(it) }

    private fun catalog() {
        for (b in Brand.entries) {
            case("catalog.of", b.name) { ProductCatalog.of(b).joinToString("/") { option(it) } }
            case("catalog.single", b.name) { ProductCatalog.single(b)?.let { option(it) } }
        }
        case("catalog.lyd_mode2") { ProductCatalog.lydMode2().joinToString("/") { option(it) } }
        case("catalog.default_lyd_mode2") { option(ProductCatalog.defaultLydMode2()) }
    }

    private fun godox(p: GodoxProduct) = listOf(
        p.radioId, p.model, p.minKelvin, p.maxKelvin, p.minTint, p.maxTint,
        p.supportsCct, p.supportsColor, p.fractionalBrightness, p.supportsTint, p.supportsBrightnessOnly,
    ).joinToString(";") { render(it) }

    private fun godoxProducts() {
        case("godox.products") { GodoxProducts.all.joinToString("/") { godox(it) } }
        case("godox.fallback") { godox(GodoxProducts.fallback) }
        // "~" stands for a null argument.
        fun arg(s: String) = s.takeUnless { it == "~" }
        for (id in listOf("0001", " 00da ", "00DA", "FFFF", "", "~")) {
            case("godox.by_radio_id", id) { GodoxProducts.byRadioId(arg(id))?.let { godox(it) } }
        }
        // SL300R and DL200Bi appear twice in the table: the later entry wins.
        for (m in listOf("TL60", "tl60 ", " LC500R Mini II", "unknown", "神牛Godox", "~", "SL300R", "dl200bi")) {
            case("godox.by_model", m) { GodoxProducts.byModel(arg(m))?.let { godox(it) } }
        }
        for (id in listOf("0002", "FFFF", "~")) for (m in listOf("TL60", "unknown", "~")) {
            case("godox.resolve", id, m) { godox(GodoxProducts.resolve(arg(id), arg(m))) }
        }
    }

    /** Script tokens: `cmd@time` feeds a frame whose cmd byte is `cmd`; `R` resets. Output: the waits. */
    private fun pacer() {
        val scripts = listOf(
            "65@0",
            "67@0 67@5",
            "65@0 67@5",
            "65@0 67@5 70@605",
            "65@0 70@1200",
            "65@0 R 67@5",
            "65@0 67@5 67@10 70@20 65@2000",
        )
        for (air in listOf(600L, 0L)) for (script in scripts) case("gcsync.pacer", air, script) {
            val pacer = FramePacer(air)
            script.split(' ').mapNotNull { token ->
                if (token == "R") {
                    pacer.reset()
                    null
                } else {
                    val (cmd, at) = token.split('@').map { it.toLong() }
                    pacer.gapBefore(ByteArray(16).also { it[FramePacer.CMD_INDEX] = cmd.toByte() }, at)
                }
            }.joinToString(";")
        }
        case("gcsync.pacer_short", 600) { FramePacer(600).gapBefore(ByteArray(10), 0) }
    }

    private fun wandDefaults() {
        for (e in NanlinkEffect.entries) case("nanlink.defaults", e.name) {
            val settings = WandEffectSettings.defaults(e)
            // Party / Firework keep a saturation the frame does not carry; pin it too.
            val extra = when (settings) {
                is Party -> settings.saturation
                is Firework -> settings.saturation
                else -> null
            }
            render(settings.encode()) + ";" + render(extra)
        }
    }

    private fun gcsync() {
        val addr = byteArrayOf(0x49, 0x70, 0x01)
        for (seq in listOf(0, 1, 255, 256)) for (g in listOf(1, 2)) {
            case("gcsync.on", seq, addr, g) { GcsyncFrame.on(seq, addr, g) }
            case("gcsync.off", seq, addr, g) { GcsyncFrame.off(seq, addr, g) }
            case("gcsync.bind", seq, addr, g) { GcsyncFrame.bind(seq, addr, g) }
            case("gcsync.unbind", seq, addr, g) { GcsyncFrame.unbind(seq, addr, g) }
            case("gcsync.turbo", seq, addr, g) { GcsyncFrame.turbo(seq, addr, g) }
        }
        for (v in listOf(-5, 0, 50, 100, 150)) case("gcsync.brightness", 3, addr, 2, v) { GcsyncFrame.brightness(3, addr, 2, v) }
        for (k in 2600..6600 step 7) case("gcsync.cct_step", k) { GcsyncFrame.cctStep(k) }
        for (k in listOf(2000, 2700, 2719, 2720, 4600, 6500, 9000)) case("gcsync.cct", 4, addr, 2, k) { GcsyncFrame.cct(4, addr, 2, k) }
        for (h in listOf(-1, 0, 3, 255, 256, 359, 360, 400)) for (s in listOf(0, 50, 120)) for (i in listOf(0, 100)) {
            case("gcsync.hsi", 5, addr, 2, h, s, i) { GcsyncFrame.hsi(5, addr, 2, h, s, i) }
        }
        for (idx in 0..13) for (b in listOf(0, 99, 100)) {
            case("gcsync.fx", 6, addr, 2, idx, b, 100 - b) { GcsyncFrame.fx(6, addr, 2, idx, b, 100 - b) }
        }
        for (idx in 20..25) case("gcsync.fx_color", 7, addr, 2, idx, 100, 10) { GcsyncFrame.fxColor(7, addr, 2, idx, 100, 10) }
        for (lv in listOf(5, 6)) case("gcsync.fan", 8, addr, 2, lv) { GcsyncFrame.fan(8, addr, 2, lv) }
        for (t in listOf("1A2B3C", "1a:2b:3c", "1A-2B-3C", "1A2B", "ZZ2B3C")) {
            case("gcsync.address_from_hex", t) { GcsyncFrame.addressFromHex(t) }
        }
    }

    private fun godox() {
        for (on in bools) case("godox.power", on) { GodoxFrame.power(on) }
        for (b in listOf(0, 50, 100)) for (d in listOf(0, 9)) for (k in listOf(2700, 5600)) for (t in listOf(-100, -50, 0, 100)) {
            case("godox.cct", b, d, k, t) { GodoxFrame.cct(b, d, k, t) }
        }
        for (b in listOf(0, 100)) for (d in listOf(0, 5)) for (h in listOf(0, 255, 256, 359)) for (s in listOf(0, 100)) {
            case("godox.hsi", b, d, h, s) { GodoxFrame.hsi(b, d, h, s) }
        }
        for (b in listOf(0, 1, 9, 10, 555, 1000)) for (f in bools) {
            case("godox.brightness_pair", b, f) { GodoxFrame.brightnessPair(b, f) }
        }
    }

    private fun jinbei() {
        for (on in bools) case("jinbei.power", on) { JinbeiFrame.power(on) }
        for (p in listOf(-1, 0, 55, 101)) case("jinbei.brightness", p) { JinbeiFrame.brightness(p) }
        for (k in listOf(500, 1000, 5600, 25000)) case("jinbei.cct", k) { JinbeiFrame.cct(k) }
        for (t in listOf(-11, -10, 0, 10, 11)) case("jinbei.tint", t) { JinbeiFrame.tint(t) }
        for (h in listOf(0, 255, 256, 359)) for (s in listOf(0, 101)) case("jinbei.hsi", h, s) { JinbeiFrame.hsi(h, s) }
        for (m in 0..2) case("jinbei.mode", m) { JinbeiFrame.mode(m) }
    }

    private fun lumin() {
        for (on in bools) case("lumin.power", on) { LuminFrame.power(on) }
        for (k in listOf(2700, 5600, 6500)) for (t in listOf(-150, -100, 0, 100, 150)) case("lumin.cct", k, t) { LuminFrame.cct(k, t) }
        for (h in listOf(0, 255, 256, 359)) for (s in listOf(0, 101)) case("lumin.hsi", h, s) { LuminFrame.hsi(h, s) }
        for (b in listOf(0, 500, 1000)) for (m in 0..2) case("lumin.brightness", b, m) { LuminFrame.brightness(b, m) }
    }

    private fun viltrox() {
        for (on in bools) for (b in listOf(-1, 0, 50, 100, 127)) for (k in listOf(2000, 5600, 9000)) for (t in listOf(-150, 0, 100)) {
            case("viltrox.control", on, b, k, t) { ViltroxFrame.control(on, b, k, t) }
        }
    }

    private fun nanlink() {
        for (p in listOf(byteArrayOf(), byteArrayOf(1), ByteArray(12) { (it * 23).toByte() })) {
            case("nanlink.usr_command", p) { NanlinkFrame.usrCommand(p) }
        }
        val uuids = listOf(
            "00000000-0000-0012-0003-002006010000",
            "00000000-0000-0034-0000-00300a000000",
            "0000-12",
            "00000000-0000-00zz-0003-002006010000",
        )
        for (u in uuids) case("nanlink.from_uuid", u) {
            NanlinkProtocol.fromUuid(u).let {
                "${it.channel};${it.lightType};${it.deviceId};${it.version};${render(it.wandCctMode)}"
            }
        }
        for ((pi, u) in uuids.take(2).withIndex()) {
            val proto = NanlinkProtocol.fromUuid(u)
            for (roll in listOf(0, 5, 9)) {
                for (pct in listOf(-1, 0, 50, 101)) case("nanlink.brightness", pi, roll, pct) { NanlinkCmd.brightness(roll, pct, proto) }
                case("nanlink.brightness_hsi", pi, roll, 30) { NanlinkCmd.brightness(roll, 30, proto, NanlinkCmd.HSI) }
                for (k in listOf(2700, 5600, 7500)) case("nanlink.cct", pi, roll, k) { NanlinkCmd.cct(roll, k, proto) }
                for (t in listOf(-50, 0, 50)) case("nanlink.tint", pi, roll, t) { NanlinkCmd.tint(roll, t, proto) }
                for (t in listOf(-50, 0, 50)) {
                    case("nanlink.cct_standard", pi, roll, 40, 5600, t) { NanlinkCmd.cctStandard(roll, 40, 5600, proto, t) }
                }
                case("nanlink.hsi", pi, roll, 60, 300, 80) { NanlinkCmd.hsi(roll, 60, 300, 80, proto) }
                case("nanlink.fade", pi, roll, 70, 300) { NanlinkCmd.fade(roll, 70, 300, proto) }
                for (e in NanlinkEffect.entries) case("nanlink.effect", pi, roll, 45, e.name) { NanlinkCmd.effect(roll, 45, e, proto) }
            }
        }
        // Non-default settings, so swapped fields with equal defaults still show up.
        val hues = listOf(10, 20, 30, 40, 50, 60, 70)
        val sats = listOf(1, 2, 3, 4, 5, 6, 7, 8)
        case("nanlink.settings", "hue_loop") { HueLoop(listOf(30, 200), 55, 12, 1, 0).encode() }
        case("nanlink.settings", "flash") { Flash(2, 3200, -7, 270, 55, 1500, 30, 0).encode() }
        case("nanlink.settings", "pulse") { Pulse(2, 3200, -7, 270, 55, 90).encode() }
        case("nanlink.settings", "storm") { Storm(2, 3200, 1..9, 2..4, 0).encode() }
        case("nanlink.settings", "police") { Police(2, 3, 70).encode() }
        case("nanlink.settings", "tv") { Tv(2, 3200, -7, 270, 55, 300, 20, 70, 10..90).encode() }
        case("nanlink.settings", "paparazzi") { Paparazzi(3200, -7, 70).encode() }
        case("nanlink.settings", "fire") { Fire(2, 3200, -7, 270, 55, 300, 20, 70, 10..90, 3).encode() }
        case("nanlink.settings", "party") { Party(3, 5, 70, 55, hues, sats).encode() }
        case("nanlink.settings", "bad_bulb") { BadBulb(2, 3200, -7, 270, 55, 33, 77).encode() }
        case("nanlink.settings", "firework") { Firework(3, 5, 70, 22, 3200, -7, 300, 55, hues, sats).encode() }
        case("nanlink.settings", "explosion") { Explosion(2, 2, 3200, -7, 270, 55, 66, 22).encode() }
    }

    private fun sidus() {
        for (on in bools) case("sidus.on_off", on) { SidusPayload.onOff(on) }
        for (i in listOf(-1, 0, 500, 1000, 1024)) for (vm in 0..1) case("sidus.brightness", i, vm) { SidusPayload.brightness(i, vm) }
        for (i in listOf(0, 1000)) for (k in listOf(2700, 5600, 10000, 10200, 20000)) for (gm in listOf(0, 45, 100, 150, 200)) {
            for (f in 0..1) for (sl in 0..1) case("sidus.cct", i, k, gm, f, sl) { SidusPayload.cct(i, k, gm, f, sl) }
        }
        for (h in listOf(0, 359)) for (s in listOf(0, 100)) for (gm in listOf(0, 55, 150)) for (f in 0..1) {
            case("sidus.hsi", 800, h, s, 5600, gm, f, 1) { SidusPayload.hsi(800, h, s, 5600, gm, f, 1) }
        }
        case("sidus.hsi", 800, 10, 50, 12000, 0, 0, 0) { SidusPayload.hsi(800, 10, 50, 12000, 0, 0, 0) }
        for (m in listOf(0, 3)) for (fs in listOf(0, 500)) case("sidus.fan_speed", m, fs) { SidusPayload.fanSpeed(m, fs) }
        case("sidus.fan_query") { SidusPayload.fanQuery() }
        for (m in 0..1) {
            case("sidus.sleep", m) { SidusPayload.sleep(m) }
            case("sidus.standby", m) { SidusPayload.standby(m) }
        }
        case("sidus.effect_off") { SidusPayload.effectOff() }
        for (c in listOf(0, 10, 14, 127, 128)) case("sidus.query", c) { SidusPayload.query(c) }
        case("sidus.get_power") { SidusPayload.getPower() }
        for (p in listOf("0102030405060708098a", "0102")) {
            case("sidus.types", p) { "${SidusPayload.commandType(hex(p))};${SidusPayload.operaType(hex(p))}" }
        }
    }

    private fun sjty() {
        for (on in bools) case("sjty.power", on) { SjtyFrame.power(on) }
        for (v in listOf(0, 100, 300)) {
            case("sjty.brightness", v) { SjtyFrame.brightness(v) }
            case("sjty.cct", v) { SjtyFrame.cct(v) }
            case("sjty.green_magenta", v) { SjtyFrame.greenMagenta(v) }
        }
        case("sjty.query") { SjtyFrame.query() }
        case("sjty.build", 0xF6, 1, 2, 3, 4, 5, 6, 7, 8) { SjtyFrame.build(0xF6, 1, 2, 3, 4, 5, 6, 7, 8) }
        case("sjty.build", 0xF6, 1, 2, 3, 4, 5, 6, 7, 8, 9) { SjtyFrame.build(0xF6, 1, 2, 3, 4, 5, 6, 7, 8, 9) }
    }

    private fun ulanzi() {
        case("ulanzi.query") { UlanziFrame.query() }
        for (on in bools) case("ulanzi.power", on) { UlanziFrame.power(on) }
        for (m in listOf(2, 3)) case("ulanzi.mode", m) { UlanziFrame.mode(m) }
        for (p in listOf(-1, 50, 101)) case("ulanzi.brightness", p) { UlanziFrame.brightness(p) }
        for (k in listOf(500, 5600, 30000)) case("ulanzi.cct", k) { UlanziFrame.cct(k) }
        for (h in listOf(-30, 0, 359, 360, 725)) for (s in listOf(0, 101)) case("ulanzi.hsi", h, s) { UlanziFrame.hsi(h, s) }
        for (t in listOf(-11, 0, 11)) case("ulanzi.tint", t) { UlanziFrame.tint(t) }
        val ok = "ffb113" + "32" + "15e0" + "012c" + "50" + "0c" + "02" + "01" + "0a8c" + "1964" + "01" + "00" + "64"
        val statuses = listOf(
            ok,
            ok.replaceRange(22, 24, "02"), // power byte 2 → rejected
            ok.replaceRange(20, 22, "10"), // effect 16 → mode 4
            ok.replaceRange(12, 16, "0168"), // hue 360 → 0
            ok.replaceRange(8, 12, "0100"), // kelvin out of range
            ok.replaceRange(32, 34, "00"), // no tint support
            ok.replaceRange(24, 32, "19640a8c"), // range reversed
            ok.replaceRange(4, 6, "14"), // length mismatch
            ok.substring(0, 36),
        )
        for (s in statuses) case("ulanzi.parse_status", s) {
            UlanziFrame.parseStatus(hex(s))?.let { st ->
                listOf(
                    st.power, st.brightness, st.kelvin, st.hue, st.saturation, st.effectCode, st.supportsTint,
                    st.tint, st.minKelvin, st.maxKelvin, st.brightnessMax, st.mode,
                ).joinToString(";") { render(it) }
            }
        }
    }

    private fun yongnuo() {
        case("yongnuo.query") { YongnuoFrame.query() }
        for (ch in listOf(1, 255, 256)) for (on in bools) case("yongnuo.power", ch, on) { YongnuoFrame.power(ch, on) }
        for (k in listOf(500, 5600, 25000)) for (d in bools) case("yongnuo.cct", 1, k, 50, 3, d) { YongnuoFrame.cct(1, k, 50, 3, d) }
        for (h in listOf(0, 300)) case("yongnuo.hsi", 1, h, 80, 60) { YongnuoFrame.hsi(1, h, 80, 60) }
        for (c in listOf(-10, 0, 10, 20)) case("yongnuo.tint", 1, c) { YongnuoFrame.tint(1, c) }
        for (s in listOf("ae2309010400", "ae230904140003", "ae230904140000", "af230904140003")) {
            case("yongnuo.parse_status", s) { YongnuoFrame.parseStatus(hex(s))?.let { "${it.channel};${it.productCode}" } }
        }
    }

    private fun ltf() {
        for (a in 0..3) for (b in listOf(-1, 0, 100)) case("ltf.light", a, b) { LtfFrame.light(a, b) }
        case("ltf.rgb_switch", 1, 1) { LtfFrame.rgbSwitch(1, 1) }
        case("ltf.device_switch", 0, 0) { LtfFrame.deviceSwitch(0, 0) }
        case("ltf.palette", 0, 255, 128, 1) { LtfFrame.palette(0, 255, 128, 1) }
        case("ltf.speed", 1, 50) { LtfFrame.speed(1, 50) }
        case("ltf.mic", 2, 10) { LtfFrame.mic(2, 10) }
        case("ltf.open") { LtfFrame.open() }
        case("ltf.close") { LtfFrame.close() }
        case("ltf.state_frame", 3, 12, 80, 56, 300, 90, 1, 2, 3) { LtfFrame.stateFrame(3, 12, 80, 56, 300, 90, 1, 2, 3) }
        val snap = LtfFrame.Snapshot(1, 2, 0, 5600, 300, 90, 1, 2, 3)
        case("ltf.state_frame_snapshot", -1) { LtfFrame.stateFrame(snap) }
        case("ltf.state_frame_snapshot", 3) { LtfFrame.stateFrame(snap, 3) }
        for (v in listOf(-1, 0, 1, 4, 5, 15, 995, 1000, 1001)) for (am in listOf(0, 2)) {
            case("ltf.brightness_frame", v, am) { LtfFrame.brightnessFrame(snap, v, am) }
        }
        for (s in listOf("0102506438012c5a010203", "0102")) case("ltf.parse", s) {
            LtfFrame.parse(hex(s))?.let {
                listOf(it.mode, it.modsub, it.brightness, it.kelvin, it.hue, it.saturation, it.flashmod, it.tnum, it.freq)
                    .joinToString(";")
            }
        }
        for (e in EffectType.entries) case("ltf.effect_modsub", e.name) { LtfFrame.effectModsub(e) }
        for (m in 0..15) case("ltf.effect_from_modsub", m) { LtfFrame.effectFromModsub(m)?.name }
    }

    private fun lyd() {
        for (k in listOf(-100, 0, 2449, 2450, 5649, 5650, 9949, 9951, 12000)) case("lyd.temperature", k) { LydFrame.temperature(k) }
        for (ch in listOf(0, 1, 100, 70000)) for (g in listOf('A', 'F', 'G')) {
            for (k in listOf(2449, 5600, 9951)) case("lyd.cct", ch, g, k, 80, true) {
                LydFrame.encode(LydAddress(ch, g), LydFrame.State(power = true, brightness = 80, mode = LydFrame.Mode.CCT, kelvin = k))
            }
            case("lyd.cct", ch, g, 5600, 150, false) {
                LydFrame.encode(LydAddress(ch, g), LydFrame.State(power = false, brightness = 150, mode = LydFrame.Mode.CCT, kelvin = 5600))
            }
            for (s in listOf(-5, 0, 100, 150)) for (h in listOf(-1, 0, 360, 400)) case("lyd.hsi", ch, g, h, s, 60) {
                LydFrame.encode(LydAddress(ch, g), LydFrame.State(brightness = 60, mode = LydFrame.Mode.HSI, hue = h, saturation = s))
            }
            for (e in EffectType.LEGACY + EffectType.GC_M01) case("lyd.fx", ch, g, e.name, 90) {
                LydFrame.encode(LydAddress(ch, g), LydFrame.State(brightness = 90, mode = LydFrame.Mode.FX, effect = e))
            }
        }
    }

    private fun wftx() {
        val zero = object : Random() {
            override fun nextBits(bitCount: Int) = 0
        }
        val values = listOf(1 to "01", 0x0E to "64", 0x0F to "32", 0xFB to "03", 0x01 to "0102030405060708", 0x01 to "010203040506070809")
        for (pid in listOf(WftxFrame.DEFAULT_PID, 0xABCDEF)) for (seq in listOf(0, 255, 256)) for ((tag, v) in values) {
            case("wftx.encode", pid, seq, tag, v) { WftxFrame.encode(pid, seq, tag, hex(v), random = zero) }
        }
        for (k in listOf(2000, 2800, 2818, 2819, 4650, 6500, 7000)) case("wftx.cct_percent", k) { WftxFrame.cctPercent(k) }
        for (t in listOf("2E2A00", "2e2a00", " 2E2A00 ", "12345", "GGGGGG", "+12345", "-12345")) {
            case("wftx.pid_from_hex", t) { WftxFrame.pidFromHex(t) }
        }
        for (p in listOf(0, WftxFrame.DEFAULT_PID, -1, 0x1ABCDEF)) case("wftx.pid_to_hex", p) { WftxFrame.pidToHex(p) }
    }

    private fun zhiyun() {
        for (seq in listOf(0, 1, 65536)) {
            case("zhiyun.query_device_info", seq) { ZhiyunFrame.queryDeviceInfo(seq) }
            case("zhiyun.query_device_id", seq) { ZhiyunFrame.queryDeviceId(seq) }
        }
        for (c in listOf(ZhiyunFrame.CMD_BRIGHTNESS, ZhiyunFrame.CMD_TEMPERATURE)) {
            case("zhiyun.query", 7, c, 0x8003) { ZhiyunFrame.query(7, c, 0x8003) }
        }
        for (p in listOf(0.0, 50.5, 100.0, 33.333)) case("zhiyun.brightness", 9, 0x8003, p) { ZhiyunFrame.brightness(9, 0x8003, p) }
        for (k in listOf(2700, 5600, 6500)) case("zhiyun.temperature", 10, 0x8003, k) { ZhiyunFrame.temperature(10, 0x8003, k) }
        for (k in listOf(2000, 2649, 2650, 2750, 3150, 3250, 5649, 7000)) case("zhiyun.normalize_kelvin", k) { ZhiyunFrame.normalizeKelvin(k) }

        fun reply(seq: Int, cmd: Int, payload: ByteArray): ByteArray = ZhiyunFrame.encode(seq, cmd, payload).also {
            ZhiyunFrame.putLe16(it, 4, ZhiyunFrame.TYPE_REPLY)
            ZhiyunFrame.putLe16(it, it.size - 2, ZhiyunFrame.crc16(it, 4, it.size - 2))
        }
        val brightness = ByteArray(7).also {
            ZhiyunFrame.putLe16(it, 0, 0x8003)
            ZhiyunFrame.putFloatLe(it, 3, 42.5)
        }
        val temperature = ByteArray(5).also {
            ZhiyunFrame.putLe16(it, 0, 0x8003)
            ZhiyunFrame.putLe16(it, 3, 5600)
        }
        val badCrc = reply(5, ZhiyunFrame.CMD_DEVICE_ID, byteArrayOf(1, 2)).also { it[10] = 9 }
        val frames = listOf(
            reply(1, ZhiyunFrame.CMD_DEVICE_ID, byteArrayOf(0x03, 0x80.toByte())),
            reply(2, ZhiyunFrame.CMD_BRIGHTNESS, brightness),
            reply(3, ZhiyunFrame.CMD_TEMPERATURE, temperature),
            reply(4, ZhiyunFrame.CMD_DEVICE_INFO, "ZY\u0000 pl105 \u0000X".toByteArray(Charsets.ISO_8859_1)),
            ZhiyunFrame.temperature(6, 0x8003, 5600),
        )
        val stream = byteArrayOf(0, 0x24, 0x11) + frames[0] + badCrc + frames.drop(1).reduce { a, b -> a + b } +
            ZhiyunFrame.queryDeviceId(7).copyOf(5)
        for (split in listOf(0, 7, stream.size / 2, stream.size)) {
            val first = stream.copyOfRange(0, split)
            val second = stream.copyOfRange(split, stream.size)
            case("zhiyun.parse", first, second) {
                val (rest, parsed) = ZhiyunFrame.parse(first, second)
                render(rest) + "#" + parsed.joinToString("/") { "${it.type};${it.sequence};${it.command};${render(it.payload)}" }
            }
        }
        val parsed = ZhiyunFrame.parse(ByteArray(0), stream).second
        for (i in parsed.indices) case("zhiyun.read", stream, i) {
            val f = parsed[i]
            val bri = ZhiyunFrame.readBrightness(f, 0x8003)?.toFloat()?.toRawBits()
            "${ZhiyunFrame.readDeviceId(f)};${ZhiyunFrame.readDeviceInfo(f)};$bri;${ZhiyunFrame.readTemperature(f, 0x8003)}"
        }
    }
}
