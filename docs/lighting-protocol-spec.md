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
  - **MODE1** = 蓝牙直连（本页协议，单灯 GATT 控制）。
  - **MODE2** = 遥控广播（`ibe` 原生插件把手机变成 iBeacon 发射端，带 CH 通道与 A–F 分组、可设指令发送间隔；进入该页会主动断开 GATT）。此模式尚未逆向。
- 特效：特效页仍是 10 字节状态帧，`mode=3`，`modsub` 选效果。官方 eff-picker 是 24 个效果
  （A1…H3 图标，Flash/Flash2/TV/Candle/Flame1/Flame2/Police/AMB/FireTruck/Strobe1-3/Chase1-3/
  Firework1-3/Club1-2/Romantic/Music/Wave1-2），网格槽位→modsub 映射
  `[1,2,3,6,10,11,7,8,9,12,13,14,4,15,5,16,17,18,19,20,21,22,23,24]`。
  轻装时代 150W（双色温）实测可用的 6 个：A-1 Flash=1、A-2 Flash Fast=2、A-3 TV Screen=3、
  D-1 StrobeLight1=12、D-2 StrobeLight2=13、D-3 StrobeLight3=14。
  亮度滑块在三个页面统一走 `AA 01 02 …` 亮度帧。
- 其他命令（`AA cmd len data… sum`，已实现编解码、UI 暂未用）：`02` 速度、`04` 调色板(area,r,g,b)、`07` 麦克风灵敏度、`08` DEVICE_SWITCH、`09` RGB_SWITCH、`0A` SET_PWM、`0B` OPEN、`0C` CLOSE。
- 亮度/色温/色相从状态帧回读；本项目 `LtfFrame`/`LtfDriver` 已按此实现并经真机验证（连接、开关、亮度、色温、色彩/特效页签与常见预设）。

## 1.2 BSC Link（`com.sjty.bs_lamp1`，旧版）

`reverse/jadx/ledlyd/sources/com/sjty/bs_lamp1/ble/SjtyBleDevice.java`, `SendData.java`

- 扫描：按名字包含 `BF` / `BSC`（`SjtyBleDevice.BLE_NAME_WARM_COOL`）。
- GATT：Service `FFF0`，Notify `FFF1`，Write `FFF2`（write no response），MTU 40，每帧发两次间隔 100ms，无握手。
- 帧：`CC cmd + 8 字节参数(不足补 0) + FF`，共 11 字节，无 CRC。
- 命令：`F1` 开关(1/0) `F2` 风扇 `F3` 亮度(0-100) `F4` CCT(progress/100) `F5` GM(progress+50) `F6` RGB `F7` FX1 `F8` FX2 `F9` 速度 `FA` HSL `FB` YW `FC` 节律 `FD` 查询 `FE` 页面。

## 2. GCSync（INKEE GC 系列）

`reverse/blutter_gcsync/asm/gcsync/coblight/sk_remote_controller.dart`, `model/sk_advertising_data.dart`

- 手机作为 BLE 外设广播，Manufacturer ID `0x004E`，legacy 31 字节广播包。
- Payload 24 字节：`FE DA 7E CA | seq | 05 | addr[6] | group | cmd | params[10]`
- 命令：`41` 开 `42` 关 `43` 亮度 `[0,2,0,b,0]` `46` CCT `[0,2,step,0,0]`，step=(K-2700)/38；`4A` HSI `[hue_hi,02,hue_lo,sat,bri]`；`10` 绑定 `11` 解绑 `A1` turbo `A2` 风扇 `A4` 充电 `60/40` 特效。
- 待真机验证：`addr` 的字节序（`DeviceScene.address` 只给出 3 个有效字节 + 补 0）与绑定流程。

## 3. Godox Light（SIG Mesh V2/V3）

`reverse/jadx/godox_light/sources/com/godox/agm/GodoxCommandApi.java`, `sdk/api/FDSMeshApi.java`, `ble/mesh/util/CRC8Util.java`

- Mesh Proxy `1828 / 2ADD / 2ADE`，Provisioning `1827`，company id `0x0211`。
- Vendor opcode：发送 `0x0211F0`，响应 `0x0211F1`，Access payload 带 AppKey 加密。
- V2 帧：`cmd + 5 data + end + CRC-8/MAXIM`；V3 帧：`cmd + (len+3) + data + CRC8`。
- 直连 GATT：Service `FFF0`，Characteristic `FFF3`。
- 开关命令 0=开 1=关，每帧发两次。
- NetKey/AppKey/provisioner 地址保存在 GodoxLight.db 的 CDB JSON 中。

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
 ├─ core/model        Brand / Capability / LightState / LightDevice / ConnectionState
 ├─ core/driver       LightDriver 接口、BaseLightDriver、DriverFactory
 ├─ ble               BleClient（扫描 + 协程化 GATT）、BlePermissions
 ├─ mesh              MeshTransport 接口、MeshNetworkConfig、MeshCredentialsProvider（当前为占位实现）
 ├─ driver/gcsync     GcsyncFrame（广播 payload）+ GcsyncDriver（BluetoothLeAdvertiser）
 ├─ driver/ltf        LtfFrame（0xAA 帧 + 10B 状态帧）+ LtfDriver（FFF3 写 / FFF4 通知，已真机验证）
 ├─ driver/sjty       SjtyFrame（CC..FF）+ SjtyDriver（BSC Link，FFF0/FFF2）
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

1. GCSync `addr` 字节序与绑定流程 → GC150 真机抓广播。
2. NANLINK TEA 鉴权细节（native）。
3. 各品牌灯型能力表（哪些灯支持 HSI/CCT/GM/风扇）→ 从 VersionProtocol / 设备 DB 读取。
4. Mesh 密钥导入路径（Godox/NANLINK/amaran 均需 root 或重配网）。
5. amaran 部分命令（cmd 24/25/28/30 等）的解析类尚未逐个核对。
6. LTF：色温/亮度档位与灯的实际输出对应关系（K=kelvin/100、P=0..100）需用测光表校准；HSI/特效帧未验证。

## 8. 工具与产物

- 工具：`reverse/tools/{blutter,FRIDA-DEXDump,BlackDex64.apk,frida-server-17.29.0-android-arm64}`，`reverse/venv312`（frida、frida-dexdump、bleak）。
- amaran 脱壳：`reverse/amaran_frida_dump/`（原始 dump）→ `reverse/amaran_fixed/`（修复 SHA-1/Adler32）→ jadx。
- LTF / LEDLYD uni-app：APK `reverse/apk/ltf-uni.apk` → 解包 `reverse/ltf_uni/assets/apps/__UNI__6FB700B/www/app-service.js`（JS 未混淆，协议在 `common/msg-helper.js` / `store/modules/bluetooth.js`）。
- 模拟器：AVD `amaran_unpack`（Android 12 google_apis arm64，emulator-5554，adb root 可用）。
- 真机：一加 12（PJD110），无线调试 `adb connect 192.168.5.9:44929`。
