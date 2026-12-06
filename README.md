<p align="center">
  <img src="docs/assets/banner.svg" alt="JebyTV banner" width="820">
</p>

<p align="center">
  <strong>中文</strong> · <a href="README.en.md">English</a>
</p>

# JebyTV（捷播TV）

一个面向 **资源受限 Android TV 设备** 的轻量 Emby 客户端，最低支持 **Android 6.0 / API 23**。服务器不转码，部分电视又没有 DTS 硬件解码——JebyTV 把选片、选源、选音轨、选解码方式全部做在客户端里，老人只需要按「播放」和「返回」。

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.2.10">
  <img src="https://img.shields.io/badge/Media3-1.11.1-4285F4" alt="Media3 1.11.1">
  <img src="https://img.shields.io/badge/minSdk-23-34A853" alt="minSdk 23">
  <img src="https://img.shields.io/badge/ABI-armeabi--v7a-F5C842" alt="armeabi-v7a">
</p>

---

## 为什么需要它

这套方案来自真实服务器和真实电视的实测，不是通用假设。

| 约束 | 实测结果 | 对客户端的要求 |
|---|---|---|
| 服务器转码 | `SupportsTranscoding: false` | 只能直连原始文件 |
| 片库编码 | 约 46% E-AC3、21% DTS、25% 10bit HEVC | 电视没有 DTS 硬解，必须有 FFmpeg 兜底 |
| 设备身份 | Emby 服务端可启用设备白名单，未授权接口一律 403 | DeviceId 必须是可见、可改的设置项 |
| 运行环境 | heap 上限约 128MB | 不用 Compose、不用 Leanback，图片和列表都要控内存 |
| 网络 | 约 20 Mbps、RTT 约 205ms | 选源时把码率计入打分 |

所以 JebyTV 的定位是：**把 Kodi 的解码能力，塞进一个只有四个页面的极简壳里。**

---

## 界面一览

<p align="center">
  <img src="docs/assets/home.jpg" alt="首页：继续观看与最近添加" width="560">
</p>
<p align="center"><sub>首页：继续观看、最近添加、媒体库标签</sub></p>

<table>
  <tr>
    <td align="center"><img src="docs/assets/library-grid.jpg" alt="媒体库网格" width="480"><br><sub>媒体库网格 · 排序 / 筛选</sub></td>
    <td align="center"><img src="docs/assets/detail.jpg" alt="详情页" width="480"><br><sub>详情页 · 一个主按钮，其余自动</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/source-picker.jpg" alt="片源选择" width="480"><br><sub>需要时可选片源，默认自动</sub></td>
    <td align="center"><img src="docs/assets/player-controls.jpg" alt="播放器控制条" width="480"><br><sub>播放器 · 进度条与播放控制</sub></td>
  </tr>
</table>

---

## 核心能力

- **手机扫码输入**：登录页和搜索页在局域网内起一个一次性小服务，手机扫二维码填账号或片名，电视不用再用遥控器打字。服务只在对应页面存活，URL 带随机 token。
- **动态媒体库标签**：顶部标签来自 `/Users/{uid}/Views`，服务端加库、改名后刷新即可见；不用的库可以在设置里隐藏。
- **首页不「闪一下」**：从详情或播放器返回时复用本地缓存，只更新进度，不重新拉列表、不丢焦点。
- **自动选源**：根据编码、分辨率、位深、音轨、码率、容器、直连能力打分；中文音轨优先，未知流信息直接降到最低。
- **解码自动降级**：硬解优先（`EXTENSION_RENDERER_MODE_ON`），失败切 FFmpeg 软解，再失败换下一个片源；全程不弹「请选择解码方式」。
- **进度互通**：播放开始、每 10 秒、停止时回报 Emby 会话；详情页返回后刷新进度。
- **老电视友好**：全局崩溃兜底会在 2 分钟内最多重启 3 次并回到首页；2 分钟内不会无限重启。图片缓存限制在最大堆的 12%。
- **中文错误提示**：设备未授权、网络超时、账号错误、片源不可播都有明确提示，不黑屏、不闪退。

---

## 架构总览

<p align="center">
  <img src="docs/assets/architecture.svg" alt="JebyTV 架构图" width="1000">
</p>

服务器只提供文件流。客户端负责认证、浏览、选源、解码和进度回报。图片参数和播放直链以服务端返回为准，这些适配细节都已落在 `EmbyClient` 里。

## 播放链路

<p align="center">
  <img src="docs/assets/playback-flow.svg" alt="播放决策流程图" width="1000">
</p>

选源打分的高优先级规则：

| 维度 | 规则 |
|---|---|
| 元数据 | 没有 `MediaStreams` 直接 `-200`，宁可放最后 |
| 视频编码 | H.264 / MPEG2 不扣分；HEVC 扣 4 分；其他编码扣 150 分 |
| 分辨率 | >1600p 扣 45 分；>1080p 扣 15 分 |
| 位深 | 10bit 扣 8 分 |
| 音轨 | DTS / MLP 扣 14 分；>6 声道 TrueHD 扣 22 分 |
| 码率 | 超过 12 Mbps 后线性扣分 |
| 加分 | MP4 容器 +2；服务端标记支持直连 +3 |

---

## 技术栈

| 层 | 选型 | 版本 / 说明 |
|---|---|---|
| 语言 | Kotlin | 2.2.10 |
| 构建 | AGP + Gradle | 8.11.1 / 8.13 |
| SDK | compile / target / min | 36 / 34 / 23 |
| ABI | 仅 `armeabi-v7a` | 32 位 ABI 要求 |
| 播放器 | Media3 ExoPlayer | 1.11.1（1.12+ 要求 minSdk 24） |
| 软解扩展 | nextlib-media3ext | 1.11.1-0.19.0，提供 DTS / TrueHD / AV1 / ASS 等 |
| 网络 | OkHttp + media3-datasource-okhttp | 4.12.0 |
| 序列化 | kotlinx-serialization-json | 1.7.3 |
| 协程 | kotlinx-coroutines-android | 1.8.1 |
| 图片 | Coil | 2.7.0，关闭淡入，限制内存缓存 |
| UI | 原生 View + RecyclerView | 不用 Compose / Leanback |
| 二维码 | ZXing core | 3.4.1，本地 jar，离线可构建 |

---

## 构建与安装

需要 JDK 17、Android SDK Platform 36、Build-Tools 36.0.0、Gradle 8.13。工程不需要 NDK，FFmpeg 动态库来自 nextlib AAR。

```bash
# 在工程根目录执行
gradle assembleDebug

# 安装到电视（把地址换成你的电视）
adb connect <电视IP>:5555
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

> APK 按 ABI 拆成两个：`app-arm64-v8a-debug.apk` 与 `app-armeabi-v7a-debug.apk`，装错会提示 `INSTALL_FAILED_NO_MATCHING_ABIS`。

也可以用 Android Studio 直接打开工程根目录。本工作区附带一套未提交到版本库的本地工具链；在 PowerShell 中先执行：

```powershell
. .\toolchain\env.ps1
gradle assembleDebug
```

> 注意：`gradle.properties` 中的 `android.builder.sdkDownload=false` 和 `buildToolsVersion = "36.0.0"` 是实测踩坑后的必要配置，不要删。

**关于服务器地址**：公开版不预填任何服务器，`DEFAULT_SERVER` 为空，由用户扫码或手输。如果是自家部署、想省掉这一步，改 `app/build.gradle.kts` 里的 `buildConfigField("String", "DEFAULT_SERVER", ...)` 即可，只此一处，不要在 Kotlin 代码里写死地址。

---

## 自动发布

推送 `v*` 标签（例如 `git tag v0.3.0 && git push origin v0.3.0`）会触发 GitHub Actions：安装本地构建同版本的工具链，构建 release 版并跑单元测试，签名后创建 GitHub Release，附上 `JebyTV-<标签>-armeabi-v7a.apk`、`JebyTV-<标签>-arm64-v8a.apk` 和 `SHA256SUMS.txt`。也可以在 Actions 页面手动触发，可填写要发布的已有标签；留空则以当前提交创建一个 `manual-*` 标签。

32 位电视（小米电视 4A）装带 `armeabi-v7a` 的那个 APK。签名只用一把 release keystore：本机放在 `signing/jeby-release.p12`，口令在同目录 `keystore.properties`（整个 `signing/` 都不进版本库）。CI 从四个 Secrets 取同一把钥匙：`SIGNING_KEYSTORE_BASE64`（`base64 -w0 signing/jeby-release.p12` 的结果）、`SIGNING_STORE_PASSWORD`、`SIGNING_KEY_ALIAS`、`SIGNING_KEY_PASSWORD`；四个缺一个流水线就报错退出，不会退回去用 debug 签名。本机与 CI 同签名，`adb install -r` 才能覆盖安装、不丢设置和登录状态。

> `signing/` 要单独备份。keystore 一旦丢失，电视上已装的版本就再也装不上新包，只能卸载重装。

本机要出可安装的 release 包（不经过 CI）：

```powershell
. .\toolchain\env.ps1
gradle assembleRelease -x :app:lintVitalRelease
```

产物在 `app/build/outputs/apk/release/app-armeabi-v7a-release.apk`，已签名，直接 `adb install -r` 即可。

---

## 首次使用

1. 在电视上安装 APK 并打开。
2. 填写服务器地址、用户名、密码；或者用手机扫屏幕上的二维码填写（手机和电视需在同一局域网）。
3. 如果服务端启用了设备白名单，把屏幕上显示的 **设备 ID** 发给服务器管理员授权；未授权时接口会返回 `403 invalid device identity`。设备 ID 每台机器独立生成（16 位十六进制），首次登录失败时会直接显示在提示里。
4. 设置里可切换「显示全部影片」、字幕策略、顶部标签和 DeviceId。默认会隐藏“可能播不了”的条目。

---

## 目录结构

```text
JebyTV/
├── app/
│   ├── libs/                       # 本地 ZXing jar
│   └── src/main/
│       ├── java/com/remby/tv/
│       │   ├── api/                # Emby API 与数据模型
│       │   ├── data/               # 会话、选源、筛选、语言偏好
│       │   ├── net/LanBridge.kt    # 手机扫码输入通道
│       │   └── ui/                 # 登录 / 首页 / 详情 / 播放器
│       └── res/                    # 布局、 drawable、主题
├── docs/assets/                    # README 配图
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── RembyTV-方案.md                 # 实测笔记与推导过程
```

---

## 已知边界

- 目标是资源受限的 Android TV 环境：最低 Android 6.0 / API 23、`armeabi-v7a`、约 128MB 堆内存。不同电视仍需重新验证解码组合和内存参数。
- 服务端接口细节因部署而异（播放路径、图片参数、搜索条数上限等），客户端已做适配，但不是所有 Emby 服务器的行为都完全一致。
- 服务器不转码，4K 或高于 20 Mbps 的片源仍可能卡顿。
- 当前界面文案是中文。
- README 中的截图来自真实片库，仅用于展示界面。

---

## 许可与致谢

本项目为个人定制客户端，与 Emby 官方无关。播放能力来自 [Media3](https://developer.android.com/media/media3)、[nextlib-media3ext](https://github.com/anilbeesetti/nextlib) 与 FFmpeg。
