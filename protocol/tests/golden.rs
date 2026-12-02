//! Replays every vector in `golden.txt` (written by the Kotlin `ProtocolGoldenTest`) against this crate.
//! Line format: `case|comma,separated,args|expected output`; `ERR` means the Kotlin code threw.

use lighthub_protocol::effect::EffectType;
use lighthub_protocol::nanlink::{NanlinkEffect, NanlinkProtocol, WandEffectSettings};
use lighthub_protocol::*;

trait Render {
    fn render(&self) -> String;
}

impl Render for [u8] {
    fn render(&self) -> String {
        hex(self)
    }
}
impl<const N: usize> Render for [u8; N] {
    fn render(&self) -> String {
        hex(self)
    }
}
impl Render for Vec<u8> {
    fn render(&self) -> String {
        hex(self)
    }
}
impl Render for i32 {
    fn render(&self) -> String {
        self.to_string()
    }
}
impl Render for String {
    fn render(&self) -> String {
        self.clone()
    }
}
impl Render for &str {
    fn render(&self) -> String {
        self.to_string()
    }
}
impl Render for bool {
    fn render(&self) -> String {
        (if *self { "1" } else { "0" }).to_string()
    }
}
impl Render for (i32, i32) {
    fn render(&self) -> String {
        format!("{};{}", self.0, self.1)
    }
}
impl<T: Render> Render for Option<T> {
    fn render(&self) -> String {
        self.as_ref().map_or("null".to_string(), Render::render)
    }
}
impl<T: Render> Render for Result<T> {
    fn render(&self) -> String {
        self.as_ref().map_or("ERR".to_string(), Render::render)
    }
}

fn unhex(s: &str) -> Vec<u8> {
    (0..s.len()).step_by(2).map(|i| u8::from_str_radix(&s[i..i + 2], 16).unwrap()).collect()
}

struct Args<'a>(Vec<&'a str>);

impl Args<'_> {
    fn i(&self, n: usize) -> i32 {
        self.0[n].parse().unwrap()
    }
    fn b(&self, n: usize) -> bool {
        self.0[n] == "1"
    }
    fn h(&self, n: usize) -> Vec<u8> {
        unhex(self.0[n])
    }
    fn s(&self, n: usize) -> &str {
        self.0[n]
    }
    fn c(&self, n: usize) -> char {
        self.0[n].chars().next().unwrap()
    }
    fn f(&self, n: usize) -> f64 {
        self.0[n].parse().unwrap()
    }
    fn addr(&self, n: usize) -> [u8; 3] {
        self.h(n).try_into().unwrap()
    }
    fn ints(&self, from: usize) -> Vec<i32> {
        (from..self.0.len()).map(|n| self.i(n)).collect()
    }
}

const UUIDS: [&str; 2] = ["00000000-0000-0012-0003-002006010000", "00000000-0000-0034-0000-00300a000000"];

fn ltf_snapshot() -> ltf::Snapshot {
    ltf::Snapshot { mode: 1, modsub: 2, brightness: 0, kelvin: 5600, hue: 300, saturation: 90, flashmod: 1, tnum: 2, freq: 3 }
}

fn custom_settings(name: &str) -> WandEffectSettings {
    use WandEffectSettings as W;
    let hues = vec![10, 20, 30, 40, 50, 60, 70];
    let sats = vec![1, 2, 3, 4, 5, 6, 7, 8];
    match name {
        "hue_loop" => W::HueLoop { hues: [30, 200], saturation: 55, seconds: 12, direction: 1, add_on: 0 },
        "flash" => W::Flash { color_mode: 2, kelvin: 3200, green_magenta: -7, hue: 270, saturation: 55, interval_ms: 1500, ratio: 30, pause: 0 },
        "pulse" => W::Pulse { color_mode: 2, kelvin: 3200, green_magenta: -7, hue: 270, saturation: 55, rate: 90 },
        "storm" => W::Storm { trigger: 2, kelvin: 3200, interval: (1, 9), flashes: (2, 4), pause: 0 },
        "police" => W::Police { color: 2, flashes: 3, speed: 70 },
        "tv" => W::Tv {
            color_mode: 2, kelvin: 3200, green_magenta: -7, hue: 270, saturation: 55,
            kelvin_offset: 300, hue_offset: 20, speed: 70, brightness: (10, 90),
        },
        "paparazzi" => W::Paparazzi { kelvin: 3200, green_magenta: -7, speed: 70 },
        "fire" => W::Fire {
            color_mode: 2, kelvin: 3200, green_magenta: -7, hue: 270, saturation: 55,
            kelvin_offset: 300, hue_offset: 20, speed: 70, brightness: (10, 90), flicker: 3,
        },
        "party" => W::Party { source: 3, count: 5, speed: 70, saturation: 55, hues, saturations: sats },
        "bad_bulb" => W::BadBulb { color_mode: 2, kelvin: 3200, green_magenta: -7, hue: 270, saturation: 55, intensity: 33, speed: 77 },
        "firework" => W::Firework {
            source: 3, count: 5, speed: 70, afterglow: 22, kelvin: 3200, green_magenta: -7,
            kelvin_offset: 300, saturation: 55, hues, saturations: sats,
        },
        "explosion" => W::Explosion { trigger: 2, color_mode: 2, kelvin: 3200, green_magenta: -7, hue: 270, saturation: 55, speed: 66, afterglow: 22 },
        _ => panic!("unknown settings {name}"),
    }
}

fn run(name: &str, a: &Args) -> String {
    match name {
        "gcsync.on" => gcsync::on(a.i(0), &a.addr(1), a.i(2)).render(),
        "gcsync.off" => gcsync::off(a.i(0), &a.addr(1), a.i(2)).render(),
        "gcsync.bind" => gcsync::bind(a.i(0), &a.addr(1), a.i(2)).render(),
        "gcsync.unbind" => gcsync::unbind(a.i(0), &a.addr(1), a.i(2)).render(),
        "gcsync.turbo" => gcsync::turbo(a.i(0), &a.addr(1), a.i(2)).render(),
        "gcsync.brightness" => gcsync::brightness(a.i(0), &a.addr(1), a.i(2), a.i(3)).render(),
        "gcsync.cct_step" => gcsync::cct_step(a.i(0)).render(),
        "gcsync.cct" => gcsync::cct(a.i(0), &a.addr(1), a.i(2), a.i(3)).render(),
        "gcsync.hsi" => gcsync::hsi(a.i(0), &a.addr(1), a.i(2), a.i(3), a.i(4), a.i(5)).render(),
        "gcsync.fx" => gcsync::fx(a.i(0), &a.addr(1), a.i(2), a.i(3), a.i(4), a.i(5)).render(),
        "gcsync.fx_color" => gcsync::fx_color(a.i(0), &a.addr(1), a.i(2), a.i(3), a.i(4), a.i(5)).render(),
        "gcsync.fan" => gcsync::fan(a.i(0), &a.addr(1), a.i(2), a.i(3)).render(),
        "gcsync.address_from_hex" => gcsync::address_from_hex(a.s(0)).render(),

        "godox.power" => godox::power(a.b(0)).render(),
        "godox.cct" => godox::cct(a.i(0), a.i(1), a.i(2), a.i(3)).render(),
        "godox.hsi" => godox::hsi(a.i(0), a.i(1), a.i(2), a.i(3)).render(),
        "godox.brightness_pair" => godox::brightness_pair(a.i(0), a.b(1)).render(),

        "jinbei.power" => jinbei::power(a.b(0)).render(),
        "jinbei.brightness" => jinbei::brightness(a.i(0)).render(),
        "jinbei.cct" => jinbei::cct(a.i(0)).render(),
        "jinbei.tint" => jinbei::tint(a.i(0)).render(),
        "jinbei.hsi" => jinbei::hsi(a.i(0), a.i(1)).render(),
        "jinbei.mode" => jinbei::mode(a.i(0)).render(),

        "lumin.power" => lumin::power(a.b(0)).render(),
        "lumin.cct" => lumin::cct(a.i(0), a.i(1)).render(),
        "lumin.hsi" => lumin::hsi(a.i(0), a.i(1)).render(),
        "lumin.brightness" => lumin::brightness(a.i(0), a.i(1)).render(),

        "viltrox.control" => viltrox::control(a.b(0), a.i(1), a.i(2), a.i(3)).render(),

        "nanlink.usr_command" => nanlink::usr_command(&a.h(0)).render(),
        "nanlink.from_uuid" => NanlinkProtocol::from_uuid(a.s(0))
            .map(|p| format!("{};{};{};{};{}", p.channel, p.light_type, p.device_id, p.version, p.wand_cct_mode().render()))
            .render(),
        "nanlink.settings" => custom_settings(a.s(0)).encode().render(),
        n if n.starts_with("nanlink.") && n != "nanlink.defaults" => {
            let p = NanlinkProtocol::from_uuid(UUIDS[a.i(0) as usize]).unwrap();
            let (roll, x) = (a.i(1), a.i(2));
            match n {
                "nanlink.brightness" => nanlink::brightness(roll, x, &p, nanlink::CCT),
                "nanlink.brightness_hsi" => nanlink::brightness(roll, x, &p, nanlink::HSI),
                "nanlink.cct" => nanlink::cct(roll, x, &p),
                "nanlink.tint" => nanlink::tint(roll, x, &p),
                "nanlink.cct_standard" => nanlink::cct_standard(roll, x, a.i(3), &p, a.i(4)),
                "nanlink.hsi" => nanlink::hsi(roll, x, a.i(3), a.i(4), &p),
                "nanlink.fade" => nanlink::fade(roll, x, a.i(3), &p),
                "nanlink.effect" => {
                    let e = NanlinkEffect::from_name(a.s(3)).unwrap();
                    nanlink::effect(roll, x, e, &WandEffectSettings::defaults(e), &p)
                }
                _ => panic!("unknown case {n}"),
            }
            .render()
        }

        "sidus.on_off" => sidus::on_off(a.b(0)).render(),
        "sidus.brightness" => sidus::brightness(a.i(0), a.i(1)).render(),
        "sidus.cct" => sidus::cct(a.i(0), a.i(1), a.i(2), a.i(3), a.i(4)).render(),
        "sidus.hsi" => sidus::hsi(a.i(0), a.i(1), a.i(2), a.i(3), a.i(4), a.i(5), a.i(6)).render(),
        "sidus.fan_speed" => sidus::fan_speed(a.i(0), a.i(1)).render(),
        "sidus.fan_query" => sidus::fan_query().render(),
        "sidus.sleep" => sidus::sleep(a.i(0)).render(),
        "sidus.standby" => sidus::standby(a.i(0)).render(),
        "sidus.effect_off" => sidus::effect_off().render(),
        "sidus.query" => sidus::query(a.i(0)).render(),
        "sidus.get_power" => sidus::get_power().render(),
        "sidus.types" => format!("{};{}", sidus::command_type(&a.h(0)), sidus::opera_type(&a.h(0))),

        "sjty.power" => sjty::power(a.b(0)).render(),
        "sjty.brightness" => sjty::brightness(a.i(0)).render(),
        "sjty.cct" => sjty::cct(a.i(0)).render(),
        "sjty.green_magenta" => sjty::green_magenta(a.i(0)).render(),
        "sjty.query" => sjty::query().render(),
        "sjty.build" => sjty::build(a.i(0), &a.ints(1)).render(),

        "ulanzi.query" => ulanzi::query().render(),
        "ulanzi.power" => ulanzi::power(a.b(0)).render(),
        "ulanzi.mode" => ulanzi::mode(a.i(0)).render(),
        "ulanzi.brightness" => ulanzi::brightness(a.i(0)).render(),
        "ulanzi.cct" => ulanzi::cct(a.i(0)).render(),
        "ulanzi.hsi" => ulanzi::hsi(a.i(0), a.i(1)).render(),
        "ulanzi.tint" => ulanzi::tint(a.i(0)).render(),
        "ulanzi.parse_status" => ulanzi::parse_status(&a.h(0))
            .map(|s| {
                [
                    s.power.render(), s.brightness.render(), s.kelvin.render(), s.hue.render(),
                    s.saturation.render(), s.effect_code.render(), s.supports_tint.render(), s.tint.render(),
                    s.min_kelvin.render(), s.max_kelvin.render(), s.brightness_max.render(), s.mode().render(),
                ]
                .join(";")
            })
            .render(),

        "yongnuo.query" => yongnuo::query().render(),
        "yongnuo.power" => yongnuo::power(a.i(0), a.b(1)).render(),
        "yongnuo.cct" => yongnuo::cct(a.i(0), a.i(1), a.i(2), a.i(3), a.b(4)).render(),
        "yongnuo.hsi" => yongnuo::hsi(a.i(0), a.i(1), a.i(2), a.i(3)).render(),
        "yongnuo.tint" => yongnuo::tint(a.i(0), a.i(1)).render(),
        "yongnuo.parse_status" => yongnuo::parse_status(&a.h(0)).map(|s| format!("{};{}", s.channel, s.product_code)).render(),

        "ltf.light" => ltf::light(a.i(0), a.i(1)).render(),
        "ltf.rgb_switch" => ltf::rgb_switch(a.i(0), a.i(1)).render(),
        "ltf.device_switch" => ltf::device_switch(a.i(0), a.i(1)).render(),
        "ltf.palette" => ltf::palette(a.i(0), a.i(1), a.i(2), a.i(3)).render(),
        "ltf.speed" => ltf::speed(a.i(0), a.i(1)).render(),
        "ltf.mic" => ltf::mic(a.i(0), a.i(1)).render(),
        "ltf.open" => ltf::open().render(),
        "ltf.close" => ltf::close().render(),
        "ltf.state_frame" => ltf::state_frame(a.i(0), a.i(1), a.i(2), a.i(3), a.i(4), a.i(5), a.i(6), a.i(7), a.i(8)).render(),
        "ltf.state_frame_snapshot" => {
            let s = ltf_snapshot();
            ltf::state_frame_snapshot(&s, if a.i(0) < 0 { s.mode } else { a.i(0) }).render()
        }
        "ltf.brightness_frame" => ltf::brightness_frame(&ltf_snapshot(), a.i(0), a.i(1)).render(),
        "ltf.parse" => ltf::parse(&a.h(0))
            .map(|s| {
                [s.mode, s.modsub, s.brightness, s.kelvin, s.hue, s.saturation, s.flashmod, s.tnum, s.freq]
                    .map(|v| v.to_string())
                    .join(";")
            })
            .render(),
        "ltf.effect_modsub" => ltf::effect_modsub(EffectType::from_name(a.s(0)).unwrap()).render(),
        "ltf.effect_from_modsub" => ltf::effect_from_modsub(a.i(0)).map(|e| e.name()).render(),

        "lyd.temperature" => lyd::temperature(a.i(0)).render(),
        "lyd.cct" | "lyd.hsi" | "lyd.fx" => {
            let state = match name {
                "lyd.cct" => lyd::State { power: a.b(4), brightness: a.i(3), mode: lyd::Mode::Cct, kelvin: a.i(2), ..Default::default() },
                "lyd.hsi" => lyd::State { brightness: a.i(4), mode: lyd::Mode::Hsi, hue: a.i(2), saturation: a.i(3), ..Default::default() },
                _ => lyd::State {
                    brightness: a.i(3),
                    mode: lyd::Mode::Fx,
                    effect: EffectType::from_name(a.s(2)).unwrap(),
                    ..Default::default()
                },
            };
            lyd::LydAddress::new(a.i(0), a.c(1)).and_then(|addr| lyd::encode(&addr, &state)).render()
        }

        "wftx.encode" => wftx::encode(a.i(0), a.i(1), a.i(2), &a.h(3), &wftx::PRODUCT_ID_9B7E, || 0).render(),
        "wftx.cct_percent" => wftx::cct_percent(a.i(0)).render(),
        "wftx.pid_from_hex" => wftx::pid_from_hex(a.s(0)).render(),
        "wftx.pid_to_hex" => wftx::pid_to_hex(a.i(0)).render(),

        "zhiyun.query_device_info" => zhiyun::query_device_info(a.i(0)).render(),
        "zhiyun.query_device_id" => zhiyun::query_device_id(a.i(0)).render(),
        "zhiyun.query" => zhiyun::query(a.i(0), a.i(1), a.i(2)).render(),
        "zhiyun.brightness" => zhiyun::brightness(a.i(0), a.i(1), a.f(2)).render(),
        "zhiyun.temperature" => zhiyun::temperature(a.i(0), a.i(1), a.i(2)).render(),
        "zhiyun.normalize_kelvin" => zhiyun::normalize_kelvin(a.i(0)).render(),
        "zhiyun.parse" => {
            let (rest, frames) = zhiyun::parse(&a.h(0), &a.h(1));
            let frames: Vec<String> = frames
                .iter()
                .map(|f| format!("{};{};{};{}", f.frame_type, f.sequence, f.command, hex(&f.payload)))
                .collect();
            format!("{}#{}", hex(&rest), frames.join("/"))
        }
        "zhiyun.read" => {
            let frames = zhiyun::parse(&[], &a.h(0)).1;
            let f = &frames[a.i(1) as usize];
            let bri = zhiyun::read_brightness(f, 0x8003).map(|v| (v as f32).to_bits() as i32);
            format!(
                "{};{};{};{}",
                zhiyun::read_device_id(f).render(),
                zhiyun::read_device_info(f).render(),
                bri.render(),
                zhiyun::read_temperature(f, 0x8003).render(),
            )
        }

        "catalog.of" => catalog::of(a.s(0)).iter().map(option).collect::<Vec<_>>().join("/"),
        "catalog.single" => catalog::single(a.s(0)).as_ref().map(option).render(),
        "catalog.lyd_mode2" => catalog::lyd_mode2().iter().map(option).collect::<Vec<_>>().join("/"),
        "catalog.default_lyd_mode2" => option(&catalog::default_lyd_mode2()),

        "godox.products" => godox::PRODUCTS.iter().map(godox_product).collect::<Vec<_>>().join("/"),
        "godox.fallback" => godox_product(&godox::FALLBACK),
        "godox.by_radio_id" => nullable(a.s(0)).and_then(godox::product_by_radio_id).as_ref().map(godox_product).render(),
        "godox.by_model" => nullable(a.s(0)).and_then(godox::product_by_model).as_ref().map(godox_product).render(),
        "godox.resolve" => godox_product(&godox::resolve_product(nullable(a.s(0)), nullable(a.s(1)))),

        "gcsync.pacer" => {
            let mut p = pacer::FramePacer::new(a.i(0) as i64);
            a.s(1)
                .split(' ')
                .filter_map(|token| {
                    if token == "R" {
                        p.reset();
                        return None;
                    }
                    let (cmd, at) = token.split_once('@').unwrap();
                    let mut frame = [0u8; 16];
                    frame[pacer::CMD_INDEX] = cmd.parse::<i64>().unwrap() as u8;
                    Some(p.gap_before(&frame, at.parse().unwrap()).unwrap().to_string())
                })
                .collect::<Vec<_>>()
                .join(";")
        }
        "gcsync.pacer_short" => pacer::FramePacer::new(a.i(0) as i64).gap_before(&[0u8; 10], 0).map(|w| w as i32).render(),

        "nanlink.defaults" => {
            use nanlink::WandEffectSettings as W;
            let settings = W::defaults(NanlinkEffect::from_name(a.s(0)).unwrap());
            let extra = match &settings {
                W::Party { saturation, .. } | W::Firework { saturation, .. } => Some(*saturation),
                _ => None,
            };
            format!("{};{}", hex(&settings.encode()), extra.render())
        }

        _ => panic!("unknown case {name}"),
    }
}

/// "~" stands for a null argument.
fn nullable(s: &str) -> Option<&str> {
    (s != "~").then_some(s)
}

fn option(o: &catalog::ProductOption) -> String {
    let caps: Vec<&str> = o.capabilities.iter().map(|c| c.name()).collect();
    format!(
        "{};{};{};{};{};{}",
        o.model,
        o.detail,
        caps.join("+"),
        o.min_kelvin,
        o.max_kelvin,
        o.name_prefix.map(str::to_string).render(),
    )
}

fn godox_product(p: &godox::Product) -> String {
    [
        p.radio_id.to_string(),
        p.model.to_string(),
        p.min_kelvin.to_string(),
        p.max_kelvin.to_string(),
        p.min_tint.to_string(),
        p.max_tint.to_string(),
        p.supports_cct.render(),
        p.supports_color.render(),
        p.fractional_brightness.render(),
        p.supports_tint().render(),
        p.supports_brightness_only().render(),
    ]
    .join(";")
}

#[test]
fn rust_matches_kotlin_golden_vectors() {
    let golden = include_str!("golden.txt");
    let mut checked = 0;
    let mut failures = Vec::new();
    for line in golden.lines().filter(|l| !l.is_empty()) {
        let mut parts = line.splitn(3, '|');
        let (name, args, expected) = (parts.next().unwrap(), parts.next().unwrap(), parts.next().unwrap());
        let actual = run(name, &Args(args.split(',').collect()));
        checked += 1;
        if actual != expected {
            failures.push(format!("{name}|{args}\n  kotlin: {expected}\n  rust:   {actual}"));
        }
    }
    assert!(checked > 1900, "only {checked} vectors loaded");
    assert!(failures.is_empty(), "{} of {checked} vectors differ:\n{}", failures.len(), failures[..failures.len().min(20)].join("\n"));
}
