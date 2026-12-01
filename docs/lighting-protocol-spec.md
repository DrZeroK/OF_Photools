# 常亮灯整合控制 — 协议汇总

来源：对一加 12 上安装的官方 App 静态逆向（jadx / blutter / frida-dexdump）。
所有路径相对仓库根目录。标注「待真机验证」的条目尚未在实灯上抓包确认。

## 0. 品牌 → 协议 → App 映射

| 灯 | 官方 App | 链路 | 协议族 | 逆向目录 |
|---|---|---|---|---|
| GC150 / GC30 / GCA30C | GCSync (INKEE) 1.0.5 | BLE 广播（手机做 Peripheral） | 自定义 manufacturer data | `reverse/blutter_gcsync/asm/gcsync/` |
| 轻装时代 150W | **LEDLYD 2.0.15**（uni-app, `uni.UNI6FB700B`） | BLE GATT FFF0 | **0xAA 帧 / 10 字节状态帧**（见 §1.1） | `reverse/ltf_uni/` |
| BSC Link 灯（BF/BSC 名） | BSC Link 1.0.23（`com.sjty.bs_lamp1`） | BLE GATT FFF0 | CC 帧（见 §1.2） | `reverse/jadx/ledlyd/` |
| 南光豌豆 | NANLINK 2.13.0 | FeasyMesh (SIG Mesh) + 串口 | Vendor opcode 0xC1 | `reverse/jadx/nanlink/` |
| 神牛常亮灯 | Godox Light 4.2.3 | SIG Mesh (Telink) / 直连 GATT | vendor opcode 0x0211F0 | `reverse/jadx/godox_light/` |
| amaran | amaran (Sidus Link) 1.0.80 | SIG Mesh (Telink) | vendor opcode 0x26 | `reverse/jadx/amaran_real14/` |
| 智能精灵 ELFIN | 智能精灵（`com.warpfuture.wfiot`），未逆向官方 | BLE 广播（手机发） | WFTX 24 字节 TLV 帧（实验，见 `reference-app-lightlink-6.0.1.md`） | 竞品 LightLink 6.0.1 |

纠正（2026-11-30）：手机上显示名 "LEDLYD" 的 App 是 uni-app `uni.UNI6FB700B`（v2.0.15），这才是轻装时代 150W 的控制端；`com.sjty.bs_lamp1` 的显示名是 "BSC Link"（v1.0.23），面向 BF/BSC 命名的灯。轻装时代 150W 的 BLE 名是 `LTF_MWRGB`（MAC 12:22:33:44:6A:D2），并不以 BF/BSC 开头。

神牛 X3 闪光灯没有蓝牙射频，无法通过刷固件加入 BLE Mesh；要联动 X3 需用 2.4G 触发器方案（CC2500）。

---

## 1.1 轻装时代 / LEDLYD（uni-app，`reverse/ltf_uni/`）

`assets/apps/__UNI__6FB700B/www/app-service.js` 内 `common/msg-helper.js` 与 `store/modules/bluetooth.js`。

- 设备：轻装时代 150W 为**双色温**（2700–6500K，100K 步进，无 RGB 彩色模式）。
- 设备名：Android 广播 `LTF_MWRGB` / `LYD_MWRGB`，iOS 为 `Bough_Systems` / `LYDBough_Systems`；App 扫描同时按服务 `FFF0` 过滤。
- GATT：Service `FFF0`；**Write `FFF3`**（write / write-no-response）；**Notify `FFF4`**（CCC 2902）。FFF1/FFF3 可写、FFF5 可写+notify、FFF2/FFF6 只读（实测这台 150W）。
- 状态帧（灯 → App 通知，也是 App → 灯的控制帧，10 字节，无头无校验）：
  `[mode, modsub, P, K, H_lo, H_hi, S, flashmod, Tnum, Freq]`
  - `mode`：0=关；1=色温页；2=HSI 页；3=特效页；4=APP 特效；5=特效详情（20 字节变体，前 10 字节含义不同）
  - `modsub` 1..24；`P` 亮度 0–100；`K` 色温/100（27 = 2700K，实测范围 25–99）；`H` 色相 16 位小端；`S` 饱和度 0–100；`flashmod/Tnum/Freq` 特效参数（默认 Tnum=100）。
  - 实测空闲广播：`01 01 01 1B 00 00 00 01 00 00`（色温页、亮度 1%、2700K）。
- 亮度帧（6 字节，带校验）：`AA 01 02 area brightness sum`，`area` 0=全局/1/2 分区，亮度 0–100，`sum = (0xAA + cmd + len + Σdata) & 0xFF`。例：亮度 50% → `AA 01 02 00 32 DF`；100% → `AA 01 02 00 64 11`。
- 开关/色温/色相：发状态帧本身（灯关时 `mode=0`，开时恢复 `mode=1/2`）。
- 其他带校验命令（`AA cmd len data… sum`）：`04` 调色板(area,r,g,b)、`08` DEVICE_SWITCH(area,val)、`09` RGB_SWITCH(area,val)、`0A` SET_PWM、`0B` OPEN_CODE、`0C` CLOSE_CODE、`02` 速度、`03` 固定模式、`07` 麦克风灵敏度、`06` 音乐模式（多帧，需匹配应答 `AA (cmd|0x80) len data 01 sum`）。
- 连接流程：`createBLEConnection` → 延迟 1.5s → 取服务/特征 → 订阅 `FFF4` → 灯开始周期广播状态帧；App 另会 `readBLECharacteristicValue(FFF4)` 一次。
- 灯的两种工作方式（官方 App 顶部按钮）：
  - **MODE1** = 蓝牙直连（本页协议，单灯 GATT 控制）。本项目 `LtfFrame` / `LtfDriver`，已真机验证。
  - **MODE2** = 遥控广播（`ibe` 原生插件把手机变成 iBeacon 发射端，带 CH 通道与 A–F 分组、可设指令发送间隔；进入该页会主动断开 GATT）。协议见 §1.1.1，本项目 `LydFrame` / `LydBroadcastDriver`。
- 特效：特效页仍是 10 字节状态帧，`mode=3`，`modsub` 选效果。官方 eff-picker 是 24 个效果
  （A1…H3 图标，Flash/Flash2/TV/Candle/Flame1/Flame2/Police/AMB/FireTruck/Strobe1-3/Chase1-3/
  Firework1-3/Club1-2/Romantic/Music/Wave1-2），网格槽位→modsub 映射
  `[1,2,3,6,10,11,7,8,9,12,13,14,4,15,5,16,17,18,19,20,21,22,23,24]`。
  轻装时代 150W（双色温）实测可用的 6 个：A-1 Flash=1、A-2 Flash Fast=2、A-3 TV Screen=3、
  D-1 StrobeLight1=12、D-2 StrobeLight2=13、D-3 StrobeLight3=14。
  亮度滑块在三个页面统一走 `AA 01 02 …` 亮度帧。
- 其他命令（`AA cmd len data… sum`，已实现编解码、UI 暂未用）：`02` 速度、`04` 调色板(area,r,g,b)、`07` 麦克风灵敏度、`08` DEVICE_SWITCH、`09` RGB_SWITCH、`0A` SET_PWM、`0B` OPEN、`0C` CLOSE。
- 亮度/色温/色相从状态帧回读；本项目 `LtfFrame`/`LtfDriver` 已按此实现并经真机验证（连接、开关、亮度、色温、色彩/特效页签与常见预设）。

### 1.1.1 MODE2 遥控广播（`LydFrame` / `LydBroadcastDriver`）

**逆向来源**：竞品「片场灯光台」1.0.20 / 1.0.22 的 `assets/lyd.js`（`encode`）+
Java 层 `LightingBluetoothBridge.lydBroadcast` / `validLydFrame`。1.0.20→1.0.22 两版 `lyd.js`
完全一致（对方长期在用的稳定协议）；JS 编码与 native 校验（正则 `0215faa5...[0-9a-f]{18}`、
`(major & 7) >= 6` 判非法）互相印证。2026-12-01 已用 root 三星平板 `btsnoop_hci.log`
抓本项目自研 App 发出的 `LE Set Extended Advertising Data (0x2037)` 命令完成真机复核
（见本节末尾「真机验证」）。

与 MODE1 完全不同：MODE2 不扫描、不配对、不建 GATT 连接，手机直接以
Manufacturer ID `0xFFFF` 广播 23 字节厂商数据，灯按 CH 频道 + 分组匹配。添加设备时
**只需要填 CH（1..100）和 Gr（A..F）**，同频道同组的灯一起响应。

帧布局（全大端）：

```
偏移  长度  内容
0     14    固定头 02 15 FA A5 00 00 11 11 AB CD 01 23 BE 89
14    4     CH 频道，uint32，1..100
18    2     major，uint16
20    2     minor，uint16
22    1     P 亮度 0..100；关灯 / 黑场时恒为 0
```

`major` 低 3 位恒为分组下标（`A`=0 .. `F`=5），native 用 `(major & 7) >= 6` 校验：

| 模式 | major | minor |
|---|---|---|
| CCT（色温） | `group` | `(K/100)*512`，K 按 100K 取整并钳到 2500..9900 |
| HSI（彩色） | `0x8000 + (S<<8) + group` | 色相 `H` 0..360 |
| FX（特效） | `effectId*8 + group` | `0` |

`effectId` 就是竞品 `lyd.js` 里 24 个特效数组的下标 +1，与本项目
`LtfFrame.effectModsub` 恰好一一对应：Flash=1、Flash2=2、TV=3、Strobe1/2/3=12/13/14。

实抓黄金样本（用 Node 直接跑竞品 `lyd.js` 的 `encode` 产出，已固化为 `LydFrameTest` 单测）：

```
CCT  CH12 A 5600K 100%   0215faa500001111abcd0123be890000000c0000700064
CCT  CH12 A 2700K 关灯   0215faa500001111abcd0123be890000000c0000360000
CCT  CH100 F 9900K 50%   0215faa500001111abcd0123be89000000640005c60032
HSI  CH3 C H180 S75 50%  0215faa500001111abcd0123be8900000003cb0200b432
FX   CH7 B Flash 80%     0215faa500001111abcd0123be89000000070009000050
FX   CH1 D Strobe1 100%  0215faa500001111abcd0123be89000000010063000064
```

关键性质：**这是全量状态帧，不是命令帧**。每次广播都带着电源 / 亮度 / 模式 / 颜色的
完整目标状态，灯靠持续收到同一帧维持状态。因此驱动每次状态变化都要重编码整帧，
且广播要持续一小段时间（本项目 `HOLD_MILLIS = 1600`，对应竞品 `replayWindowMs`），
连续调节时窗口自动续期。竞品还用「差异驱动 + 350ms 重放 + 指数退避」保证可靠性，
本项目暂用 `AdvertisingSet` 热更新 + 100ms 间隔由控制器自动重发覆盖。

广播参数（竞品 `startBroadcast`）：legacy、`ADVERTISE_MODE_LOW_LATENCY`、`TX_POWER_HIGH`、
`connectable=true`、单次 250ms burst；本项目用 `AdvertisingSet` + 100ms 间隔
（`ADV_INTERVAL_UNITS = 160`）+ `TX_POWER_HIGH`，与影器广播同一套机制。

**真机验证（2026-12-01，root 三星 Tab S7 FE 跑自研 App，读自身 `btsnoop_hci.log` 的 0x2037 命令）**：
添加 `CH07-A` MODE2 设备 → 进控制页 → 点电源 / 色温预设 / 常用颜色 / 特效，
每次操作都抓到一条 `LE Set Extended Advertising Data`，AD 结构恒为
`02 01 02 | 1A FF FF FF | <23 字节帧>`（`0x1A`=26 长度、`0xFF`=manufacturer、`FF FF`=company 0xFFFF）：

```
点击操作                完整厂商数据（去 AD 头后 23 字节）
电源（默认 CCT 5600K 100%）  0215faa500001111abcd0123be89000000070000700064
色温预设 2700K                0215faa500001111abcd0123be89000000070000360064
色温预设 6500K                0215faa500001111abcd0123be89000000070000820064
特效 A-1 Flash               0215faa500001111abcd0123be89000000070008000064
特效 D-1 StrobeLight1         0215faa500001111abcd0123be89000000070060000064
常用颜色 蓝（H240 S100）      0215faa500001111abcd0123be8900000007e40000f064
常用颜色 绿（H120 S100）      0215faa500001111abcd0123be8900000007e400007864
```

逐条与上方竞品黄金向量对齐：CCT `minor=(K/100)*512`（56→7000、27→3600、65→8200）、
FX `major=effectId*8+group`（A 组 Flash=8、Strobe1=96，对应竞品 B 组 9 / D 组 99）、
HSI `major=0x8000+(100<<8)+0=E400`、`minor=H`（240→00F0、120→0078），
CH 恒为 `00000007`。CCT / HSI / FX 三种编码全部真机通过，`DriverFactory` 按
`lydAddress` 分流到 `LydBroadcastDriver` 亦已确认。

**型号与帧无关**：MODE2 控制页右上角三点菜单可切换灯型（`ProductCatalog.lydMode2()`，
`Mi150（双色温）` / `其它 LTF / LYD 灯具`）。型号只改变 App 开放的控制项（彩色 / 特效）
与色温范围（2700–6500K 或 2500–9900K），**CH、分组和 23 字节帧完全不变**；切换后
只重建该设备的 driver，其它灯的连接不受影响，型号持久化在 `lighthub_devices` 的
`model` 字段。真机复核：切到 Mi150 后彩色 / 特效页签消失、色温起点变 2700K，
再点 2700K 预设仍发出 `…00000007 0000 3600 64`。

> 注意：本次验证的是「手机发出的帧字节正确」，**灯的物理响应尚未验证**——
> 需要把 LTF 灯切到 MODE2、CH/Gr 与 App 一致后观察灯是否跟随，见 §7 待办。

## 1.2 BSC Link（`com.sjty.bs_lamp1`，旧版）

`reverse/jadx/ledlyd/sources/com/sjty/bs_lamp1/ble/SjtyBleDevice.java`, `SendData.java`

- 扫描：按名字包含 `BF` / `BSC`（`SjtyBleDevice.BLE_NAME_WARM_COOL`）。
- GATT：Service `FFF0`，Notify `FFF1`，Write `FFF2`（write no response），MTU 40，每帧发两次间隔 100ms，无握手。
- 帧：`CC cmd + 8 字节参数(不足补 0) + FF`，共 11 字节，无 CRC。
- 命令：`F1` 开关(1/0) `F2` 风扇 `F3` 亮度(0-100) `F4` CCT(progress/100) `F5` GM(progress+50) `F6` RGB `F7` FX1 `F8` FX2 `F9` 速度 `FA` HSL `FB` YW `FC` 节律 `FD` 查询 `FE` 页面。

## 2. GCSync（INKEE GC 系列）

**已真机验证（2026-11-30，GC30 + 官方 App 3.x，三星 Tab S7 FE root 抓 `btsnoop_hci.log`）。**

> **开关命令字纠正（2026-12-01）**：早期依据 `marks.txt` 的人工标注写成 `41`=关 / `42`=开，
> 该标注把两次点击记反了（当时只对齐了「帧 ↔ 时刻」，未核对 UI 上开关的实际状态）。
> 用一加 12 做受控空口抓包、每次点击后读取开关实际状态复核：
> - 官方原厂 App `com.inkee.gcsync`：`ON → 41`、`OFF → 42`（4 次交替共 33 帧，`seq` 03→06）
> - 片场灯光台 1.0.22：`OFF → 42`，源码 `power ? 0x41 : 0x42` 亦为 开=41 / 关=42
>
> 两者一致，故 **开 = `41`、关 = `42`**。`GcsyncFrame` 与单测已按此修正。

旧版 2.x 的 24 字节帧（见 `reverse/blutter_gcsync/.../sk_remote_controller.dart`）已经作废，3.x 改成了 16 字节：
`FE DA 7E CA` → `7F 6D 3F 65`（整体右移 1 bit 的新常量），版本 `05` → `06`，`addr[6]` → `addr[3]`。

### 2.1 帧格式（16 字节，厂商 ID `0x004E`）

```
7F 6D 3F 65 | seq | 06 | addr[3] | group | cmd | params[5]
 ↑固定头      ↑自增  ↑版本    ↑3 字节地址   ↑组号   ↑命令  ↑00 | mode | v1 | v2 | v3
```

- `seq`：每条命令自增，App 重启后从 `01` 重新开始；同一帧在广播里重复发多次，seq 不变。
- `addr[3]`：**绑定阶段由手机分配给灯的地址**，官方 App 实测 `49 70 01`。片场灯光台按
  `[controllerId 低, controllerId 高, sceneId]` 解释（2 字节小端控制器 ID + 场景号），
  例如 `49 1B 01` = ctrlId `0x1B49` / scene `1`，后面的 `group` 是组号；
  本项目把 3 字节整体存为 `address`，字节布局与之一致。
- `group`：`01` = 总控（设备列表页的总开关），`02` = 单灯默认组，绑定帧用 `FE` 表示不限组。
- `params[1]` 是模式：`01` 白光/HSI、`03` 特效（白光组 / 彩色组警车心跳）、`04` 彩色组 HSI 类特效。
  早期把 `B0 00 04 15 00 64` 记成「切到 HSI 页的补帧」，2026-12-01 真机确认它其实是**彩色组 21 号 HSI 特效帧**（见 §2.2.1）。

### 2.2 命令表（每条都对应一个抓包样本，单测里逐字节比对）

| cmd | 含义 | params（16 进制，抓包原文） |
| --- | --- | --- |
| `10` | 绑定 | 目标地址 `FF FF FF` + group `FE`，params = `addr[3]` + `group` + `00` |
| `11` | 解绑 | 真机抓包确认：`... FE 11 49 70 01 02 00`，参数与绑定对称 |
| `41` | **开** | `00 01 01 00 00` |
| `42` | **关** | `00 01 01 00 00` |
| `43` | 亮度 | `00 01 00 V 00`，V = 0..100（抓包：10% → `0A`、99% → `63`、100% → `64`） |
| `46` | 色温 | `00 01 V 00 00`，V = (K-2700)/38，2700K → `00`、6500K → `64` |
| `4A` | HSI | `Hhi 01 Hlo S I`（抓包：H=3°、S=73%、I=0% → `00 01 03 49 00`；H≥256° 高字节进 `params[0]`，按 LightLink 6.0.1 已实现，待真机抓 300° 复核） |
| `A0` | 白光组特效 M1..M12 | `00 03 IDX BRI SPEED`，IDX = 1..12（9 → `09`、10 → `0A`，BRI=99、SPEED=100） |
| `B0` | 彩色组特效 M21..M24（仅彩色灯） | `00 MODE IDX BRI SPEED`；IDX = 21..24（`15`..`18`），21/22 用 MODE `04`，23/24 用 MODE `03` |
| `A1` | Turbo | `00 01 01 00 00` |
| `A2` | 风扇 | `00 01 05 00 00` 自动 / `00 01 06 00 00` 手动 |

实抓样本（可直接当测试向量）：

```
开       7F6D3F65 12 06 497001 02 41 00 01 01 00 00
关       7F6D3F65 13 06 497001 02 42 00 01 01 00 00
色温2700 7F6D3F65 14 06 497001 02 46 00 01 00 00 00
色温6500 7F6D3F65 16 06 497001 02 46 00 01 64 00 00
亮度99   7F6D3F65 1B 06 497001 02 43 00 01 00 63 00
HSI      7F6D3F65 1D 06 497001 02 4A 00 01 03 49 00
特效10   7F6D3F65 1E 06 497001 02 A0 00 03 0A 63 64
特效9    7F6D3F65 1F 06 497001 02 A0 00 03 09 63 64
彩21平板 7F6D3F65 02 06 497001 02 B0 00 04 15 00 64   ← 21 HSI 循环，BRI=0 SPEED=100
彩21手机 7F6D3F65 02 06 491B01 04 B0 CE 04 15 18 56   ← 首字节 CE 是 HSI 类特效带的色相值
彩23手机 7F6D3F65 04 06 491B01 04 B0 00 03 17 0A 00   ← 23 警车，BRI=10 SPEED=0
Turbo    7F6D3F65 24 06 497001 02 A1 00 01 01 00 00
总控开   7F6D3F65 01 06 497001 01 41 00 01 01 00 00
绑定     7F6D3F65 02 06 FFFFFF FE 10 4970010200
解绑     7F6D3F65 03 06 FFFFFF FE 11 4970010200
```

### 2.2.1 特效清单与灯型分界（2026-12-01 一加 12 官方 App 真机查看 + 空口抓包）

官方 App 的 FX 页共 **16 个**特效，Flutter 资源为
`assets/icons/lighting_effects_01..12.png` + `lighting_effects_21..24.png`。
网格按屏宽排 5 列（手机 5+5+5+1）或 6 列（平板 6+6+4），但顺序固定：

| 组 | 官方编号 | 帧 | 图标（按行优先） |
| --- | --- | --- | --- |
| 白光组 M1..M12 | `01..12` | `A0 00 03 IDX BRI SPEED` | 常亮 · 火花 3/2/7 · 闪电 3/2/1 · 电视 · 坏灯泡 · SOS · 狗仔闪光 · 警报灯 |
| 彩色组 M21..M24 | `21..24` | `B0 00 MODE IDX BRI SPEED` | HSI 循环 · 循环 · 警车（唯一彩色图标）· 心跳 |

**双色温 / 单色温灯只支持到 M12；彩色灯开放全部 16 个。** 本项目用 `Capability.HSI` 区分灯型，
`LightDevice.availableEffects()` 对无 HSI 的影器灯只返回前 12 个。

彩色组与白光组是**两条独立命令**：点 09 → `A0 ... 09 ...`；点 21 → `B0 ... 15 ...`；
点 23 → `B0 ... 17 ...`，每次动作 `seq` 只递增 1（01→02→03→04），中间没有额外的 A0 帧。
以前文档记的「`B0` 未解释 / 切 HSI 页的补帧」就是它。
`B0 CE 04 15 18 56` 的首字节 `CE` 是 HSI 类特效附带的色相值，平板同一次动作抓到的是 `00`；
本项目统一按 `00` 下发，亮度 / 速度由界面给定（`GcsyncFrame.fxColor()`）。
彩色组 22 / 24 未单独抓到帧，按同类推断（22 随 21 用 MODE `04`，24 随 23 用 MODE `03`），
待真机点一次复核。

### 2.3 广播参数（`LE Set Extended Advertising *`）

- 用的是**扩展广播 API + legacy PDU**（`0x2036` 的 events = `0x0013`：connectable + scannable + legacy）。
- 间隔 `0x00A0`~`0x00D2`（100~131.25ms），信道图 `07`，own address type = `01`（random）。
- 每次发命令都先 `LE Set Advertising Set Random Address`（`0x2035`）换一个随机地址，再 `0x2037` 写数据、`0x2039` 开启；旧帧则被关闭。
- 2026-12-01 空口复核：常规开关帧约持续 **5 秒**后自行停止（每次动作 `seq+1`、换随机地址），并非无限占据；「一直重复到下一帧替换 / 连续 30s」主要出现在绑定帧等特殊场景。这也是「点一下发一下」体感正确的原因，真正决定绑定成败的是 `0x00A0`（100ms）间隔而非持续时长。
- 广播数据 = `02 01 02`（Flags）+ `13 FF 4E 00` + 16 字节帧 = 23 字节；加上 Flags 的 3 字节刚好仍在 legacy 31 字节上限内，所以**不能**再加设备名或 TxPower，否则 `DATA_TOO_LARGE` 直接启动失败。

### 2.4 绑定流程

1. 灯通电后有 **10 秒配对窗口**（官方 App 提示原文：“请在设备通电10秒内点击配对或者清除按钮”）。
2. 手机连续广播 `addr=FF FF FF / group=FE / cmd=10`，params 里带要写入的 `addr[3] + group`。
3. 配对成功后**灯屏幕上会出现手机图标**，控制时图标闪烁；输出无回读，App 无法确认，只能靠人眼看灯。
4. 控制失效就重复一次（灯断电重上电 + 再点配对）。

`addr[3]` 由 App 侧生成后写进灯里，因此本 App 可以自选（建议首次使用时随机生成并存档，全网灯共用同一组）。

### 2.5 App 侧时序与切页（2026-12-01 两个真机缺陷的记录）

影器是单向广播，没有「当前页面」这种可读状态，App 必须自己保证「界面切到哪儿，灯就在哪儿」。踩过两个坑：

1. **切页要补帧，且「常亮」是白光组 M1。**
   从特效页切回色温页，只改界面 tab 是不够的 —— 单独发 `46`（色温）或 `43`（亮度）只是改参数，
   灯照旧跑特效。官方 App 里「常亮」本身就是特效网格的第 1 个图标，所以回常亮发的是一帧
   `A0 00 03 01 BRI CCT档位`（`GcsyncDriver.setMode(LightMode.CCT)`），一次把亮度 + 色温带回白光输出。
   `setCct` / `setHsi` 也要顺手把 `LightState.mode` 改回 `CCT` / `HSI`，否则 tab 和灯的真实状态会永远对不上。

2. **同一时刻只能有一个 legacy 广播集，且 `stopAdvertisingSet` 是异步的。**
   添加设备页原本每次点「测试开灯 / 关灯」都 `new` 一个 `GcsyncDriver`，即又建一个广播集。
   配对广播还挂着时系统会直接拒绝第二个 legacy 集合（`ADVERTISE_FAILED_ALREADY_STARTED`），
   这一帧根本不上空口，界面却照样提示「已发帧」。现象很有迷惑性：**测试关灯完全没反应，
   测试开灯看着正常** —— 因为灯刚上电本来就是亮的。
   现在配对广播与测试帧共用同一个驱动 / 同一个广播集，停广播后要等 `onAdvertisingSetStopped`
   回调再开新集合（`bindStopAndWait()`）；一次性测试帧的广播窗口也从 1.2 秒拉到 2.5 秒
   （官方 App 的开关帧在空中待约 5 秒）。

3. **界面不能显示「在线 / 离线」。**
   灯不回任何 ACK 或状态包，手机这边唯一知道的是「广播集有没有在跑」，跟灯的死活无关 ——
   把灯电源拔掉，App 照样能一路显示「已连接」并继续发帧。所以 `LightDevice.hasStateFeedback`
   对影器（以及同为单向 iBeacon 遥控的 LTF MODE2）返回 false，界面据此：
   - 首页卡片不画连接图标，菜单里不提供「连接 / 断开」；
   - 详情页顶部只写「单向广播 · 型号」，不写「已连接 / 已断开」；
   - 控制区不随连接状态置灰（手机任何时候都能发帧），发帧前用 `LightDriver.ensureReady()`
     补一次 `connect()`（它只做「校验蓝牙 + 拿 advertiser」，不建链路）。
   代价是亮度 / 开关只能乐观更新：App 显示的是「最后一次发出去的值」，不是灯的真实输出。
   要显示真实状态只能靠反向解析，协议里没有这个通道。

4. **连发多条命令只有最后一帧上空口（2026-12-01 快捷操作缺陷）。**
   影器是「一条命令一帧」的协议，和 MODE2 的全量状态帧不同：`setBrightness` → `setCct`
   之间只隔了几毫秒，两次 `setAdvertisingData` 热更新挤在同一个广播周期（100~131ms）里，
   亮度帧一次都没发出去就被色温帧替换。用户看到的现象是「快捷操作只改了色温，亮度完全没反应」，
   而单独拖亮度滑杆反而是好的（只有一帧）。
   现在两条路一起解决：`GcsyncDriver.applySettings()` 把亮度 + 色温并进白光组 M1 那一帧
   （官方「常亮」本来就是 `A0 00 03 01 BRI CCT`），剩下真正需要分开发的命令交给
   `FramePacer` 排节奏 —— 不同命令之间隔 `FRAME_AIR_MILLIS = 600ms`（≈5 次重发），
   同一命令的连续帧（拖动亮度）直通不排队。
   另外一加 12 实测（同日）两台影器可以各自跑一个 `AdvertisingSet` 同时广播（两次都是 status=0），
   所以一个动作里连发两台不需要额外错开；`startAdvertising` 仍保留
   `ADVERTISE_FAILED_ALREADY_STARTED` 的重试（控制器集合数因机型而异 + 停广播是异步的）。

5. **「先补一帧开灯」会让灯从 0% 先跳到最低档 4%（2026-12-01）。**
   上一条修完后，`applySettings()` 仍先发一帧 `41`（开灯）。`41` 的 params 是
   `00 01 01 00 00`，**不带亮度**，灯会按自己记住的亮度点亮；记忆值为 0 时被硬件夹到最低档
   **4%**，隔 600ms 才收到带目标亮度的 M1 帧 —— 于是灯在 0% 时点快捷操作会看到
   「0 → 4% → 目标值」两跳。灯本来就是亮的时 `41` 是空操作，所以这个缺陷只在 0% 时暴露。
   现在 `applySettings()` 不再单独发 `41`，只用一帧 M1 / 特效帧把「常亮 + 目标亮度」
   一起交出去（与官方 App 点 FX 图标每次只发一帧、`seq` 只 +1 的抓包一致）；
   只有不支持特效帧的机型才走「先开灯再补参数」的后备路径。

## 3. Godox Light（SIG Mesh）

`reverse/jadx/godox_light/sources/com/godox/agm/GodoxCommandApi.java`, `sdk/api/FDSMeshApi.java`, `ble/mesh/util/CRC8Util.java`

- Mesh Proxy `1828 / 2ADD / 2ADE`，Provisioning `1827`，company id `0x0211`，vendor model `0x0211`。
- Vendor opcode：发送 `0x0211F0`，响应 `0x0211F1`，Access payload 带 AppKey 加密。
- 直连 GATT：Service `FFF0`，Characteristic `FFF3`。NetKey/AppKey/provisioner 地址在 GodoxLight.db 的 CDB JSON。
- 不需要厂密钥：自己当 provisioner 建网，把 AppKey 绑到 vendor model `0x0211` 即可（Multi-brand 1.0.20 的做法）。

### 3.1 帧格式（8 字节，已按参考实现落地）

`cmd + 6 字节数据 + CRC-8/MAXIM（poly 0x8C，反向）`

| cmd | 含义 | 6 字节数据 |
| --- | --- | --- |
| `F0` | 色温 | `bri, K/100, (tint+50)&FF, 00, tint&FF, decimal` |
| `F1` | 彩色 | `bri, hue&FF, hue>>8, sat, 00, decimal` |
| `FE` | 开关 | `on?00:01, FF FF FF FF FF`（连发两次） |

- `bri` 0..100 整百分比，`decimal` 0.1% 位（只有带小数亮度的机型非 0）。亮度不单独成帧。
- `tint` −100..100 的绿品红偏移，+50 后写两遍（有符号字节）。
- 参考样本：`SL60IID 37% 5600K` → `F0 25 38 32 00 00 00 EC`；`关` → `FE 01 FF FF FF FF FF 48`。

### 3.2 型号识别

- 未入网广播名 `GD_LED`，产品码在厂商数据（AD `0xFF`）第 9、8 字节（形如 `0039` = SL60IID）。
- 入网后广播名即型号名；218 条型号表见 `app/.../driver/godox/GodoxProduct.kt`
  （色温范围、tint 范围、是否彩色、是否带小数亮度）。

## 4. NANLINK（南光）

`reverse/jadx/nanlink/sources/com/nanlink/nanbluetooth/feasy/FeasyMessageManger.java`, `nanlinksdk/nancmd/*`

- Feasycom FeasyMesh + Nordic Mesh SDK：Provisioning `1827`，Proxy `1828`。
- Vendor 消息：`VendorModelMessageUnacked(appKey, 0x11111111, 0x1111, opcode=0xC1, params)`。`CommandFactory` 对 Feasy 选择 `FeasyCommand`，原样转发命令字节。串口 `FA 55 … 0D 0A` 由另一路 `UsrCommand` 添加。
- `FeasyDeviceInfo` 从 Mesh UUID 解出通道。P24002 的设备配置为 `assets/002006.json`，与官方截图的 wand、CH 349 一致。全量帧中的通道为 `01 5D`。V1 快速帧在 `NanMessage.send` 中以模式字节替换通道，例如标准色温使用 `02 02`。
- wand 控制包括亮度 0–100%、色温 2700–7500 K（100 K 步进）、红绿平衡 −150 至 +150、HSI、2 秒亮度渐变开关和 12 个灯具特效。特效参数取自 `assets/002006.json`。
- 待验证：TEA 鉴权在 native 层（配对桥接时需要）。

### P24002 实机记录（2026-11-30）

一加 12 日志显示灯具已完成 SIG Mesh 入网，LightHub 当时没有本地 AppKey。灯具已占用索引 0，使用新建的索引 1 重试后，灯具返回 AppKey 写入和模型绑定成功。控制模型 `0x11111111` 位于元素 `0x0002`。

旧设备卡仍指向 `0x0001` 时，在「添加新设备 → 南光」扫描并对同一盏灯选择「继续配置」。LightHub 保留设备卡 ID，并把保存的单播地址更新为灯具当前地址。重启后已验证设备卡可直接连接。初版手机虽然发出了串口封装帧，实灯未响应。修订后手机日志确认已下发原始 Feasy 全量 CCT 和快速色温帧。

最终版在一加 12 上走查了白光、彩色和特效页。日志记录了 11% 亮度、4300 K、色轮和颜色循环对应的指令，最后切回标准白光。12 个特效的参数与官方设备配置逐项比对。修订版的实灯出光和相机取色仍需现场验收。

控制页使用「色温、彩色、特效」三个模式。亮度、红绿平衡、色相与饱和度滑条的配色来自官方控制器，色温滑条从官方截图取样。「拍照取色」进入独立的实时预览窗口，取样位置为画面中心的圆形十字准星。点击「应用取色」后才下发 HSI 指令，预览图像不落盘。

一加 12 已验证取色窗口显示实时 H/S 数值。退出后，系统相机服务确认 LightHub 已断开相机，活动客户端列表为空。

## 5. amaran / Sidus Link（SIG Mesh，vendor opcode 0x26）

从 360 加固包中 dump 出的真实代码：`reverse/jadx/amaran_real14/sources/com/sidus/link/libmesh/`

### 5.1 GATT / Mesh 常量

`core/ble/UUIDInfo.java`, `MeshConstants.java`, `core/ble/FastProvDataScanner.java`

- Provisioning `1827 / 2ADB / 2ADC`；Proxy `1828 / 2ADD / 2ADE`；OTA `00010203-...-1912 / 2B12`；SIDUS_FP `FF01/FF02`；配件 `7FD3/7FCB`。
- Company ID `529` (0x0211)，unprovisioned beacon 由 `FastProvDataScanner` 过滤。
- Group 地址 49152–49407（ALL_GROUP = 49152），node 地址 1–1023。
- Provisioner MAC `DC2C26000001`，名称 `ItonMeshProvisioner`，controller code `401J5`。
- 网络文件：`<filesDir>/<meshName>/network.json`（`libmesh/model/json/MeshStorageService.java`），含 netKey/appKey/节点/seq/IV。

### 5.2 发送路径

`libmesh/foundation/MeshMessageClient.java`, `coremesh/LightingClient.java`

- 所有控制都走 `MeshMessage`：AccessType APPLICATION（AppKey 加密），opcode `38`（单字节 `0x26`），TTL 7，不分段，responseOpcode -1，retry 0。
- Access payload = `0x26` + 10 字节 params。目的地址可为单播或 group 地址。
- 队列 200ms 一帧（`LightingClient` loop），溢出丢旧帧。
- 响应同样 opcode `0x26`，回 `onDataResponse(src, params)`。
- 查询 BLE 固件版本：opcode `51`，params `[07]`。

### 5.3 10 字节 payload 位布局

`libmesh/protocol/*Protocol.java`, `util/BinaryKit.java`

- byte0 = `sum(byte1..byte9) & 0xFF`
- byte9 bit0–6 = commandType，bit7 = operaType（1 写 / 0 读）
- 位偏移 p 落在 byte `p//8` 的 bit `p%8`（整体 LSB-first）
- 参考实现：`reverse/sidus_payload.py`

| 命令 | cmdType | 位布局（起始位:宽度） |
|---|---|---|
| HSI | 1 | 8:sleep(1) 28:cctHigh(1) 29:gmFlag(1) 30:gmHigh(1) 31:gm(7) 38:cct=K/50(8) 46:sat(7) 53:hue(9) 62:intensity(10) |
| CCT | 2 | 8:sleep(1) 42:cctHigh(1) 43:gmFlag(1) 44:gmHigh(1) 45:gm(7) 52:cct=K/10(10) 62:intensity(10) |
| GEL | 3 | 37:color(10) 47:type(4) 51:origin(1) 52:cct(10) 62:intensity(10) |
| RGBW | 4 | 12:intensity(10) 22:cwInt(10) 32:wwInt(10) 42:blue(10) 52:green(10) 62:red(10)（每通道 0–1000） |
| XY | 5 | 34:y(14) 48:x(14) 62:intensity(10) |
| SYSTEM_EFFECT | 7 | 64:effectType(8) |
| FAN_SPEED | 9 | 48:fixtureSpeed(16) 64:mode(8) |
| GET_POWER | 10 | 读：8:(1,24) 32:(0,24) 56:(0,16) |
| SLEEP | 12 | 64:mode(8) |
| BRIGHTNESS | 15 | 61:type(1: 0 绝对/1 比例) 62:intensity(10) |
| FACTORY_RESET | 27 | — |
| LIGHT_EFFECT_III(开关) | 33 | 56:color(3) 59:dir(3) 62:state(2, 1=开) 64:effectType=8(8) |
| SYSTEM_EFFECT_II | 34 | 64:effectType(8) |
| STAND_BY | 55 | 64:mode(8) |

- intensity 0–1000；cct 单位 K/10（HSI 为 K/50）；gm 0–200，100 为中间值；gmFlag=0 时 gm 以 10 为步进存 7 位，=1 时 gmHigh 表示 >100。
- 风扇 mode：0 手动 1 智能 2 MAX 3 关 4 高 5 中 6 低 7 静音。
- 特效 effectType（cmd 7）：0 Club 1 Paparazzi 2 Lightning 3 TV 4 Candle 5 Fire 6 Strobe 7 Explosion 8 FaultBulb 9 Pulsing 10 Welding 11 CopCar 12 ColorChase 13 Party 14 Fireworks 15 Off 16 IAmHere。
- 全部命令码见 `protocol/ProtocolConstant.java`（含 Belt/Pixel/Partition/Motion 等 60 余种）。

### 5.4 示例帧（Access payload，未加密）

```
ON                               26 E9 00 00 00 00 00 00 40 08 A1
OFF                              26 A9 00 00 00 00 00 00 00 08 A1
CCT 18% 5600K GM100              26 14 01 00 00 00 40 01 23 2D 82
CCT 100% 3200K GM150(flag1)      26 EF 01 00 00 00 58 06 14 FA 82
HSI 50% H120 S80 5600K           26 3E 01 00 00 00 1C 14 0F 7D 81
BRIGHT 75%                       26 CA 00 00 00 00 00 00 80 BB 8F
FAN HIGH                         26 8D 00 00 00 00 00 00 00 04 89
SLEEP 1                          26 8D 00 00 00 00 00 00 00 01 8C
EFFECT OFF                       26 96 00 00 00 00 00 00 00 0F 87
GET POWER (read)                 26 0B 01 00 00 00 00 00 00 00 0A
```

### 5.5 快速配网检查

`BLEMeshProvisionClient.java`, `protocol/CheckFastProvProtocol.java`：收到 opcode 0x26 且 commandType 127 的上报时，用 `netKey[0..8) + mac[6] + nid[2]` 组成 16 字节做校验。

### 5.6 整合 App 接入要点

- 需要目标 Mesh 的 netKey/appKey/IV/seq：从官方 App 的 `network.json` 导入（需 root 或 allowBackup），或用自己的 App 重新 provision 灯。
- 官方 App 无需 SIG 标准 Generic OnOff，全部走 vendor opcode 0x26；标准 Mesh 库（Nordic / Meshlib）可实现 Proxy 连接与加密，再自定义 vendor message 发送。

---

## 6. 整合 App（LightHub）架构

代码在 `app/`，Kotlin + Jetpack Compose，minSdk 26。

```
com.zerok.lighthub
 ├─ core/model        Brand / Capability / LightState / LightDevice(+LydAddress) / ConnectionState
 ├─ core/driver       LightDriver 接口、BaseLightDriver、DriverFactory
 ├─ ble               BleClient（扫描 + 协程化 GATT）、BlePermissions
 ├─ mesh              MeshTransport 接口、MeshNetworkConfig、MeshCredentialsProvider（当前为占位实现）
 ├─ driver/gcsync     GcsyncFrame（广播 payload）+ GcsyncDriver（BluetoothLeAdvertiser）
 ├─ driver/ltf        MODE1：LtfFrame（0xAA 帧 + 10B 状态帧）+ LtfDriver（FFF3/FFF4，已真机验证）
 │                    MODE2：LydFrame（23B iBeacon 帧）+ LydBroadcastDriver（0xFFFF 广播，发帧已真机复核）
 ├─ driver/sjty       SjtyFrame（CC..FF）+ SjtyDriver（BSC Link，FFF0/FFF2）
 ├─ driver/elfin      WftxFrame（24B WFTX 帧）+ ElfinBroadcastDriver（UUID128 + ServiceData 广播，未真机验证）
 ├─ driver/sidus      SidusPayload（0x26 + 10B）+ SidusMeshDriver
 ├─ driver/godox      GodoxFrame（V2/V3 + CRC8）+ GodoxMeshDriver
 ├─ driver/nanlink    NanlinkCmd（亮度/色温）+ NanlinkMeshDriver（Nordic SIG Mesh）
 └─ data              DeviceCatalog（设备清单，需填 address / meshAddress）、DeviceRepository
```

构建（本机需用 Android Studio 自带 JBR 25）：

```
cd app
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

接入真机：在 `DeviceCatalog` 填 `address`（GCSync 的 6 位 hex 地址）或 `meshAddress`，
Mesh 品牌还需实现 `MeshTransport`（Nordic Android BLE-Mesh 或 Telink 栈）和 `MeshCredentialsProvider`
（导入 network.json / GodoxLight.db）。BLE 直连品牌（LTF / SJTY）留空地址即按设备名扫描。

轻装时代 150W 已真机验证：`LTF_MWRGB` / MAC `12:22:33:44:6A:D2`，连接、开关、亮度、色温、状态回显均正常
（2026-11-30，一加 12）。注意该灯同一时间只接受一个中心连接，官方 LEDLYD App 在用时本 App 扫不到它。

## 7. 未解决问题

1. GCSync：`B0` 彩色组特效已确认为 21..24（§2.2.1）；彩色组 22 / 24 的 MODE 仍按同类推断，待真机点一次复核；`11` 解绑帧在灯上电 10 秒窗口内的实际效果、自选 `addr[3]` 绑定是否被灯接受 → 待真机验证。
2. NANLINK TEA 鉴权细节（native）。
3. 各品牌灯型能力表（哪些灯支持 HSI/CCT/GM/风扇）→ 从 VersionProtocol / 设备 DB 读取。
4. Mesh 密钥导入路径（Godox/NANLINK/amaran 均需 root 或重配网）。
5. amaran 部分命令（cmd 24/25/28/30 等）的解析类尚未逐个核对。
6. LTF MODE1：色温/亮度档位与灯的实际输出对应关系（K=kelvin/100、P=0..100）需用测光表校准；HSI/特效帧未验证。
7. LTF MODE2（§1.1.1）：**手机发帧已真机复核完成**（2026-12-01，CCT/HSI/FX 共 7 条帧与竞品黄金向量一致，见 §1.1.1）。剩余是把灯切到 MODE2、CH/Gr 与 App 一致后验证灯的物理响应；`LydFrameTest` 12 条黄金向量已锁死字节布局。

## 8. 工具与产物

- 工具：`reverse/tools/{blutter,FRIDA-DEXDump,BlackDex64.apk,frida-server-17.29.0-android-arm64}`，`reverse/venv312`（frida、frida-dexdump、bleak）。
- amaran 脱壳：`reverse/amaran_frida_dump/`（原始 dump）→ `reverse/amaran_fixed/`（修复 SHA-1/Adler32）→ jadx。
- LTF / LEDLYD uni-app：APK `reverse/apk/ltf-uni.apk` → 解包 `reverse/ltf_uni/assets/apps/__UNI__6FB700B/www/app-service.js`（JS 未混淆，协议在 `common/msg-helper.js` / `store/modules/bluetooth.js`）。
- 模拟器：AVD `amaran_unpack`（Android 12 google_apis arm64，emulator-5554，adb root 可用）。
- 真机：一加 12（PJD110），无线调试 `adb connect 192.168.5.9:44929`。
- GCSync 抓包机：三星 Tab S7 FE（SM-T733，Magisk root），无线调试 `adb connect 192.168.5.18:36069`（端口会变，用 `dns-sd -L adb-R52TA0205VL-VTJ1xa _adb-tls-connect._tcp local.` 重新解析）。
  - HCI 日志路径 `/data/log/bt/btsnoop_hci.log`；删过文件后必须 `killall com.android.bluetooth` 才会重新创建。
  - 取日志：`su -c 'cp /data/log/bt/btsnoop_hci.log /sdcard/b.log; chmod 666 /sdcard/b.log' && adb pull /sdcard/b.log`。
  - 解析：`python3 tools/gcsync_sniff.py <b.log> --marks marks.txt`（`gcsync_sniff.py` 负责拆 `0x2037` 广播数据、取 `0x004E` 厂商负载并按操作时间点标注）。
  - 官方 App 必须先给「附近设备」权限（`BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT`），否则界面在动、灯不动。
  - 界面坐标换算：本机 `wm size` 1600×2560，`uiautomator dump` 的 bounds 才是 input 可用坐标（截图经过缩放，不能直接量）。
- 竞品参考：`docs/reference-app-multibrand-1.0.20.md`（片场灯光台）、`docs/reference-app-lightlink-6.0.1.md`（LightLink：智能精灵 WFTX 广播协议、影器 HSI 色相高字节疑点）。
