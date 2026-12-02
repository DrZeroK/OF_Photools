# 腕上灯控（HUAWEI WATCH 4 Pro）

手表端是 HarmonyOS 智能穿戴应用（Java FA，HAP）。这块表的固件拒绝侧载 APK，所以不能走安卓路线。
手表只负责界面，指令经华为 Wear Engine 发给手机上的「元火摄影箱」，再由手机现有驱动控灯。

```
手表 HiWearMainAbility ──Wear Engine P2P（经华为运动健康）──▶ 手机 WatchRelay ──▶ 灯具驱动
```

- 请求：`{"op":"list"|"plan"|"power"|"brightness"|"kelvin","id":..,"value":..}`
- 回复：整份快照 `{"message","lights":[..],"plans":[..]}`。单条消息上限 1 KB，所以按 `i/n\n<片段>` 分片发送，手表端按序拼接。
- 手机端代码：`app/app/src/main/java/com/zerok/lighthub/watch/`（`watchReply` 校验并执行指令，`watchChunks` 负责分片）。

## 需要你本人完成的步骤

1. **华为开发者账号**：注册并完成实名认证，然后在 AppGallery Connect 创建两个应用：
   - 手机：包名 `com.zerok.lighthub`
   - 手表：包名 `com.zerok.lighthub.watch`，设备类型选「智能手表」
2. **申请 Wear Engine 服务**：开发者联盟 → 管理中心 → Wear Engine，为这两个应用申请「设备基础信息 / 设备连接 / 应用间消息」等权限。审核通常需要几个工作日。
3. **安装 DevEco Studio 3.1**（支持 HarmonyOS API 7 的 Java 智能穿戴工程），在 SDK Manager 里装上 Java SDK API 7。
4. **签名**：用 DevEco 打开本目录，在 File → Project Structure → Signing Configs 中，用手表的 UDID 申请调试证书和 Profile，或直接勾选自动签名。
5. **互填签名指纹**：
   - 手表 → 手机：`HiWearMainAbility.PHONE_FINGERPRINT` 已填当前调试签名的 SHA-256（`2346AA13…`）。手机改用正式签名后要同步更新。
   - 手机 → 手表：在 `app/local.properties` 里加一行 `WATCH_FINGERPRINT=com.zerok.lighthub.watch_<手表签名证书公钥的 Base64>`，然后重新编译手机 App。公钥取法见华为文档「获取签名指纹」。
6. **安装和运行**：手表在「设置 → 开发者选项」里打开 HDC 调试，DevEco 连上后点 Run 安装。手机进入「元火摄影箱 → 设置」，点「开启腕上遥控」，再在手表上打开「腕上灯控」。

## 未验证

- 本工程尚未在 DevEco 里编译过：本机没有 HarmonyOS SDK。Wear Engine 的调用按 SDK 5.0.2.306 的真实类签名编写，界面 API 按 HarmonyOS 3 Java UI 编写。如编译报错，大概率是插件版本或少量 UI 方法名，按 DevEco 提示调整即可。
- 手机 → 手表的指纹格式（`包名_Base64 公钥`）来自华为签名文档，对智能手表是否同样适用尚未实测。
