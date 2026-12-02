# 参考实现：Multi-brand light link 1.0.20（com.pianchang.lighting）

APK：`Multi-brand.light.link-v1.0.20-测试版02.apk.1`（3.3 MB，compileSdk 35，minSdk 未限制）。
拆包位置：`/tmp/mblight`（jadx 反编译 + apktool 解 manifest）。

## 架构

- 单 Activity + WebView：界面全在 `assets/*.js`（app.js / state.js / stage.js / timeline.js）。
- 原生层只有一层桥：`LightingBluetoothBridge`（直连 GATT）、`FixtureMeshTransport`（Mesh）、
  `LampGattTransport`、几个 `*Advertisement`。协议字节基本都在 JS 里拼。
- Mesh 栈用 **Telink BLE Mesh SDK**（`com.telink.ble.mesh.*`），另有纯 JS 的 SIG Mesh 实现
  （`mesh-protocol.js`：k2/k3/k4、AES-CCM、代理 SAR）和 `nanlink-mesh.js`（南光整条链路都在 JS 里）。

## 支持的品牌与链路

| 品牌 | 模块 | 链路 |
|---|---|---|
| 神牛 GODOX | `godox-protocol.js` + `FixtureMeshTransport` | SIG Mesh，vendor opcode `0x0211F0` |
| 爱图仕 / amaran SIDUS | `sidus-protocol.js` | SIG Mesh，vendor opcode `0x26`，10 字节位域 |
| 印迹 LUMIN / 金贝 JINBEI / 唯卓仕 VILTROX | `*-protocol.js` + 各自原生 Protocol 类 | SIG Mesh，厂商模型 |
| 南光 NANLINK | `nanlink-mesh.js` | 纯 JS SIG Mesh（PB-GATT 配网 + 代理），固定 Feasy AppKey |
| 影器 INKEE / LYD / BSC / 优篮子 / 智云 / 永诺 | `inkee.js` `lyd.js` `bsc-protocol.js` … | BLE GATT 直连或广播 |

## 组网方式（关键结论）

- **自带 provisioner**：不导入官方 App 的 netKey/appKey，自己建网络，密钥存
  `localStorage`（`pianchang-godox-mesh-v1` 等），节点记录含 unicast、radioId、controlProfile。
- 厂商模型绑定：`GODOX_SERVER_MODEL = 529 = 0x0211`（神牛与 amaran 共用这个 vendor model），
  opcode 分别 `0x0211F0`（神牛子命令 0xF0/0xF1/0xFE）与 `0x26`（amaran）。
- 南光的 AppKey 使用固定的 FeasyMesh 配件密钥，
  NetKey 由 App 随机生成 —— 所以南光也不需要官方 App 的密钥。
- 结论：**三家 Mesh 品牌都不需要厂密钥，缺的只是"配网 + 厂商模型绑定 + 发帧"这一层**。

## 神牛协议细节（已按此实现进本仓库）

- 未入网灯具广播名 `GD_LED`，产品码 `radioId` 在厂商数据（AD type 0xFF）的第 9、8 字节；
  入网后广播名变成型号名（`SL60IID` 等），型号表 218 条（radioId ↔ 型号 ↔ 色温范围 ↔ tint 范围 ↔
  是否彩色 ↔ 亮度是否带 0.1% 位）。
- 帧固定 8 字节：`cmd + 6 数据 + CRC-8/MAXIM(0x8C, 反向)`。
  - `0xF0` 色温：`bri, K/100, (tint+50)&0xFF, 00, tint&0xFF, decimal`
  - `0xF1` 彩色：`bri, hue&0xFF, hue>>8, sat, 00, decimal`
  - `0xFE` 开关：`on?00:01, FF FF FF FF FF`，连发两次
  - 亮度不单独成帧，跟着色温/彩色帧走；`decimal` 只对带小数亮度的机型非 0。
- 参考样本（node 跑出来的，已写进单测）：
  ```
  SL60IID 37% 5600K   F0 25 38 32 00 00 00 EC
  M300R 100% 7500K +25 F0 64 4B 4B 00 19 00 E8
  P300R 33.3% 4300K -100 F0 21 2B CE 00 9C 03 0D
  LC500R II 12.5% H200 S63 F1 0C C8 00 3F 00 05 A6
  开 FE 00 FF FF FF FF FF 7F / 关 FE 01 FF FF FF FF FF 48
  ```

## 可靠性设计（值得抄的部分）

- 每 240 ms 一条帧，按 uuid 合并"最新目标状态"，滑条连拖只发最后一帧。
- 关灯命令优先于普通调光；重发（replay）有 300 ms 延迟和 900 ms 冷却。
- 掉线重连退避 150 ms→500→1200→2500→5000→10000；`Busy` 错误单独退避 200 ms。
- 同型号灯用 group 地址广播，可以一次打多灯（本仓库暂未用）。

## 与 amaran（0x26）的差异

- 参考实现开关用 `cmd 12 (SLEEP)`：`byte8 = 1/0`，而我们库里用的是 `cmd 33 + effectType 8`。
- 参考的 CCT 编码：`K/10`；`>1000` 时置 `cctHigh` 并把值改成 `K/10−1000`；gm 7 位 = tint+10。
- 亮度：`percent*10`（0..1000）拆进 62..71 位。

## 本仓库还缺什么

1. ~~`MeshTransport` 实现~~：已用 `NordicVendorTransport` 落地（vendor model / company / opcode
   参数化，绑定按 composition 里 company 匹配，不硬编码模型号）。
2. ~~配网页~~：`VendorProvisionScreen`，扫 1827 → provision → AppKeyAdd → ModelAppBind → 存 unicast。
3. 神牛/amaran 在设备清单里的能力与色温范围仍按 2700–6500 兜底，等实灯读到型号后再按型号表取值。

## 品牌接入进度

| 品牌 | 状态 | 说明 |
| --- | --- | --- |
| 影器 GCSync | 可用，已真机验证 | GC30、GC150、GCA30C：2026-12-01 实测通过 |
| 南光 Nanlink | 可用，已真机验证 | wand 豌豆：2026-12-01 实测通过 |
| 轻装时代 LTF | 可用，已真机验证 | Mi150（双色温）：2026-12-01 MODE1（BLE 直连）与 MODE2（BLE 广播）均实测通过 |
| 过曝 BSC | 已实现，未验证 | `SjtyDriver` |
| 神牛 / amaran | 已接入 Mesh 传输层，待实灯 | `NordicVendorTransport` + 自建配网页 |
| 优篮子 Ulanzi | 已接入 | `UlanziFrame` + `UlanziDriver`，GATT FFF0/FFF2/FFF1 |
| 永诺 Yongnuo | 已接入 | `YongnuoFrame` + `YongnuoDriver`，GATT f000aa60/63/61，CH 由 `AE 23` 回包学 |
| 印迹 Lumin | 已接入，待实灯 | `LuminFrame`（0xAE86C0，LE16 求和校验）+ `LuminMeshDriver` |
| 金贝 Jinbei | 已接入，待实灯 | `JinbeiFrame`（0x005DCA，`7E cmd len data 7E`）+ `JinbeiMeshDriver` |
| 唯卓仕 Viltrox | 已接入，待实灯 | `ViltroxFrame`（0x0002C0，4 字节整帧）+ `ViltroxMeshDriver` |
| 智云 Zhiyun | 已接入，待实灯 | `ZhiyunFrame`（`24 3C` + CRC-16/CCITT）+ `ZhiyunDriver`（GATT FEE9，握手读地址 + 1250 ms 应答匹配） |

## 产品型号（「添加新设备」第二步）

选中品牌后，若该品牌有型号表就先进「选择产品型号」，再进配网 / 扫描；型号决定设备能力、色温范围与效组（`core/model/ProductCatalog.kt`）。选了型号后影器添加页不再显示手动「彩色灯」开关，能力完全由型号表决定。

| 品牌 | 型号 | 能力 |
| --- | --- | --- |
| 南光 | wand 豌豆 | 亮度 / 色温 2700–7500K / G-M / HSI / 场景特效 |
| 南光 | 其它南光灯具 | 亮度 / 色温 2700–6500K |
| 影器 | GC150 | 亮度 / 色温 2700–6500K / 特效 M1–M12 |
| 影器 | GC60（单色温） | 亮度 / 特效 M1–M12；色温固定 5600K（控制页只读显示） |
| 影器 | GC60（双色温） | 亮度 / 色温 2700–6500K / 特效 M1–M12 |
| 影器 | GC30 | 亮度 / 色温 2700–6500K / 特效 M1–M12 |
| 影器 | GCA30C | 亮度 / 色温 2700–6500K / HSI / 特效 M1–M12 + 彩色 M21–M24（金乌 Air 30C RGB 气柱灯） |
| 影器 | 其它 GC 灯具 | 亮度 / 色温 / HSI / 特效 |
| 轻装时代 | Mi150（双色温） | 亮度 / 色温 2700–6500K |
| 轻装时代 | 其它 LTF / LYD 灯具 | 亮度 / 色温 / HSI / 特效 |

单色温灯（GC60 单色温）与双色温灯界面一致，同样有「色温 / 特效」两个切换按钮：色温页只有亮度和只读的「5600K 固定」，特效页只有亮度 + M1–M12（不出可调色温滑杆）。
其余品牌（过曝 / amaran / 神牛 / 印迹 / 金贝 / 唯卓仕 / 智云 / 优篮子 / 永诺）暂无型号表，选完品牌直接进原流程。

## 影器特效的可调参数（按官方 FX 页）

官方 App 的 FX 网格里，选中不同图标只露出它自己的那几个旋钮（`EffectType.fxParams()`）：

| 特效 | 可调参数 | 帧内编码 |
| --- | --- | --- |
| M1–M12 白光组 | 亮度 + 色温 | fx 帧 `params[3]` 亮度、`params[4]` 色温档（2700K→0，6500K→0x64，`GcsyncFrame.cctStep`） |
| M21 HSI 循环 | 亮度 + 饱和度 + 色相 | B0 帧 `params[3]` 色相、`params[4]` 饱和度，另发一帧 `0x43` 亮度 |
| M22 循环 | 亮度 + 速度 | B0 帧 `params[3]` 亮度、`params[4]` 速度 |
| M23 警车 | 亮度 + 类型（R+B / R / B / B+W / B+Y / Y / R+W+B / R+Y+B） | B0 帧 `params[3]` 亮度、`params[4]` 类型下标 0–7 |
| M24 心跳 | 亮度 + 速度 | B0 帧 `params[3]` 亮度、`params[4]` 速度 |

抓包旁证：点 23 警车发 `B0 00 03 17 0A 00`（亮度 0x0A、类型 0=R+B），与上表一致。
未选特效时 UI 只出亮度，不预先露出无关滑块。

## 品牌 logo（「添加新设备」列表）

`ui/BrandLogo.kt`：白底圆角牌位 + `painterResource`，图在 `res/drawable-xxhdpi/logo_*.png`。

| 品牌 | 文件 | 来源 |
| --- | --- | --- |
| 南光 | `logo_nanlite.png` | nanlite.com `logo2.png` |
| 神牛 | `logo_godox.png` | godox.com `logo.svg`（`qlmanage` 光栅化） |
| 利亚迪 / 轻装时代 | `logo_lyd.png` | liyadifoto.com `cropped-lyd3.png`（去半透明粉底） |
| 影器 | `logo_inkee.png` | INKEE 官方字标（官网原图为 156×37，改用清晰版） |
| amaran | `logo_amaran.png` | amaran by Aputure 官方字标（官网 403，取官方字标图） |
| 金贝 | `logo_jinbei.png` | JINBEI 官方字标（官网 DNS 不通） |
| 唯卓仕 | `logo_viltrox.png` | viltrox.com.cn 新字标（CDN `45691392.png` 取 alpha 描形，560×100） |
| 智云 | `logo_zhiyun.png` | ZHIYUN 官方红牌 |
| 优篮子 | `logo_ulanzi.png` | Ulanzi 官方字标（官网 403） |
| 永诺 | `logo_yongnuo.png` | YONGNUO 官方字标（官网 DNS 不通） |
| 印迹 | `logo_ifootage.png` | IFOOTAGE 官方字标（官网连不通） |
| 过曝 BSC | 无 | 无公开官方 logo，白牌位 + 深色 "BSC" 兜底 |

处理口径：近白背景刷白（`min(r,g,b)>=222 且 max-min<=26`）、按非白 bbox 裁边、最大宽 560px。
