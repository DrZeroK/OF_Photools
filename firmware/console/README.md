# LightHub ESP32-S3 灯控台

目标板为 Waveshare ESP32-S3-Touch-AMOLED-1.8（V2：CO5300 屏、CST820 触控）。工程使用 ESP-IDF 5.5 系列和微雪的 BSP，BSP 通过触控芯片识别 V1 / V2。固件界面以纯黑背景为主，每张灯卡按序分配一种深色底，保留元火红和胶囊开关。首页没有底部导航：左上角显示板载 RTC 时间，右上角是操作按钮，其余高度留给灯卡；所有页面都不显示左上角提示文字，也不再有右上角返回按钮——任何页面从屏幕左边缘向右滑都是「返回」。从屏幕右边缘向左滑出「我的」（设置），左边缘向右滑收回。从灯光页顶边下滑打开控制中心，面板随手指移动，上滑收起。界面按实机目测的 56 px 圆角排布。界面不用键盘，输入均用下拉框和滚轮。显示按官方 05_LVGL_WITH_RAM 的方案开双缓存与 DMA 绘制。正文字号 24 px，字库为 Noto Sans SC 的 GB2312 全集，可显示手机同步来的中文灯名。

## 控制方式

「我的 → 控制方式」有三种：

| 方式 | 说明 |
| --- | --- |
| 板端直控 | 板子用自己的蓝牙控灯。右上角「+」先选品牌和型号，然后搜索蓝牙直连灯或配置广播灯。 |
| 手机转发 | 板子只发指令，由手机 App 执行，可控制 App 支持的全部品牌（含 Mesh）。 |
| 手机灯库 | 从手机同步灯库后由板子直接控灯，手机可离开。右上角刷新或「同步手机灯库」重新同步：板子开始广播，在 App「我的」点「连接小灯控台」后自动传送。Mesh 灯随灯库一并传入入网凭据。 |

板端直控和手机灯库支持影器 GCSync、轻装时代 MODE1 / MODE2、智能精灵 ELFIN 广播，以及 BSC Link、优篮子 Ulanzi、永诺 Yongnuo、智云 Zhiyun 的 GATT 直连。GATT 灯按需连接，超过 4 条连接时断开最久未用的一台。智能精灵长按卡片对码，需先让灯断电再通电。

南光 Nanlink、神牛 Godox、金贝 Jinbei、Lumin、唯卓仕 Viltrox、Sidus（amaran）等 SIG Mesh 灯先在 App 里配网进 LightHub 自己的 Mesh 网络，再通过「手机灯库」同步到板子。同步带上每盏灯的目标元素、AppKey、NetKey、IV Index 和板子的源地址（`0x7FF0`），见 [协议文档第 6 节](../../docs/console-protocol.md)。板子连上任一 Mesh 灯的代理服务（`0x1828`），所有 Mesh 灯共用这一条连接，按 App 驱动的同一套厂商载荷发未确认消息：开关、亮度、色温，以及彩色灯（神牛、金贝、Lumin、Sidus 和南光魔棒新版）的色相。绿品红固定为中性，饱和度固定为 100。板端「+」扫描找不到 Mesh 灯，因为凭据只能从手机获得。南光的特效、各品牌的风扇和状态回读仍只走手机转发。

## 控制中心与屏保

控制中心显示板载 RTC 的时间和日期、AXP2101 的电池电量以及手机 BLE 连接状态，下方是 iOS 样式的横向「亮度」（10% 至 100%）和「音量」两条控制条（已填充为白色、未填充为黑色）。电量按充电状态显示「充电中 %」「已充满 %」或百分比。新版 Android App 连接后会自动同步手机本地时间，点击日期也可手动设置，App「我的 → 同步时间日期到灯控台」可随时重发。仅通过 USB 供电且无电池时显示「USB 供电」。点「相机控制」进入相机页。

「我的 → 屏保」可选无操作 15 秒至 10 分钟后进入，或不进入；内容为文字或图片。图片由手机发送：板子点「从手机接收图片」，App 连接后在「我的 → 发送屏保图片到灯控台」选图，App 裁成 368×448 后以 JPEG 传送，保存在独立的 `saver` 分区，断电保留。

## 控灯

运行时短按实体 BOOT 键切换当前品牌范围内的灯具。只要有一盏已开启，就全关。全部关闭时短按则全开。按住 BOOT 再上电仍会进入下载模式。「我的 → BOOT 键音效」可选 Ciallo（默认）、自定义或关闭，音量在控制中心调；自定义音效由手机发送（App「我的 → 发送 BOOT 键音效到灯控台」，自动转 16 kHz 单声道 PCM）。

开机时，屏幕显示「元火摄影箱」和进度条，依次提示读取设置、初始化硬件和启动蓝牙，完成后自动进入灯光页。

| 路径 | 操作 |
| --- | --- |
| 轻装时代 Mi150 MODE1 | 灯切到 MODE1，断开其它控制端。点击设备页右上角「+」，板端尝试连接名称以 LTF_MWRGB 或 LYD_MWRGB 开头的灯。 |
| 轻装时代 Mi150 MODE2 | 灯切到 MODE2，在「灯光 → + → 轻装时代」选 Mi150 MODE2，用滚轮选频道和组 A–F。 |
| 影器 GC30／GC150／GCA30C | 用六个滚轮选十六进制灯地址，再选分组。GCA30C 使用彩色卡片。需要重新绑定时，在目标灯的配对窗口内长按对应卡片。确保附近其它影器灯不在配对窗口内。 |
| 手机转发 | 在板端「我的」选择「手机转发」；安卓 App 进入「我的」，点「连接小灯控台」。首次配对在 Android 输入板端显示的 PIN。连接后读取 App 灯库，点设备页右上角刷新图标可重新载入。 |

首页可独立控制各灯。卡片第一行是「产品型号 编号」，第二行是型号与当前数值；右下角是加大的开关（开关外侧一块区域也算开关），底边是一条 6 px 的细滑条。单击卡片进入详情页，双击卡片在亮度/色温之间切换底边滑条。详情页保留渐变（亮度暗→亮、色温暖→冷），滑块是竖着的白色短棒。全开和全关通过实体 BOOT 键切换。卡片上左右拖动调细滑条；所有滑条都按手指相对位移拖动，不会跳到手指位置。轻装时代直连灯的型号显示为「轻装时代Mi150」。单向广播显示发送结果，灯端实际响应须单独观察。

「我的」提供无动作关灯时间、开机恢复预设和屏保文字（预设可选）；屏幕亮度已移到控制中心。启动读取预设值，不主动发开灯帧。屏上「关机」先对当前模式的灯具发送关灯命令，再保存直控预设并通知 AXP2101 关机。有发送错误会留在界面供重试。硬件强制断电无法等待灯控命令。体感阈值须用热靴安装姿态实测。

直控支持 12 张卡片和最多 4 条 BLE 连接，Nikon 和 Mesh 代理共用连接名额。广播灯无需常驻 GATT 连接。

## Nikon Zf 和定位

相机进入 Nikon 的 Wireless Remote (ML-L7) 配对菜单。在板端控制中心点「相机控制」，点「配对尼康」或「重新连接」。连接后页面上下排列「拍照」和「录像」两个圆角矩形按钮；录像开始后按钮变为「停止」，下方显示 REC 计时，屏幕边缘亮起红圈。计时和红圈按板端发出的指令计算，相机端手动停止时不同步。当前实现依据公开 ML-L7 线协议，需在 Zf 上验证配对、快门、录像起停和重连。启用配对时只让预定使用的相机进入配对窗口。

用户提供的 Nikon Remote SDK 2.1.0 包含 Zf USB MTP 规范及 Windows/macOS MAID 模块。Zf USB MTP Rev. 2.00 的 6.2.7.1–2 定义 `StartMovieRecord` 和 `EndMovieRecord`。SDK 适合 USB PTP 和桌面集成，板端 BLE 使用独立的 ML-L7 会话。SDK 文件未纳入此工程。 [Nikon Zf 官方手册](https://onlinemanual.nikonimglib.com/zf/en/compatible_accessories_351.html) · [公开 ML-L7 实现](https://github.com/gkoh/furble)

Android App 的「我的 → 尼康相机定位」可通过 Nikon 智能设备模式直接向相机发送手机 GPS。首次连接需在相机选择「连接至智能设备 → 配对 → 开始配对」，在 App 搜索并选中相机，然后核对两端的配对数字。连接建立后，打开相机的「位置数据」，拍一张照片检查 EXIF。App 退出界面后由前台服务继续同步，可在通知中停止。Zf 手册明确说明，ML-L7 与相机的其他无线连接互斥。 [Zf 无线遥控说明](https://onlinemanual.nikonimglib.com/zf/en/compatible_accessories_351.html)

| 项目 | 可用于本项目的结论 |
| --- | --- |
| [nsg](https://github.com/hurui200320/nsg) · [协议文档](https://github.com/hurui200320/nsg/blob/master/doc/nikon-z-gps.md) | 智能设备会话完成配对与握手后，通过 BLE 的 GEO 特征传送 41 字节，含坐标、海拔、卫星数、定位时间。项目记录在 Z50 II 和 Z8 验证了完整流程，在 Z7 II 验证了 Android 版本。其 ESP32 硬件实现需要 Classic Bluetooth 初次绑定，所以选用 ESP32-WROOM-32E。ESP32-S3 的 BLE 控制器无法执行这个初次绑定流程。 |
| [furble](https://github.com/gkoh/furble) · [RoninZRProxy](https://github.com/Lokki7/RoninZRProxy) | 为触发快门和会话重连提供 ML-L7 参考。公开实现涉及不同相机型号，保留 Zf 实机测试。 |
| [Photools](https://github.com/vincentchyu/photools) | 项目展示了使用既有相机绑定身份的 iOS BLE 定位和重连。其展示的实机是 Z6 III，这属于已绑定后的使用路径。 |
| [amaran-BLE-control](https://github.com/wesbos/amaran-BLE-control) · [Nanlite FS-300B 参考实现](https://github.com/nicholasmullikin/nanlite) | 灯具的蓝牙 Mesh 状态与实际光输出需要逐型号核对。厂商消息和入网步骤可供阶段 10 对照，实灯仍以仓库目标型号为准。 |

同时使用相机定位和遥控时，先用 Zf 的单个 SnapBridge 智能设备会话验证 GPS、快门和录像起停。GPS 用照片 EXIF 和拍摄点坐标验收。通过后，再验证同一会话由手机 App 转发灯控台相机按键的可行性。nsg 的代码保持为研究参考，其硬件和手机代码均未纳入此工程。 [SnapBridge 兼容表](https://nikonimglib.com/snbr/onlinehelp/en/compatible_cameras_44.html) · [SnapBridge 蓝牙遥控](https://nikonimglib.com/snbr/onlinehelp/en/remote_control_photography_21.html) · [ESP32-S3 蓝牙规格](https://docs.espressif.com/projects/esp-idf/en/stable/esp32s3/api-guides/bt-architecture/overview.html)

## 显示刷新

LCD 使用 80 行 DMA 双缓冲和面板字节序的 RGB565。触控和渲染在第二个核心运行，通过 LVGL 互斥锁串行访问界面。显示有改动或动画正在运行时，由高精度定时器按 16.667 ms 周期安排刷新。超过一个周期时从当前时间重新对齐，静止时停止安排刷新。

在同一块板上播放两次控制中心上下往返动画。统计提交到 LCD 的 LVGL 刷新，平均帧率由 39.2 提升至 55.6 帧/秒，最慢帧间隔由 40.4 ms 降到 29.4 ms。连续播放 10.4 秒平均为 54.7 帧/秒。测量时板端灯库为空。

## 延迟对照

两条路径使用同一块板、同一盏灯、同一组输入。每条链路先连接并稳定 10 秒，再交错测试，以免温度、照明环境或 BLE 干扰只影响其中一组。先用影器测试广播，再用 Mi150 MODE1 测 GATT。Mi150 MODE2 可作为另一组单独比较。

1. 相机使用 240 fps 或更高帧率，同画面拍到触屏和被测灯照亮的白卡。固定相机曝光与灯距。
2. 两条链路各做 30 次开关和 30 次亮度跃变。开到关、关到开分别计时。亮度可在 20% 和 80% 之间切换。另测断线重连，结果独立记录。
3. 从触点落下或滑条到达目标档位的首帧，到白卡产生可辨别亮度变化的首帧，计算帧差。240 fps 下每帧约 4.17 ms。延迟分开计算中位数、P95，并记录超过 5 秒、错误亮度和未响应的次数。
4. 先验收单灯，再对混合品牌全开／全关测最后一盏灯达到目标的时间。串口同时记录 `direct` 或 `relay` 的调度起止时间和结果，用于解释差异。广播发射及手机 Ack 均只有发送链路意义。

| 型号 / 模式 | 命令 | 路径 | 样本数 | 中位数 ms | P95 ms | 失败数 |
| --- | --- | --- | ---: | ---: | ---: | ---: |
| 待实测 | 开关 / 亮度 | 直控 / 手机转发 |  |  |  |  |

## 构建

使用 ESP-IDF 5.5.5 和 ESP32-S3 目标。从已启用 ESP-IDF 环境的终端执行以下命令，将占位路径替换为实际绝对路径。

```sh
/absolute/path/to/python /absolute/path/to/esp-idf/tools/idf.py -C /absolute/path/to/repo/firmware/console build
```

首次构建会下载 Waveshare BSP、QMI8658 和 LVGL。板卡识别后，使用生成目录中的刷写参数或通过同一工程的 `flash monitor` 安装。先在板卡本身验证触屏和 USB 串口，再进行真灯及相机验收。 [Waveshare 官方板级资料](https://github.com/waveshareteam/ESP32-S3-Touch-AMOLED-1.8)

中文字体为 Noto Sans SC 的嵌入子集，24 px，覆盖 ASCII、GB2312 全集和界面字符串用字。用 `tools/ui_font_subset.c` 和 FreeType 重建 `main/ui_fonts.c`：生成器参数为字体文件、字号、字重（静态字体填 0）和变量名，从标准输入读取排序去重后的十进制 Unicode 码位，字体缺失的码位会跳过并提示。

分区表见 `partitions.csv`：NVS 与此前的单应用分区表同址，升级后保留设置；应用分区 4 MB，`saver` 分区 512 KB 存屏保图片。旧版设置（v1）在首次启动时迁移为 v2。

主机测试（macOS，AES 用系统 CommonCrypto）：`cc -std=c11 -I/absolute/path/to/repo/firmware/console/main /absolute/path/to/repo/firmware/console/tests/console_test.c /absolute/path/to/repo/firmware/console/main/console.c /absolute/path/to/repo/firmware/console/main/mesh.c -o /absolute/path/to/console_test && /absolute/path/to/console_test`。新品牌帧和 Mesh 厂商载荷的向量取自 `protocol/tests/golden.txt` 和 Rust 编码器。Mesh 的 k2、k4、AES-CCM 和网络层加密及混淆，用 Mesh Profile 1.0 第 8 节的样例数据核对。分段消息另做一次解密回环检查。 [Noto Sans SC 字体与许可](https://github.com/google/fonts/tree/main/ofl/notosanssc)
