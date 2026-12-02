# lighthub-protocol

灯控协议核心（Rust，`no_std` + `alloc`）：13 个品牌的帧编解码、型号表、广播帧节奏，以及手机 ↔ 小灯控台的通信协议。只管「参数 ↔ 字节」，不碰蓝牙。

| 目录 | 内容 |
| --- | --- |
| `src/` | 协议核心：各品牌一个模块；`catalog.rs` 型号表；`pacer.rs` 广播节奏；`console.rs` 灯控台协议（规格见 `docs/console-protocol.md`） |
| `ffi/` | UniFFI 绑定层（`lighthub-protocol-ffi`），给 Kotlin（以后也给 Swift）调用 |
| `capi/` | C 接口（`lighthub-protocol-capi`，静态库 + `include/lighthub_console.h`），目前只含灯控台协议，给 ESP32-S3 固件用 |
| `tests/golden.txt` | 2,062 条黄金向量，Kotlin 与 Rust 两边都按它校验 |

C 接口的冒烟测试（CI 也会跑）：

```bash
cargo build -p lighthub-protocol-capi
```

```bash
cc -std=c99 -I capi/include capi/tests/smoke.c target/debug/liblighthub_protocol_capi.a -o target/console-smoke
```

## 安卓怎么用到它

`app/app/build.gradle.kts` 在每次构建时自动完成：

1. `cargoBuildAndroid`：用 cargo-ndk 编出 `arm64-v8a` / `armeabi-v7a` 的 `liblighthub_protocol_ffi.so`，打进 APK；
2. `cargoBuildHost` + `uniffiBindings`：编一份本机动态库，从中生成 Kotlin 绑定（包名 `com.zerok.lighthub.protocol.ffi`）；
3. JVM 单测通过 `jna.library.path` 加载本机动态库，所以单测里的协议帧也走 Rust。

App 里的 `*Frame` 对象 API 不变，内部全部委托给 Rust（见 `driver/ProtocolCore.kt`）。

## 一次性环境准备

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi
```

```bash
cargo install cargo-ndk --version 4.1.2 --locked
```

再在 Android Studio 的 SDK Manager 里装 NDK `28.2.13676358`（与 `build.gradle.kts` 的 `ndkVersion` 一致）。

## 改协议之后

```bash
cargo test --workspace
```

如果是有意改变了帧字节：先改 Rust，再跑一次安卓单测，`ProtocolGoldenTest` 会把新向量写到
`app/app/build/protocol-golden.txt`，核对无误后拷贝覆盖 `tests/golden.txt`。
