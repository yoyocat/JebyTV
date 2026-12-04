# RembyTV —— 为小米电视 4A 定制的 Emby 客户端（v2 · 基于实测）

> v1 的方案假设"服务器能转码，客户端只播 H.264+AAC"。
> **实测证明这个假设是错的**：你的服务器完全不转码。
> 本版是基于真实服务器 + 真实设备重新推导的方案。

---

## 0. 三个结论

**① 服务器不转码，一行都不转。**
`SupportsTranscoding: false`。就算客户端上报"我只会 H.264"，它照样只给原始文件直链。

**② 所以客户端必须"自己什么都能解"。**
这不是优化问题，是能不能看的问题。你的片库里有 **21% 是 DTS 音轨**，而电视没有 DTS 解码器 → 这 21% 用任何"只用系统解码器"的 App 都必然没声音。

**③ 服务器有设备白名单，DeviceId 不对就 403。**
这就是你之前遇到的"请求头限制"。不是请求头格式问题，是 **DeviceId 必须在面板授权列表里**。
（实测：随便编的 id → `403 invalid device identity`；用 remby 算出来的 id → 全部 200。）

结论：**技术栈 = Media3 + FFmpeg 软解（nextlib）+ 原生 View 极简 UI，APK 约 14MB。**

---

## 1. 服务器实测档案

全部是刚才用你的账号实际打出来的结果，不是推测。

| 项目 | 实测值 | 影响 |
|---|---|---|
| 版本 | Emby **4.9.5.0**（`BIGMEEmby`，Linux） | 标准 API 可用 |
| 账号 | `wyy123`，**非管理员** | 部分管理接口不可用 |
| 转码 | **`SupportsTranscoding: false`** | ★ 决定性约束 |
| 源类型 | `.strm` → `http://127.0.0.1:8080/<分类>/...mkv` | 网盘聚合面板，不是本地文件 |
| 播放地址 | `/videos/{id}/original.mkv?DeviceId=&MediaSourceId=&api_key=` | 注意是**小写** `videos`，非标准 Emby 的 `/Videos/{id}/stream` |
| Range | ✅ `206 Partial Content` | 能拖进度条 |
| 带宽 | **20.3 Mbps**（PC 侧实测，下载 8MB/3.1s） | 1080p 够，4K 紧张 |
| 延迟 | **RTT 205ms**（电视 ping Cloudflare） | 起播慢，小分片请求吃亏 |
| 列表元数据 | `Fields=MediaStreams` 可用，返回 5 条流 | ★ 能提前知道编码 |

### 接口可用性（实测，直接抄进代码）

| 接口 | 状态 | 备注 |
|---|---|---|
| `POST /Users/AuthenticateByName` | ✅ 200 | |
| `GET /Users/{uid}/Items` | ✅ 200 | **必须用授权 DeviceId** |
| `GET /Users/{uid}/Items/Resume` | ✅ 200 | 继续观看 |
| `GET /Users/{uid}/Items/Latest` | ✅ 200 | 最近添加 |
| `GET /Shows/NextUp` | ✅ 200 | 下一集 |
| `GET /Items?ParentId=&Recursive=` | ✅ 200 | 分库浏览 |
| `GET /Items?SearchTerm=` | ✅ 200 | 搜索 |
| `POST /Items/{id}/PlaybackInfo` | ✅ 200 | 返回 `DirectStreamUrl` |
| `POST /Sessions/Playing` | ✅ 204 | 进度回报 |
| `POST /Sessions/Playing/Progress` | ✅ 204 | |
| `POST /Sessions/Playing/Stopped` | ✅ 204 | |
| `POST /Sessions/Capabilities/Full` | ✅ 204 | |
| `GET /Items/{id}/Images/Primary?tag=` | ✅ 200 | **必须带 `?tag=`**，否则 500 |
| `GET /Users/{uid}/Views` | ✅ 200 | 库列表 |
| `GET /System/Info` | ✅ 200 | |

> 所有上面标 ✅ 的接口，在 DeviceId 未授权时全部返回 `403 invalid device identity`。
> 所以「能不能用」取决于设备授权，不取决于接口。

### 片库真实编码分布（24 条随机采样）

| 维度 | 分布 |
|---|---|
| 视频编码 | **h264 = 12**（50%）、**hevc = 11**（46%）、mpeg2video = 1 |
| 音频编码 | **eac3 = 11**（46%）、**dts = 5**（21%）、aac = 4、ac3 = 3、flac = 1 |
| 分辨率 | 1080p = 15、2160p = 3、其余非标（800/804/1032/1036/1608）= 6 |
| 位深 | 8bit = 18、**10bit = 6**（25%） |
| 体积 | 0.5GB ~ 19.9GB，平均约 4GB |

**这张表决定了整个技术选型：**
- `dts` 21% → 电视没有 DTS 解码器 → **必须软解**
- `eac3` 46% → 电视有 `AML.google.ec3.decoder`（Dolby UDC）→ 大概率硬解可播，但要验证
- `hevc 10bit` 25% → S905 支持 HEVC Main10 硬解，应该可以
- `2160p` 12% → 硬解支持但 1.6GB 内存吃紧，且 20Mbps 带宽是瓶颈

---

## 2. 设备档案（v1 已测，保留）

| 项目 | 实测值 |
|---|---|
| 型号 | Xiaomi MiTV4A（`matrix`） |
| SoC | Amlogic `gxbaby`（S905 系列），4×A53 @1.512GHz |
| ABI | **仅 armeabi-v7a**（`/system/lib64` 为空） |
| 内存 | 1667MB 总 / **heap 上限 128MB** |
| 系统 | Android **6.0.1 / API 23**，2018-08 编译 |
| 屏幕 | 1920×1080 @ 320dpi，**唯一模式 60Hz** |
| 网络 | WiFi 5G，eth0 未插 |
| 视频硬解 | H.264 / HEVC / MPEG2 / MPEG4 / VC1 / WMV3 |
| **无** | **AV1、VP9 高清**（VP9 软解限 1280×1280） |
| 音频硬解 | AAC / MP3 / FLAC / Vorbis / Opus / **AC3 / E-AC3** |
| **无** | **DTS**（`media_codecs.xml` 只有 `audio/dtshd`，没有 `audio/vnd.dts`） |
| 音频输出 | 仅 speaker（无 ARC） |

### 一个额外发现

调试时抓到 `com.supertws.dubokutv` 用 **Media3 1.10.0** 在这台电视上跑，然后崩在：

```
ExoPlayerImplInternal: Playback error
androidx.media3.exoplayer.ExoPlaybackException: Unexpected runtime error
    at android.media.MediaCodec.native_flush(Native Method)
    at android.media.MediaCodec.flush(MediaCodec.java:1948)
Disable failed.
```

这是 **Amlogic + Android 6 的经典坑**：解码器 flush 时 native 崩。含义：
- 不能频繁重建/切换解码器（例如切音轨、切字幕轨时重建）
- `seek` 时不要走"重建解码器"路径
- 必须全局捕获 `ExoPlaybackException` 并降级重试，不能让它把 App 带崩

**顺带证明了一件事：Media3 1.10.0 在这台 API 23 设备上能正常加载运行**，所以 1.11.1 也可用。

---

## 3. 为什么市面上的 App 都不行（修正版）

| 方案 | 真正的失败点 |
|---|---|
| Emby for Android TV | ①设备白名单过不去（403）；②DTS 片源无声；③Leanback 海报墙在 128MB 堆上 OOM |
| Kodi + Emby 插件 | 播放内核其实很强（自带 FFmpeg 全解码，DTS 没问题），但 UI 是给发烧友的，1.6GB 上启动慢、操作深 |
| VLC / MX Player | 解码能力够，但**没有 Emby 库概念**，且不认这个面板的设备授权 |
| TVBox 类 | 元数据/进度不互通，随时跑路 |

**核心矛盾：解码能力强的（Kodi/VLC）UI 难用；UI 好看的（官方 App）解不了 DTS，还过不了设备白名单。**

我们要做的就是：**把 Kodi 的解码能力（FFmpeg 软解）塞进一个只有三个页面的壳里。**

---

## 4. 架构

既然服务器不转码，架构就变成：**客户端全权负责解码，服务器只提供文件流。**

```
┌──────────────────────────────────────┐
│  RembyTV (电视端)                     │
│                                      │
│  ① 登录（带授权 DeviceId）            │
│  ② /Users/{uid}/Items/Resume  → 继续观看
│  ③ /Items?ParentId=  → 分库浏览        │
│  ④ PlaybackInfo → DirectStreamUrl     │
│  ⑤ Media3 播放                         │
│     ├─ 视频 → MediaCodec 硬解          │
│     └─ 音频 → 硬解优先，DTS/TrueHD 走 FFmpeg 软解
│  ⑥ /Sessions/Playing/Progress 回报进度  │
└──────────────────────────────────────┘
                    │  HTTP Range（206）
                    ▼
┌──────────────────────────────────────┐
│  Emby 4.9.5.0 (BIGMEEmby)            │
│  /videos/{id}/original.mkv           │
│  → 127.0.0.1:8080 网盘聚合代理         │
└──────────────────────────────────────┘
```

### 五条设计原则

1. **不要上报 DeviceProfile**。这服务器不读，写了也没用，白白增加复杂度。
2. **解码能力在本地做决策**，不在服务器。播放前读 `MediaStreams` 判断，决定用硬解还是软解。
3. **一切不可播的情况都要有中文提示**，不能黑屏或闪退。
4. **设备身份是硬门槛**，做进首屏配置，别让用户猜。
5. **用户永远不做选择**。选片源、选清晰度、选音轨、选字幕——全部自动。老人只需要按「播放」和「返回」。

---

## 5. 技术栈（版本已按实测锁定）

| 层 | 选型 | 版本 | 理由 |
|---|---|---|---|
| 语言 | Kotlin | 2.0.x | |
| 构建 | AGP + Gradle | **8.11.1 / 8.13** | Media3 1.11.1 要求 compileSdk 36，AGP 8.7 最高只到 35 |
| **minSdk** | **23** | — | 设备就是 API 23 |
| targetSdk | 34 | — | 不用 35 |
| compileSdk | **36** | — | ★ 实测强制要求，用 35 会构建失败 |
| **ABI** | **仅 armeabi-v7a** | — | 设备纯 32 位 |
| 播放器 | **Media3 ExoPlayer** | **1.11.1** | 设备已验证 1.10.0 可跑；不要用 1.12+（minSdk 24） |
| **软解扩展** | **nextlib-media3ext** | **1.11.1-0.19.0** | ★ 必选，见下 |
| 网络 | OkHttp | 4.12.0 | + media3-datasource-okhttp |
| JSON | kotlinx.serialization | 1.6.3 | |
| 图片 | Coil | 2.7.0 | 关淡入动画 |
| UI | 原生 View + RecyclerView | — | 不用 Compose / Leanback |

### 关于 nextlib-media3ext（这次是必选项，不是可选项）

已经下载 AAR 验证过：

```
jni/armeabi-v7a/libavcodec.so     5.2 MB
jni/armeabi-v7a/libavformat.so    2.1 MB
jni/armeabi-v7a/libass.so         2.4 MB
jni/armeabi-v7a/libswscale.so     0.8 MB
jni/armeabi-v7a/libavutil.so      0.6 MB
jni/armeabi-v7a/libswresample.so  0.1 MB
jni/armeabi-v7a/libmedia3ext.so   0.2 MB
--------------------------------------------
armeabi-v7a 合计 11.3 MB
```

- **`minSdk = 23`**（读源码 `media3ext/build.gradle.kts` 确认）→ 正好匹配
- **`abiFilters` 含 `armeabi-v7a`** → 正好匹配
- 提供：音频 AC3 / EAC3 / **DTS** / TrueHD / MLP；视频 H.264/HEVC/VP8/VP9/**AV1(dav1d)**；字幕 ASS/SSA/PGS/VobSub

**关键配置**：必须用 `EXTENSION_RENDERER_MODE_ON`（**不能** `PREFER`），让 MediaCodec 硬解优先，FFmpeg 只做兜底。否则 1080p HEVC 会掉进软解，A53 直接卡死。

```kotlin
val renderersFactory = NextRenderersFactory(context).apply {
    setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
    setEnableDecoderFallback(true)
}
```

### APK 体积预算

| 项 | 大小 |
|---|---|
| 应用代码 + 资源 | ~3 MB |
| Media3 全家桶 | ~3 MB |
| nextlib v7a so | ~7 MB（压缩后） |
| **合计** | **约 13–14 MB** |

电视剩 2.9GB，完全够。

### 仍然不要用

- ❌ Compose（+4MB、+30MB 内存，128MB 堆扛不住）
- ❌ Leanback（主题冲突、体积大、维护模式）
- ❌ 自建 FFmpeg 扩展（要 NDK + 交叉编译，nextlib 已经给了现成的）
- ❌ libVLC（50MB+，且我们已经有 FFmpeg 音频了）

---

## 6. 播放链路（核心逻辑）

### 第零步：自动选源（用户完全不参与）

**老人不知道也不该知道"选哪个版本"。** 选源是系统的事。

实测：30 条里 **22 条只有 1 个版本，8 条有 2 个版本** —— 也就是说 27% 的片真的需要选，而且选错的后果很实在。

真实多版本样本（直接从服务器拉的）：

| 情况 | 版本 A | 版本 B | 该选谁 |
|---|---|---|---|
| 探测 vs 未探测 | mkv / h264 1080p 8bit / eac3 / 5.56GB | **无 MediaStreams** / 14.62GB | **A** —— B 什么都不知道，等于赌 |
| 码率差 3 倍 | h264 804p **8bit** / dts / 10.00GB | h264 804p **10bit** / dts / 3.47GB | **B** —— 10bit 在 S905 上几乎无损，但 10GB≈30Mbps 会卡 |
| 分辨率 vs 带宽 | hevc **804p** 10bit / truehd / 7.73GB | hevc **1608p** 10bit / ac3 / 26.89GB | **A** —— 低分辨率、小体积、ac3 还能硬解 |
| 4K vs 1080p | hevc 2160p 10bit / eac3 / 1.43GB | strm 未探测 | **A**（B 不可知） |

**打分算法**（分数高者胜，同分取体积小的）：

```kotlin
fun score(src: MediaSource, runtimeTicks: Long): Int {
    var s = 100

    // ① 没有元数据 = 不可知 = 基本淘汰
    if (src.mediaStreams.isEmpty()) return -200

    val v = src.videoStream
    val a = src.audioStream

    // ② 视频编码可播性
    s -= when (v.codec) {
        "h264", "mpeg2video" -> 0
        "hevc" -> 4                 // 硬解可用，但解码器负载略高
        else -> 150                 // av1 / vp9 高清 → 软解会卡，直接淘汰
    }

    // ③ 分辨率：1080p 是这台机器的甜点
    s -= when {
        v.height > 1600 -> 45       // 4K / 1608p：内存 + 带宽双重压力
        v.height > 1080 -> 15
        else -> 0
    }

    // ④ 位深：10bit 硬解支持，扣分很轻
    if (v.bitDepth > 8) s -= 8

    // ⑤ 音频：需要软解的扣分（能解，但多一层风险）
    s -= when (a.codec) {
        "dts", "mlp" -> 14
        "truehd" -> if (a.channels > 6) 22 else 14
        else -> 0                   // aac/mp3/flac/ac3/eac3 都能硬解
    }

    // ⑥ 带宽：20Mbps 是实测上限，超过 12Mbps 开始线性扣分
    val seconds = runtimeTicks / 10_000_000.0
    val mbps = if (seconds > 0) src.size * 8 / seconds / 1_000_000 else 0.0
    if (mbps > 12) s -= ((mbps - 12) * 3).toInt()

    // ⑦ mp4 比 mkv 稍稳
    if (src.container == "mp4") s += 2

    return s
}
```

> **为什么分辨率排在编码前面**：实测带宽只有 20Mbps，4K 片源普遍 17–30Mbps，卡顿是必然的。宁可降分辨率也不要卡。

### 选完之后：自动换源（用户也不参与）

```
选最优源播放
  ├─ 成功 → 正常播
  └─ 失败（解码器报错 / 3 秒无画面 / HTTP 5xx）
       ├─ 还有下一个源 → 静默切换，屏幕只显示"正在重试…" 1 秒
       ├─ 没有源了     → 试软解全开（AV1/VP9 也上）
       └─ 还是失败     → 才弹一句中文："这部片子暂时播不了，换一部试试吧"
```

**全程不出现"请选择片源/清晰度"的对话框。** 老人只需要按一个键。

### 列表层也要过滤

只有"至少有一个可播源"的条目才显示在首页。

- 默认：**隐藏不可播条目**（老人根本不会点进去踩坑）
- 设置里给一个开关「显示全部影片」，给懂行的人用

这样"点了半天放不出来"这件事从根上消失了 —— 因为**不可播的片根本不出现在列表里**。

### 第一步：拿地址

```
POST /Items/{id}/PlaybackInfo?UserId={uid}&StartTimeTicks={resume}
Body: { "MaxStreamingBitrate": 20000000 }

→ MediaSources[0].DirectStreamUrl
  = /videos/{id}/original.mkv?DeviceId=..&MediaSourceId=mediasource_{id}&PlaySessionId=..&api_key=..
```

**必须用返回的 URL 原样拼接**，不要自己拼 `/Videos/{id}/stream` —— 这个面板改过路径。

### 第二步：判断能不能播（本地决策）

```kotlin
fun pickDecoder(ms: MediaSource): Plan {
    val v = ms.videoStream
    val a = ms.audioStream

    val videoOk = when (v.codec) {
        "h264" -> v.height <= 1080
        "hevc" -> v.height <= 1080 && v.bitDepth <= 8      // 10bit/4K 走"冒险模式"
        "mpeg2video" -> true
        else -> false                                       // av1/vp9 → 软解或提示
    }
    val audioSoft = when (a.codec) {
        "aac", "mp3", "flac", "opus", "vorbis" -> false     // 硬解/内置
        "ac3", "eac3" -> false                              // 有 Dolby UDC，先试硬解
        "dts", "truehd", "mlp" -> true                      // ★ 必须软解
        else -> true
    }
    return Plan(videoOk, audioSoft)
}
```

### 第三步：播

```kotlin
val mediaItem = MediaItem.Builder()
    .setUri(directStreamUrl)
    .setMimeType(if (url.endsWith(".mkv")) MimeTypes.VIDEO_MATROSKA else MimeTypes.VIDEO_MP4)
    .build()
```

> 显式设 `setMimeType` 很重要：URL 结尾带一堆 query，ExoPlayer 有时猜不出容器类型。

### 第四步：进度回报（每 10 秒）

```
POST /Sessions/Playing/Progress
{ "ItemId": "...", "MediaSourceId": "mediasource_...", "PlaySessionId": "...",
  "PositionTicks": 1234567890, "IsPaused": false, "CanSeek": true }
```

`1 秒 = 10,000,000 ticks`。停止时发 `/Sessions/Playing/Stopped`。

### 第五步：异常兜底（必须有）

| 异常 | 处理 |
|---|---|
| `ExoPlaybackException` (decoder init) | 换软解重试一次 |
| `MediaCodec.native_flush` 崩 | 全局 `Thread.setDefaultUncaughtExceptionHandler`，重启播放器 Activity |
| HTTP 403 | 提示"设备未授权，请在面板添加设备" |
| HTTP 5xx / 超时 | 提示"服务器繁忙"，提供重试按钮 |
| 播放 3 秒无画面 | 提示"该片源编码不支持"，回退到下一集 |

---

## 7. 界面（老人友好）

### 三个页面，没有第四个

| 页面 | 内容 | 可点元素 |
|---|---|---|
| 首页 | 「继续观看」大卡片 3 张 + 「全部影片」横排 | ≤ 8 |
| 详情 | 大封面 + 片名 + 年份 + 3 行简介 + 一个巨大「继续播放 01:23:45」 | 2 |
| 播放 | 全屏；OK 出控制条：进度条 + 后退10s / 暂停 / 前进10s | 3 |

### 尺寸（1080p / 320dpi）

| 元素 | 尺寸 |
|---|---|
| 页面标题 | 44sp |
| 卡片标题 | 30sp |
| 正文 | 26sp |
| 最小字号 | **≥ 24sp** |
| 焦点框 | 4dp `#FFD24A` + 卡片放大 1.06 |
| 卡片 | 继续观看 480×270dp；海报 220×330dp |

### 遥控器（只有 4 个键有用）

| 键 | 首页 | 播放中 |
|---|---|---|
| ← → | 移动焦点 | 快退/快进 10 秒 |
| ↑ ↓ | 换行 | — |
| OK | 播放 | 显示/隐藏控制条 |
| 返回 | 退出（二次确认） | 退出并记住进度 |

### 卡片上写什么（不是技术参数）

❌ **不要**：`1080p HEVC · DTS 5.1` —— 老人看不懂，而且这本来就不该他关心
✅ **要**：一个友好的画质词 + 进度条

| 自动选中的源 | 卡片角标 |
|---|---|
| 2160p | `4K` |
| 1080p | `高清` |
| < 1080p | `标清` |
| 未探测（从文件名猜） | 不显示角标，别瞎猜 |

角标只出现在卡片右下角，12sp 灰底白字，**不做任何交互**——它不是选择器，只是告诉你"这是高清"。

如果某部片所有版本都要软解（比如全是 DTS），也**不提示**。软解对 A53 来说只是 5-8% CPU，用户感知不到，提前吓唬他反而不好。

### 详情页：只有一个按钮

详情页只有一个大按钮：

```
┌────────────────────────────────┐
│                                │
│      [ 继续播放  01:23:45 ]     │   ← 唯一可点区域，占屏幕 1/3
│                                │
│      流浪地球 2 · 2023 · 高清    │
└────────────────────────────────┘
```

没有"选版本"、没有"选音轨"、没有"选字幕"。音轨默认取第一条（多数是国语/原声），字幕默认关。真要调，长按 OK 出一个二级菜单——但**默认路径上永远不出现**。

### 六个老人友好细节

1. 开机直进首页，Token 持久化，失败才弹登录
2. 第一行永远是「继续观看」，焦点停在上次那部
3. 按钮写「继续播放 01:23:45」，不写「续播」
4. 不做搜索框（改用「最近添加」+ 按字母分组）
5. 字幕默认关，字号可选「大 / 特大」
6. 关掉所有动画

---

## 8. 设备身份（这是这次最大的坑，单独说）

### 现象

| DeviceId | 结果 |
|---|---|
| 随便编的 `remby-tv-probe-01` | `403 invalid device identity` |
| remby 算出来的 `9e4de3fc8a50568d` | 全部 200 |

### remby 的算法

```rust
// crates/remby-core/src/emby.rs:175
let hostname = hostname::get()...;
let username = env::var("USERNAME")...;
let mut hasher = DefaultHasher::new();   // SipHash-1-3，key 固定 (0,0)
hostname.hash(&mut hasher);
username.hash(&mut hasher);
DEVICE_ID = format!("{:x}", hasher.finish());
```

这台机器算出 `9e4de3fc8a50568d`。**这个 id 已经在面板设备列表里**，所以能过。

### 对 TV App 的三个选择

| 方案 | 做法 | 优劣 |
|---|---|---|
| **A. 复用同一个 id**（推荐先用） | 硬编码 `9e4de3fc8a50568d` 或用电视的 hostname 算一个 | 立刻能用；缺点：PC 和电视被当成同一台设备，同时播放会打架；进度倒是天然同步 |
| **B. 面板加设备** | 让服务商在后台加一个设备位，拿到新 id 后填进 App | 最干净；需要找服务商 |
| **C. 面板自助解绑** | 如果面板有「设备管理」，把旧设备删掉，让电视登录时自动注册 | 不确定这面板有没有这个功能 |

**建议**：M0 阶段先用 A 跑通（证明链路），产品化时走 B。
App 里做成"设置 → 设备 ID"可编辑，别写死。

---

## 9. 工程结构

```
app/src/main/
├── AndroidManifest.xml
├── java/com/remby/tv/
│   ├── App.kt
│   ├── api/
│   │   ├── EmbyClient.kt        # OkHttp + 六个 X-Emby-* 头
│   │   ├── EmbyApi.kt           # 见第 1 节接口表
│   │   └── model/               # @Serializable
│   ├── data/
│   │   ├── Session.kt           # server / token / userId / deviceId
│   │   └── CodecLabel.kt        # 从 Path 解析 2160p/x265/DTS
│   ├── ui/
│   │   ├── home/HomeActivity.kt
│   │   ├── detail/DetailActivity.kt
│   │   └── player/PlayerActivity.kt   # ★ 软硬解决策 + 进度回报
│   └── util/Ticks.kt
└── res/
```

### 依赖

```kotlin
android {
    namespace = "com.remby.tv"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        minSdk = 23
        targetSdk = 34
        ndk { abiFilters += "armeabi-v7a" }
    }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("io.github.anilbeesetti:nextlib-media3ext:1.11.1-0.19.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    implementation("io.coil-kt:coil:2.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
}
```

> 不需要 `media3-exoplayer-hls` —— 这服务器不给 HLS，只给原始文件。

### 必须的 6 个请求头

```kotlin
val auth = "MediaBrowser Client=\"Emby\", Device=\"remby\", " +
           "DeviceId=\"$deviceId\", Version=\"4.8.0.80\", Token=\"$token\""
// 每个请求都带上：
X-Emby-Authorization: $auth
X-Emby-Token: $token
X-Emby-Client: Emby
X-Emby-DeviceId: $deviceId
X-Emby-DeviceName: remby
X-Emby-Version: 4.8.0.80
```

### Android 6 的三个坑

1. **TLS 信任库不含 ISRG Root X1**（Let's Encrypt）→ 这台服务器用的是 Cloudflare 证书，**目前能过**；但要在 `network_security_config.xml` 里预留
2. **targetSdk 34 默认禁明文** → 如果以后换回内网 HTTP，需要 `usesCleartextTraffic`
3. **只支持到 TLS 1.2** → 服务器侧不要强制 TLS 1.3

---

## 10. 下载清单

### 必需（约 6GB 磁盘）

| # | 工具 | 版本 | 用途 | 地址 | 体积 |
|---|---|---|---|---|---|
| 1 | **JDK 17** | Temurin 17 LTS x64 | AGP 8.x 强制 | https://adoptium.net/temurin/releases/?version=17 | 180MB |
| 2 | **Android Studio** | 最新稳定版 | 含 SDK Manager | https://developer.android.com/studio | 1.2GB |
| 3 | SDK Platform | Android 15 (API 35) | compileSdk | SDK Manager 勾选 | 90MB |
| 4 | SDK Build-Tools | 35.0.0 | 打包 | SDK Manager 勾选 | 55MB |
| 5 | SDK Platform-Tools | ≥35 | 你现在的 adb 是 2016 年的 1.0.32 | SDK Manager 勾选 | 10MB |
| 6 | Gradle 8.9 | — | wrapper 自动下 | 无需手动 | — |

### 强烈推荐

| # | 工具 | 用途 | 地址 |
|---|---|---|---|
| 7 | **scrcpy** | 电视画面投到电脑，鼠标调 UI | https://github.com/Genymobile/scrcpy/releases |
| 8 | **ffmpeg** essentials | 造测试片、查编码 | https://www.gyan.dev/ffmpeg/builds/ |

### 不需要（这次明确了）

- ❌ **NDK / CMake** —— nextlib 是预编译 AAR，已验证含 v7a so，不用自己编 FFmpeg
- ❌ Android TV 模拟器 —— 没有 Amlogic 解码器，测不出真问题
- ❌ libVLC / mpv 源码

### 已经帮你准备好的

| 文件 | 说明 |
|---|---|
| `tools/probe*.ps1` | 服务器探测脚本（认证 / 编码分布 / Range / 带宽 / 接口可用性） |
| `tools/nextlib.aar` | 已下载的软解库（23.7MB，含全 ABI） |
| `tools/streams.json` | 24 条真实片源的编码样本 |
| `tools/token.txt` | 当前 token + userId + deviceId |

---

## 11. 里程碑

| 阶段 | 内容 | 验收 |
|---|---|---|
| **M0 链路验证**（0.5 天） | 硬编码 DirectStreamUrl + Media3，播一个 h264+aac 的片子 | 全屏、能拖进度、logcat 看到 `OMX.amlogic.avc.decoder` |
| **M0.5 解码矩阵**（0.5 天） | 依次播：h264+aac / hevc10+dts / hevc+4k+eac3 / mpeg2+ac3 | 得到真实"能播/不能播"表，确认 nextlib 真的救回 DTS |
| **M1 打通业务**（2 天） | 登录 → 继续观看 → 详情 → PlaybackInfo → 播放 → 进度回报 | 换一部片能续播到上次位置 |
| **M2 极简 UI**（2 天） | 三页 + 焦点 + 大字号 + 编码角标 | 只用 4 个键走完"找到片→看完→退出" |
| **M3 打磨**（2 天） | 字幕、长辈模式、中文错误提示、崩溃兜底 | 拔网线有中文提示；解码器崩了能自愈 |
| **M4 加固**（可选） | AV1/VP9 软解、ASS 特效字幕、备用播放器 | 极端片源也能播 |

---

## 12. 风险与已知限制

| 风险 | 说明 | 应对 |
|---|---|---|
| **4K HEVC（12%）** | 硬解声称支持，但 1.6GB 内存 + 20Mbps 带宽是瓶颈 | 自动选源优先 1080p；只有 4K 时才用，且失败自动降级换源 |
| **AV1** | 样本里没有，但网盘片源随时可能上 AV1 | nextlib 的 dav1d 可软解 1080p（A53×4 大概 20-30fps，勉强） |
| **DTS（21%）** | 必须软解，A53 解 DTS 5.1 约 5-8% CPU，无压力 | nextlib 兜底 |
| **24p 抖动** | 只有 60Hz 模式 | **无解**，硬件限制 |
| **拖动进度慢** | MKV 的 Cues 常在文件尾，要 Range 到末尾；RTT 205ms | `SeekParameters.CLOSEST_SYNC` + 加大读超时 |
| **设备白名单** | 新 DeviceId 一律 403 | 见第 8 节，需面板授权 |
| **网盘源失效** | strm 指向的网盘文件可能被删 | 播放前 HEAD 一下，404 就提示"片源失效" |
| **minSdk 冲突** | 某些新 AndroidX 库要求 24 | 报错时降 `androidx.core` 到 1.13.x |

---

## 13. 还需要你确认

1. **设备白名单怎么加？** 面板后台（服务商给的那个网页）里有没有"设备管理"？能不能自助添加/解绑？
   → 决定 TV App 用方案 A 还是 B。
2. **要不要我直接用 `9e4de3fc8a50568d` 开跑？**
   → 能立刻验证链路，但 PC 和电视会共用同一设备位。
3. **片库里 4K 占比多少？** 我采样 24 条里 3 条是 2160p。如果实际更多，得把 4K 单独做成一个分类。

---

## 附：常用调试命令

```bash
export MSYS_NO_PATHCONV=1          # 关键！否则老 adb 会把 /sdcard 转成 Windows 路径
ADB="/d/download/YesStbTool-V6D2/win-x64/adb.exe"
D="192.168.10.117:5555"

$ADB -s $D install -r app-debug.apk
$ADB -s $D logcat -c && $ADB -s $D logcat | grep -iE "MediaCodec|ExoPlayer|ACodec|OMX|ffmpeg|decoder"
$ADB -s $D shell "screencap -p /sdcard/s.png" && $ADB -s $D pull /sdcard/s.png ./s.png
$ADB -s $D shell dumpsys meminfo com.remby.tv
```
