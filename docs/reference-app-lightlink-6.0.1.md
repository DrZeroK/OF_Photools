# 参考实现：LightLink 6.0.1（com.lightlink.hub）

APK：`~/Downloads/LightLink-6.0.1.apk`（165 KB，compileSdk 36，单 dex，**未混淆**）。
拆包：jadx 反编译到 scratchpad（`com/lightlink/hub/{ble,core,drivers,mesh,ui}`，约 1.5 万行）。
2026-12-01 静态阅读，未上真机。

## 定位

又一个多品牌整合 App，纯原生 Java（无 WebView），品牌：神牛 / 爱图仕 / 过曝 BSC / 影器 / 利亚迪 LYD /
**智能精灵 ELFIN（新）**。`<queries>` 声明了 `com.inkee.gcsync`、`com.sjty.bs_lamp1`、
`com.warpfuture.wfiot`、`com.godox.ble.mesh`，用来跳官方 App。

整体成熟度低于本项目：Sidus 不发任何帧，神牛走未验证的 GATT 直连，LYD 编码与我们真机验证过的
`LtfFrame` 不一致，自研 Mesh 有明显错误（见末节）。**值得吸收的只有下面「新增」两节。**

## 新增 1：智能精灵 ELFIN（Smart Elfin / `com.warpfuture.wfiot`）—— 本项目尚未接入

名字识别：`hi-xxx-xxx`（≥3 段）或含 `elfin`；前缀 `smart` `warp` `wf` `ling` `mu`。
同一品牌有三种链路，按灯的 GATT 服务表区分：

### A. WFTX 手机广播（`WftxAdvertiser` / `ElfinAdvDriver`，作者称已逐字节对过官方包）

App 里的原话：帧格式来自官方 H5 的 `BleMeshCodec`，“已用官方内置真实包逐字节验证”。

24 字节帧：

```
偏移 长度 内容
0    4   "WFTX" = 57 46 54 58
4    3   PID，大端；内置 0x2E2A00
7    1   SEQ，每帧 +1
8    4   PRODUCT_ID，内置 DC 12 9B 7E
12   2   TAG，大端
14   1   LEN（≤8）
15   LEN VALUE
15+LEN 1 CHK = (PID 三字节 + TAG 两字节 + LEN + ΣVALUE) & 0xFF   ← 不含 SEQ / PRODUCT_ID
余下     随机填充到 24 字节
```

| TAG | 含义 | VALUE |
|---|---|---|
| `0001` | 开关 | `01` / `00` |
| `000E` | 亮度 | 1..100 |
| `000F` | 色温 | 百分比 0..100，按 2800–6500K 线性换算（0 = 最暖） |
| `0004` | 场景 / 光效 | 0..99 |
| `00FB` | 对码 | `03`；灯断电再上电后，10 秒内每 300 ms 连发「对码 + 开关 + 亮度 + 色温」 |

推算样本（PID 2E2A00、SEQ 00）：

```
开灯     57465458 2E2A00 00 DC129B7E 0001 01 01 5B + 7B 随机
亮度50   57465458 2E2A00 00 DC129B7E 000E 01 32 99 + 7B 随机
最暖     57465458 2E2A00 00 DC129B7E 000F 01 00 68 + 7B 随机
对码     57465458 2E2A00 00 DC129B7E 00FB 01 03 57 + 7B 随机
```

承载方式：字节 0..15 作 **128 位 Service UUID**，字节 16..17 作 16 位 Service Data UUID，
字节 18..23 作该 Service Data 的 6 字节内容；扩展广播 API（非 legacy、不可连接、可扫描、
间隔 160 = 100 ms），失败退回旧广播。每次换帧先停再起（120 ms 防抖）。

> ⚠ 字节序待抓包：Android 把 128 位 / 16 位 UUID 按**小端**写到空口，所以空口顺序是上表的逆序。
> 官方 wfiot 若同样走 Android `addServiceUuid` 就一致；接入前需用 `btsnoop_hci.log` 抓官方 App
> 一帧比对（方法同 §1.1.1）。PID / PRODUCT_ID 也只对一个型号（`9B7E`）。

**本项目实现（2026-12-01）**：`driver/elfin/WftxFrame` + `ElfinBroadcastDriver`，添加页「智能精灵」。
- `LightDevice.address` 存 PID（默认 `2E2A00`，可改）；能力只开 亮度 / 色温 2800–6500K，光效 `0004` 名称未知没接。
- 与 LightLink 的差异：UUID 和 Service Data **都放主广播**（legacy、不可连接，28 字节），LightLink 把
  Service Data 放扫描响应；每帧在空中停 200 ms 再换下一帧（WFTX 是单 TAG 命令帧，不能像 LYD 那样只发最新状态）。
- 对码：循环「对码 + 开关 + 亮度 + 色温」30 秒，可手动停。
- 单测 `WftxFrameTest` 锁死上面 4 条推算样本；**未抓官方空口、未上实灯**。

### B. GATT TLV（`ElfinDriver`，作者自己也在试，**鉴权未破**）

- Service `5746`，Write `57460001`，Notify `57460002`；不协商 MTU，写间隔 60 ms。
- 帧：`TAG(2,大端) LEN VALUE`。`0001` 开关、`000E` 亮度、`000F` 色温%、`00FE` 查询(`01`)、
  `0C01` 校时(星期,时,分,秒)、上报 `00FF`（聚合：开关 + 定时剩余分钟）、`0F03`（开关回报）。
- 鉴权 `00FB` + 3 字节 PID：App 只是轮流猜 MAC 末三字节正序 / 逆序 / `000000`，回 `00 FB 03 00 00 00` 视为拒绝。
  `00F1`/`00F2` 对码帧同样是枚举猜测。**不可直接照搬**。

### C. SIG Mesh 未配网节点

GATT 里只有 1827 时就是标准 SIG Mesh 灯，要先配网。作者的观察：需要**断电再上电的瞬间**配网
（10 分钟对码窗口内监测信标消失→重现），Static OOB 可试 DeviceUUID。
用通用模型 Generic OnOff / Light Lightness / Light CTL（色温 800..20000K）——本项目的
`NordicMeshStack` 可直接承接，不需要厂商 opcode。

## 新增 2：影器 INKEE 的两处差异（需真机复核）

1. **HSI 色相高字节**：`sendHsiOfficial` 编码为 `4A | hue>>8 | 01 | hue&FF | S | I`，即 `params[0]` 放色相高位。
   我们的 `GcsyncFrame.hsi` 把 hue 钳在 0..255，`params[0]` 恒 `00`——**256°–360° 发不出去**。
   已有抓包（H=3°）两者一致；复核方法：官方 App 选 300° 抓一帧，看 `params[0]` 是否为 `01`。
   **2026-12-01 已按此修改 `GcsyncFrame.hsi`**（hue 钳到 0..360，单测 `hsiHueAbove255UsesHighByte`）。
2. **彩色组 21（HSI 循环）**：`B0 | hue&FF | 04 | 15 | S | I`。这正好解释 §2.2 里 `B0 CE 04 15 18 56` 的 `CE`
   （= 206°）；按此读法后两字节是饱和度 24、亮度 86，而不是我们文档里的 BRI / SPEED。

其他可参考的做法（未验证）：
- 从特效退回色温：先发 `A0 00 03 01 BRI CCT`（M1「常亮」），再发 `46` + `43`，0–320 ms 内每 80 ms 重复。
- `48`：每发一次色温下调 100K，用来走到 2700K 以下（作者设 1800K 下限）。
- 「命令扫描」页依次发 `0x40–0x7F`、`0xA0–0xBF` 未知命令字（参数全 0）观察灯反应，可借来摸剩余命令。
- 作者认为配对帧是“厂商加密、运行时生成”，转去拉起官方 App——本项目 §2.4 已证明 `cmd 10` 可直接配对，我们领先。

## 其他品牌（对本项目无增量）

| 品牌 | LightLink 做法 | 结论 |
|---|---|---|
| 过曝 BSC | `CC cmd 8B FF`，FFF0/FFF2/FFF1，与 `SjtyFrame` 相同；名字以 `C` 结尾判全彩；HSL = `FA hue_hi hue_lo S BRI`；上报 `DD FD … FF`（≥13 B，byte 11 = 速度）；FX1 14 个 / FX2 22 个名称 | 可补特效名称表 |
| 神牛 | GATT 直连 FFF0/FFF3（作者注“直连未验证”），多一个特效帧 `F3 BRI fx-1 SPEED FF FF dec`、查询 `FD 01 FF FF FF FF A6`、电量回报 `A6` 第 3 字节 | `F3` 特效帧我们 `GodoxFrame` 没有，可待 Mesh 实灯时试 |
| 利亚迪 LYD | 状态帧色温用百分比、色相大端，开关用 `AA 0B`/`AA 00` | 与真机验证的 `LtfFrame` 冲突，**忽略** |
| 爱图仕 | 不发任何帧 | 无 |

## 自研 Mesh 的问题（别抄）

- Lightness / CTL 参数按**大端**写，SIG Mesh 规定小端。
- 配网后没有 Config AppKey Add / Model App Bind，节点不会接受 AppKey 加密的 access 消息。
