<p align="center">
  <img src="docs/assets/banner.svg" alt="JebyTV banner" width="820">
</p>

<p align="center">
  <strong>中文</strong> · <a href="README.en.md">English</a>
</p>

# JebyTV（捷播TV）

一个通用的 **Emby / Jellyfin Android TV 客户端**，最低 **Android 6.0 / API 23**，32 位和 64 位电视都能装。

它把选片、选源、选音轨、选解码都做在客户端里，默认全自动——遥控器上只需要「播放」和「返回」。新电视拿到完整能力；小米电视 4A 这类只有约 128MB 堆、没有 DTS 硬解的老设备也跑得动。

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.2.10">
  <img src="https://img.shields.io/badge/Media3-1.11.1-4285F4" alt="Media3 1.11.1">
  <img src="https://img.shields.io/badge/Emby%20%2B%20Jellyfin-4285F4" alt="Emby and Jellyfin">
  <img src="https://img.shields.io/badge/minSdk-23-34A853" alt="minSdk 23">
  <img src="https://img.shields.io/badge/ABI-32%20%2F%2064-F5C842" alt="32-bit and 64-bit ABIs">
</p>

---

## 一套核心，按设备能力分档

启动时一次性采集 Android 版本、ABI、堆上限、编解码器列表和总内存，自动选 `LITE` 或 `STANDARD`：

| | LITE | STANDARD |
|---|---|---|
| 触发条件 | API < 26，或 32 位，或堆 < 160 MB | API ≥ 26 且 64 位且堆 ≥ 160 MB |
| 图片缓存上限 | 最大堆的 10% | 16% |
| 详情页海报最大高度 | 480px | 720px |
| 播放缓冲区间 | 15–60 秒 | 20–90 秒 |
| 缓冲区预算 | 按总内存取 1/8，限制在 64–256 MB | 同左 |
| 焦点动效 | 幅度减半、时长 60ms | 完整幅度、时长 90ms |

**档位是运行时判定的，不是两个产品。** 同一个 APK 装到高配盒子上会自动进入 STANDARD，装回老电视就退回 LITE。当前只发一个免费包，按 ABI 拆成 `armeabi-v7a` 与 `arm64-v8a` 两个 APK。

---

## 为什么老电视也能用

这套客户端最早是为一台小米电视 4A 做的，下面这些数字来自真实服务器和真实片库，不是拍脑袋的兼容假设。现在它已经是通用客户端，但这些约束仍然是默认行为——这正是它和其它 TV 客户端不一样的地方。

| 约束 | 实测结果 | 客户端怎么做 |
|---|---|---|
| 服务器转码 | `SupportsTranscoding: false` | 只直连原始文件，选源时优先挑能直放的 |
| 片库编码 | 约 46% E-AC3、21% DTS、25% 10bit HEVC | 硬解优先，失败切 FFmpeg 软解，再失败换下一个片源 |
| 设备身份 | Emby / Jellyfin 可启用设备白名单，未授权返回 403 | DeviceId 是可见、可改的设置项 |
| 运行环境 | heap 上限约 128MB | 原生 View + RecyclerView，不用 Compose / Leanback，图片与列表都控内存 |
| 遥控器 | 只有 D-pad，没有鼠标和键盘 | 全路径焦点；高级选项默认隐藏，扫码代替打字 |

把 Kodi 级的解码兜底，塞进一个只有四个页面的极简壳里——同时保留对现代电视的完整能力。

---

## 核心能力

- **双后端**：启动时探测 Emby / Jellyfin；端点、认证、图片参数、直链方式由 `ServerProfile` 描述，上层只依赖 `MediaServer` 接口。
- **手机扫码输入**：登录页和搜索页在局域网内起一次性小服务，手机扫二维码填账号或片名，电视不用再用遥控器打字。服务只在对应页面存活，URL 带随机 token。
- **动态媒体库标签**：顶部标签来自 `/Users/{uid}/Views`，服务端加库、改名后刷新即可见；不用的库可以在设置里隐藏。
- **首页不「闪一下」**：从详情或播放器返回时复用本地缓存，只更新进度，不重新拉列表、不丢焦点。
- **自动选源**：按编码、分辨率、位深、音轨、码率、容器、直连能力打分；中文音轨优先，未知流信息直接降到最低。设置里可切「平衡 / 画质优先 / 流畅优先」。
- **解码自动降级**：硬解优先（`EXTENSION_RENDERER_MODE_ON`），失败切 FFmpeg 软解，再失败换下一个片源；全程不弹「请选择解码方式」。
- **进度互通**：播放开始、每 10 秒、停止时回报服务端；详情页返回后刷新进度。
- **大屏适配**：4K 低密度电视（把自己报成 `density=1.0`）会自动放大卡片并重算列数，不会缩在屏幕一角；设置里可手动覆盖「界面密度」。
- **可诊断**：播放失败按网络 / 渲染器 / 格式 / 音频输出归类；设置里能看到设备能力、运行时档位、屏幕参数、当前预设和最近的失败记录。
- **老电视友好**：全局崩溃兜底会在 2 分钟内最多重启 3 次并回到首页；图片缓存按运行时档位限制。
- **中文错误提示**：设备未授权、网络超时、账号错误、片源不可播都有明确提示，不黑屏、不闪退。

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

## 架构总览

<p align="center">
  <img src="docs/assets/generic-architecture.svg" alt="JebyTV 通用化架构" width="1000">
</p>

图中 **Pro 档是后续可选项，当前没有发布**：现在只有一个免费包，内部按设备能力分 LITE / STANDARD 两档。Compose 外壳、libmpv 引擎、HDR 与音频直通细项都还没有进入交付物。

服务端只提供文件流。客户端负责认证、浏览、选源、解码和进度回报；服务端差异收在 `EmbyAdapter` / `JellyfinAdapter` 与 `ServerProfile` 里，不散落在界面代码中。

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

「画质优先 / 流畅优先」预设会调整分辨率惩罚和码率上限，「平衡」完全等价于上表。

---

## 技术栈

| 层 | 选型 | 版本 / 说明 |
|---|---|---|
| 服务端 | Emby / Jellyfin | 自动探测；`MediaServer` 接口 + `ServerProfile` |
| 语言 | Kotlin | 2.2.10 |
| 构建 | AGP + Gradle | 8.11.1 / 8.14.8 |
| SDK | compile / target / min | 36 / 34 / 23 |
| ABI | `armeabi-v7a` + `arm64-v8a` | 按 ABI 拆成两个 APK |
| 运行时档位 | LITE / STANDARD | 由设备能力自动判定 |
| 播放器 | Media3 ExoPlayer | 1.11.1（1.12+ 要求 minSdk 24） |
| 软解扩展 | nextlib-media3ext | 1.11.1-0.19.0，提供 DTS / TrueHD / AV1 / ASS 等 |
| 网络 | OkHttp + media3-datasource-okhttp | 4.12.0 |
| 序列化 | kotlinx-serialization-json | 1.7.3 |
| 协程 | kotlinx-coroutines-android | 1.8.1 |
| 图片 | Coil | 2.7.0，关闭淡入，按档位限制内存缓存 |
| UI | 原生 View + RecyclerView | 不用 Compose / Leanback |
| 二维码 | ZXing core | 3.4.1，本地 jar，离线可构建 |

---

## 构建与安装

需要 JDK 17、Android SDK Platform 36、Build-Tools 36.0.0、Gradle 8.14.8。工程不需要 NDK，FFmpeg 动态库来自 nextlib AAR。

```bash
# 在工程根目录执行
gradle assembleDebug

# 安装到电视（把地址换成你的电视）
adb connect <电视IP>:5555
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

> APK 按 ABI 拆成两个：`app-arm64-v8a-debug.apk` 与 `app-armeabi-v7a-debug.apk`。小米电视 4A 这类 32 位设备要装后者，装错会提示 `INSTALL_FAILED_NO_MATCHING_ABIS`。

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
2. 填写服务器地址、用户名、密码；或者用手机扫屏幕上的二维码填写（手机和电视需在同一局域网）。服务端类型会自动探测，不用选。
3. 如果服务端启用了设备白名单，把屏幕上显示的 **设备 ID** 发给服务器管理员授权；未授权时接口会返回 `403 invalid device identity`。设备 ID 每台机器独立生成（16 位十六进制），首次登录失败时会直接显示在提示里。
4. 设置里可切换界面密度、选源策略、海报清晰度、字幕策略、顶部标签、默认音轨/字幕语言和 DeviceId。高级选项都收在二级菜单，首页保持极简。

---

## 目录结构

```text
JebyTV/
├── app/
│   ├── libs/                       # 本地 ZXing jar
│   └── src/main/
│       ├── java/com/remby/tv/
│       │   ├── api/                # Emby / Jellyfin 适配与统一模型
│       │   ├── capability/         # 设备能力探测、运行时档位
│       │   ├── data/               # 会话、选源、筛选、语言偏好
│       │   ├── net/LanBridge.kt    # 手机扫码输入通道
│       │   ├── settings/           # 界面密度、选源、海报预设
│       │   └── ui/                 # 登录 / 首页 / 详情 / 播放器
│       └── res/                    # 布局、 drawable、主题
├── docs/assets/                    # README 配图
├── build.gradle.kts
├── settings.gradle.kts
└── gradle.properties
```

---

## 已知边界

- 支持 Android 6.0 / API 23 起，32 位与 64 位；小米电视 4A 上实测过，其它老设备仍需重新验证解码组合和内存参数。
- 兼容常见 Emby / Jellyfin 部署，但服务端的播放路径、图片参数、搜索上限等细节因版本而异，不能保证所有实例行为一致。
- 服务端不转码，4K 或高于 20 Mbps 的片源仍可能卡顿。
- Compose 外壳、libmpv 引擎、HDR / 音频直通细项尚未发布，当前免费包只有 LITE / STANDARD 两档。
- 当前界面文案是中文。
- README 中的截图来自真实片库，仅用于展示界面。

---

## 许可与致谢

本项目是第三方独立客户端，与 Emby、Jellyfin 官方无关。播放能力来自 [Media3](https://developer.android.com/media/media3)、[nextlib-media3ext](https://github.com/anilbeesetti/nextlib) 与 FFmpeg。

代码以 **GNU GPL v3.0** 发布，全文见 [LICENSE](LICENSE)。Copyright (C) 2026 yoyo。

选 GPL 不是偏好，是被依赖决定的：`nextlib-media3ext` 是 GPL-3.0，APK 里打包的 `libavcodec`、`libavformat`、`libass` 等原生库由它带入。GPL-3.0 要求衍生作品整体以同一协议发布，所以这个客户端不能单独采用 MIT 或 Apache-2.0。

分发 APK 时请一并提供对应源码；修改后再分发，同样保持 GPL-3.0。其余依赖（AndroidX、Media3、OkHttp、Coil、ZXing）均为 Apache-2.0，与 GPL-3.0 兼容。
