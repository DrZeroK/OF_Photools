# 元火摄影箱 · OF Photools

元火摄影箱是个用手机调常亮灯的 Android App。不同牌子的灯可以加到同一个列表里，拍摄时点开要调的那一盏，就能开关灯、改亮度。色温、HSI 彩光和特效按灯具型号显示。

**[下载 Android APK](https://github.com/DrZeroK/OF_Photools/releases/latest)** · Android 8.0 及以上

<img src="docs/screenshots/oneplus12-home.png" alt="一加 12 实机截图，元火摄影箱的设备列表" width="320">

## 连一盏灯试试

打开 App，点「添加新设备」，按提示打开蓝牙，选择品牌和型号，再扫描或配网。

南光、轻装时代和影器都有部分灯具的实测记录。不同型号能调的东西不一样，比如影器 GC60 单色温版的色温固定在 5600 K，GCA30C 则可以调彩光。型号、能力和各品牌接入进度见[灯具适配记录](docs/reference-app-multibrand-1.0.20.md#品牌接入进度)。

## 记下拍摄点位

「地点推荐」里可以记下外景点位，下次来拍时从列表里找。GitHub 下载的 APK 使用列表模式。想在自己的构建里打开高德地图、搜索和定位，可以按[地点模块说明](docs/design-places-module.md#42-key-管理不写死不入库)配置地图密钥。

## 接下来想做的事

我想做个能装在相机上的小灯控台。拍摄时在小屏上改灯光，手机 App 负责把调整发给灯具。我也想让小灯控台通过蓝牙连上兼容的相机，直接在屏上按快门。原型计划用微雪的两款触屏开发板。 [ESP32-S3-Touch-AMOLED-1.8](https://docs.waveshare.com/ESP32-S3-Touch-AMOLED-1.8) · [ESP32-S3-Touch-AMOLED-2.16](https://docs.waveshare.com/ESP32-S3-Touch-AMOLED-2.16)

App 后面会继续适配更多常亮灯品牌和型号，也会推出其他端的版本。我还想把拍摄用过的参考参数记在 App 里，下次回同一个地方拍时可以翻出来看。测光表也在计划里，布光时能顺手测一下。

## 从源码构建

用 Android Studio 打开 [`app/`](app/)，使用内置 JBR 和 Android SDK 36 同步项目。Gradle 任务 `:app:assembleDebug` 生成调试 APK；已开启 ABI 拆包，产物在 `app/app/build/outputs/apk/debug/` 下的 `app-arm64-v8a-debug.apk`（真机安装用）、`app-armeabi-v7a-debug.apk` 与 `app-universal-debug.apk`。单元测试用 `:app:testDebugUnitTest`。

想接入新灯具，可以先看[灯光协议笔记](docs/lighting-protocol-spec.md)。

如果你试了手边的灯，欢迎告诉我品牌、型号和试用结果。遇到连接问题时，带上手机型号和 Android 版本，方便复现。 [提交 Issue](https://github.com/DrZeroK/OF_Photools/issues/new)
