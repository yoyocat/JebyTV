<p align="center">
  <img src="docs/assets/banner.svg" alt="JebyTV banner" width="820">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.2.10">
  <img src="https://img.shields.io/badge/Media3-1.11.1-4285F4" alt="Media3 1.11.1">
  <img src="https://img.shields.io/badge/Emby%20%2B%20Jellyfin-4285F4" alt="Emby and Jellyfin">
  <img src="https://img.shields.io/badge/minSdk-23-34A853" alt="minSdk 23">
  <img src="https://img.shields.io/badge/ABI-32%20%2F%2064-F5C842" alt="32-bit and 64-bit ABIs">
  <img src="https://img.shields.io/github/downloads/yoyocat/JebyTV/total?label=%E7%B4%AF%E8%AE%A1%E4%B8%8B%E8%BD%BD&color=0369A1&logo=github&logoColor=white" alt="累计下载次数">
</p>

<p align="center">
  <strong>中文</strong> · <a href="README.en.md">English</a>
</p>

# JebyTV（捷播TV）

一个通用的 **Emby / Jellyfin Android TV 客户端**，最低 **Android 6.0 / API 23**，32 位和 64 位电视都能装。

全自动选源、选音轨、选字幕——遥控器上点几下就能开始观影，老人都会用。自动适配电视性能，新电视火力全开，老设备也不卡顿。

<p align="center">
  <a href="https://github.com/yoyocat/JebyTV/releases/latest"><img src="docs/assets/badge-download-cn.svg" alt="下载 APK" height="44"></a>
</p>

---

## 界面一览

<p align="center">
  <img src="docs/assets/home.jpg" alt="首页：继续观看与最近添加" width="560"><br>
  <sub>首页：继续观看、最近添加、媒体库标签</sub>
</p>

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

- **装上就能用**：自动识别 Emby / Jellyfin，自动适配电视性能，无需手动配置。
- **遥控器零打字**：登录和搜索都能用手机扫码输入。
- **自动选源与解码**：按画质、音轨、码率挑最优片源，中文音轨优先；硬解失败自动切软解、再换源，全程不弹窗。
- **媒体库标签**：跟随服务端自动同步，不用的库可在设置里隐藏。
- **进度与连播**：观看进度与服务端实时同步，支持自动连播和跳过片尾。
- **大屏适配**：4K / 8K 布局自动适配，老电视也不卡。
- **问题可查**：中文错误提示，播放失败有明确原因；设置里能看设备状态和失败记录。

---

## 架构总览

<p align="center">
  <img src="docs/assets/generic-architecture.svg" alt="JebyTV 通用化架构" width="1000">
</p>

图中 Pro 档当前没有发布。Compose 外壳、libmpv 引擎、HDR 与音频直通目前都还没做，将与 Pro 版一同发布。

## 技术栈

| 层 | 选型 | 版本 / 说明 |
|---|---|---|
| 服务端 | Emby / Jellyfin | 自动探测；`MediaServer` 接口 + `ServerProfile` |
| 语言 | Kotlin | 2.2.10 |
| 构建 | AGP + Gradle | 8.11.1 / 8.14.8 |
| SDK | compile / target / min | 36 / 34 / 23 |
| ABI | `armeabi-v7a` + `arm64-v8a` | 按 ABI 拆成两个 APK |
| 播放器 | Media3 ExoPlayer | 1.11.1（1.12+ 要求 minSdk 24） |
| 软解扩展 | nextlib-media3ext | 1.11.1-0.19.0，提供 DTS / TrueHD / AV1 / ASS 等 |
| 网络 | OkHttp + media3-datasource-okhttp | 4.12.0 |
| 序列化 | kotlinx-serialization-json | 1.7.3 |
| 协程 | kotlinx-coroutines-android | 1.8.1 |
| 图片 | Coil | 2.7.0，关闭淡入，按设备内存限制缓存 |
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
4. 设置里可切换界面密度、选源策略、海报清晰度、字幕策略、自动连播、跳过片尾、顶部标签、默认音轨/字幕语言和 DeviceId。高级选项都收在二级菜单，首页保持极简。

---

## 目录结构

```text
JebyTV/
├── app/
│   ├── libs/                       # 本地 ZXing jar
│   └── src/
│       ├── main/
│       │   ├── java/com/remby/tv/
│       │   │   ├── App.kt          # 进程级单例，持有会话与缓存
│       │   │   ├── api/            # Emby / Jellyfin 适配与统一模型
│       │   │   ├── capability/     # 设备能力探测与自适应参数
│       │   │   ├── data/           # 账号、会话、选源、筛选、字幕策略、标签顺序
│       │   │   ├── net/            # 扫码输入通道、服务器地址解析
│       │   │   ├── player/         # 缓冲规划、失败分类、跳过片尾、剧集队列
│       │   │   ├── settings/       # 界面密度、播放选项、字幕样式、预设
│       │   │   ├── ui/             # 登录 / 首页 / 详情 / 播放器
│       │   │   └── util/           # 时长换算、集数标签
│       │   └── res/                # 布局、drawable、主题
│       └── test/                   # 选源、账号、播放策略等单元测试
├── docs/
│   ├── assets/                     # README 配图
│   ├── design-notes.md             # 设计决策与踩坑记录
│   └── 实现计划.md、通用化方案.md    # 阶段性方案，历史存档
├── scripts/                        # 本机打包、签名 Secrets 设置
├── tools/                          # 开发期辅助脚本
├── build.gradle.kts
├── settings.gradle.kts
└── gradle.properties
```

---

## 已知边界

- 支持 Android 6.0 / API 23 起，32 位与 64 位；小米电视 4A 上实测过，其它老设备仍需重新验证解码组合和内存参数。
- 兼容常见 Emby / Jellyfin 部署，但服务端的播放路径、图片参数、搜索上限等细节因版本而异，不能保证所有实例行为一致。
- 服务端不转码，4K 或高于 20 Mbps 的片源仍可能卡顿。
- Compose 外壳、libmpv 引擎、HDR / 音频直通细项尚未发布，当前只有一个免费包。
- 当前界面文案是中文。
- README 中的截图来自真实片库，仅用于展示界面。

---

## 许可与致谢

本项目是第三方独立客户端，与 Emby、Jellyfin 官方无关。播放能力来自 [Media3](https://developer.android.com/media/media3)、[nextlib-media3ext](https://github.com/anilbeesetti/nextlib) 与 FFmpeg。

代码以 **GNU GPL v3.0** 发布，全文见 [LICENSE](LICENSE)。Copyright (C) 2026 yoyo。

分发 APK 时请一并提供对应源码；修改后再分发，同样保持 GPL-3.0。其余依赖（AndroidX、Media3、OkHttp、Coil、ZXing）均为 Apache-2.0，与 GPL-3.0 兼容。
