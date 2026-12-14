# JebyTV 设计笔记

代码里不写注释（见 `AGENTS.md`）。所有"为什么这么做"记在这里。

新增决定时按主题追加到对应章节，不要按时间堆在末尾。

---

## 0. 约束前提

所有设计都是围着这几条硬约束转的，改之前先确认它们还成立：

| 项 | 值 |
|---|---|
| 设备 | 小米电视 4A，Amlogic S905，Android 6.0.1 |
| ABI | 32 位（`armeabi-v7a`），64 位包只给新设备 |
| 堆 | 默认档 128MB，开了 `largeHeap` 之后上限 512MB（整机 1.67GB） |
| 面板 | 1080p |
| 网络 | 服务端在海外（Cloudflare），RTT 实测 205ms |
| 用户 | 家里老人。**不做任何选择，按一个键就能看** |

最后一条是产品原则，不是修辞：任何"请选择片源 / 解码方式 / 音轨"的对话框都算设计失败。

---

## 1. 播放

### 1.1 有界降级

一次播放尝试是 `(sourceIndex, softLevel)`。降级序列由 `PlaybackPolicy` 生成，**长度有限、必然终止**：

1. `AUTO`（硬解优先）
2. 失败一次 → 整体切 FFmpeg 软解
3. 再失败 → 换下一个片源
4. 所有片源都不行 → 明确告诉用户"换一部吧"

`shouldSkipSoftDecode` 只对三类失败跳过软解重试：`MIME_UNSUPPORTED`（容器都解不开，软解一样）、`AUDIO_SINK`（音频输出拿不下，换视频解码器没用）、`SOURCE`（片源本身坏了）。

**`NETWORK` 不跳过** —— 那正是"保位重载"该出场的时候，重建播放器往往就恢复了。

看门狗第一轮（30s 没出画）是唯一一次"重建播放器"的机会，之后只更新提示文字。连续 `MAX_WATCHDOG_ROUNDS` 轮还没出画就明确失败，不能让转圈永远转下去。

### 1.2 选源打分

`SourcePicker.score()` 的扣分顺序（方案第 5 节）：编码 → 分辨率 → 位深 → 音轨 → 码率。全部来自实测：

- 片库构成：21% DTS、25% HEVC 10bit、12% 4K
- S905 硬解上限：h264 / hevc 8~10bit / mpeg2
- 带宽天花板 20.3Mbps，超过 12Mbps 开始扣分

**分辨率按等效高度算，不能直接看 `height`。** 宽银幕片源上下裁过黑边：`3840×1776` 会被判成 1080p、`1920×888` 被判成 720p，用户看到的版本名整整错一档 —— 选"1080p"实际拿到 4K。规则是比 16:9 更宽的按宽度折算回 16:9，4:3 和竖屏原样用 height。

**音轨打分要按"真正会被播放的那条"算，不是第一条。** 007 那批片子是 English DTS-HD 打头、Chinese AC3 在后，按第一条算会把一部能硬解 AC3 的片子误判成"要软解 DTS-HD"。

**`.strm` 版本没探测过时，版本名是唯一的信息源。** 网盘聚合的片源在 Emby 里是 `.strm`，服务器只在真要播某个版本时才去 ffprobe 它。没探测过的版本 `MediaStreams` 为空、`Size=0`、`RunTimeTicks` 为空。原来的 `score()` 对空流直接返回 -200，所有版本同分，`maxByOrNull` 取列表第一个 —— 4K 排在前面就默认 4K，1080p 的电视白扛一路 4K。现在从版本名里解析 `2160p/1080p`、`H265/H264`，按同一套规则打分；名字也解析不出来才按"未知编码"扣 30 分，不再一票否决。

**大小只在探测过之后才有。** `Size=0` 时用 `码率 × 时长 / 8` 估一个，前缀 `≈`（和 remby 一样）；码率和时长也缺就留空，不编数字。补探测只在用户打开片源列表时发一次 `PlaybackInfo?MediaSourceId=...`，异步回来后就地刷新列表，不挡详情页加载；结果写回 `Repo` 的详情缓存，同一部片只探一次。

### 1.3 链路测速：这条路走不通

`App.linkMbps` **恒为 null**，没有任何地方写它。试过两条路，都不成立：

1. **HTTP Range 探测** —— 探测连接和播放抢带宽。同一台服务器同一个文件六次报 1.2 / 2.4 / 3.4 / 6.3 / 31.3 / 40.9 Mbps。改成时间窗后更糟：`bytes=4220 transfer=3761ms` → 0.0 Mbps。
2. **播放器的 `DefaultBandwidthMeter`** —— 播放器缓冲填满就停手，读数被当前片源码率卡住。1080p 播放时报 2.4 Mbps，同一时刻 wlan0 逐秒采样是 26~46 Mbps。

把它当容量用会立刻出事：选源上限被压成"当前这条流的码率"（越选越低，自我强化）；`lowBandwidth`（<8Mbps）永远成立，缓冲被砍一半反而更容易卡。

结论：**这条链路上量不到真实容量，宁可不量。** 选源一律走预设里的固定上限（12Mbps / 流畅优先 8Mbps）。

保留 `linkMbps` 这个接缝，是为了将来有办法在**空闲时**量一次（比如进详情页前静默测一段，不并发播放）。真要有那个数了，再打开 `SourcePolicy.useLinkProbe`。

顺带一条方法论：**一个指标的含义没定清楚之前，不要接进决策链。** 先接日志，观察几轮再谈策略。

### 1.4 缓冲用"真的卡过"这个事实

`rebufferSeen` = 已经出画之后又退回 `STATE_BUFFERING`。这是唯一可信的"跟不上"证据 —— 是已发生的事实，不是估计。

下次 `buildEngine` 把起播门槛加 10s（上限 45s），前向深度不用动 —— 上限已经是 180s，够不到。**只加不减**：卡过一次就说明这台机器在这个片源上需要更大余量，退回小缓冲只会重复卡。

**跳转引起的 BUFFERING 不算卡过。** 每次 `seekTo` 都会让播放器短暂进入 `STATE_BUFFERING`，哪怕目标位置已经在缓冲区里、画面照常播。所以跳转后的 1.2 秒内既不弹「正在缓冲」，也不置 `rebufferSeen` —— 否则按几下左右键就把缓冲预算加上去了，而链路根本没变慢。面板的等待时间取 `max(400ms, 跳转剩余窗口)`：刚按完键至少等 400ms，真的跳过去还要更久才会出现。

### 1.4.1 缓冲的边界是字节，不是秒

原来的上限是纯时间（LITE 15s/30s、STANDARD 20s/45s），但缓冲区的内存占用跟**码率**成正比：

| 码率 | 30s 缓冲 |
|---|---|
| 3 Mbps | 10.7 MB |
| 7.1 Mbps | 25.4 MB |
| 25 Mbps | 89.4 MB |
| 40 Mbps | 143.1 MB |

**这段缓冲落在 Java 堆，不在 native。** 早先这里写的是"`DefaultAllocator` 走 `ByteBuffer.allocateDirect`，是 direct 内存，不占 Java 堆"，那是错的：`Allocation` 里的字段就是 `byte[] data`，ART 把它当大对象放进 `.LOS`。小米电视 4A 上实测（4K HEVC / 4.69Mbps）：`Native Heap` 全程恒定 8.5MB 纹丝不动，`.LOS` 稳定在 47.5MB，`dumpsys meminfo` 的 Java Heap 因此到 101MB。所以约束是"堆里还剩多少"，不是"设备能匀出多少"。

`BufferPlan.plan()` 一次算出三段：回看先拿预算的 1/8，前向拿剩下的，两者字节数之和恒不超过预算。旧实现是分开算的 —— 前向吃满整份预算，回看再额外按 1/4 拿，叠加起来能到预算的 1.25 倍。

预算取两个物理量的较小值：

```
budget = min(totalMem / 8, largeHeap / 3)
```

第二项是这轮新加的。原来只用 `totalMem/8` 再 `coerceIn(64, 256)`，那个写法**只会放大、不会收缩**：这台电视算出来 203MB，而 LITE 档设计上只有 128MB，公式把上限抬高了。

堆那一项有两个坑。一是 `getMemoryClass()` 永远只报默认档（这台 128MB），开了 `largeHeap` 之后平台的天花板是 `getLargeMemoryClass()`（512MB）。二是 `getLargeMemoryClass()` 返回的是平台的 `dalvik.vm.heapsize`，**跟本进程实际拿到多少无关** —— manifest 里没写 `largeHeap` 的进程照样读得到 512，实际却只有 128，拿它算预算会当场 OOM。廉价电视的 ROM 里还有不认这个 flag 的：我们申请了 512，它照样只给 128。这种机器上按 170MB 布缓冲会直接撞穿 —— `DefaultAllocator` 在加载线程里抛的 `OutOfMemoryError` 是 `Error` 不是 `Exception`，ExoPlayer 不会接，整个进程会死。

下限同时从 64MB 降到 32MB：否则 128MB 堆的设备会被 42.7MB 抬到 64MB，占掉一半堆，堆那一项等于白算。

真实上限只能问 VM 自己：`Runtime.getRuntime().maxMemory()` 报的是**本进程**的堆上限，不是平台属性。用一个 `app_process` 起的、没有 largeHeap 授权的进程打印它，再按 4MB 一块往上吃：

```
max=128MB total=16MB free=15MB
OOM at 124MB
```

它报 128MB，吃到 124MB 就抛 OOM，而不是长到平台的 512MB。反过来，我们的进程（manifest 有 `largeHeap`）GC 日志里堆容量长到过 135MB，说明它拿到的确实是 512。所以判定是：

```
heapLimitMb = min(getLargeMemoryClass(), Runtime.maxMemory())
```

用不着再去看 `FLAG_LARGE_HEAP`：manifest 里真漏了 `largeHeap`，`maxMemory()` 自己就掉回 128 —— flag 只是把同一件事重复表述一遍，而且是个永远为 true、谁也不敢删的分支。ROM 认账时两者都是 512；不认账时 `maxMemory()` 报 128，预算退回 `128/3 = 42MB`。这条判定免费，不需要真的分配内存去试探；`maxMemory()` 取不到才退回默认档。

预算现在也真的落到 allocator 上了：`DefaultLoadControl` 的 `targetBufferBytes` 默认是 200MB，早先只拿预算去推秒数，字节上限根本没人管；现在按预算显式设，字节和秒数两道闸门一起生效。

这台电视的取值：`min(1628/8, 512/3)` = **170MB**。

**时间上限必须同时放宽**：只提预算不提秒数是白费。7 Mbps 的片在 60 秒处就被时间上限截住，只占 51MB，预算剩下的那一半根本用不上。所以前向上限从 60s 提到 120s（LITE / STANDARD 统一，字节预算成为唯一约束）。ExoPlayer 自己的 `DefaultLoadControl` 默认就是 50 秒。

**120s 留得太浅，后来改到 180s。** "字节预算成为唯一约束"这句话只在高码率下成立：4K 三十秒就撞字节墙，时间闸门根本够不着；国产剧 2~4 Mbps 下 120 秒只占 30~67MB，170MB 的预算闲着一大半。真正需要它更深的是跳转 —— 长按右键的步长最大 90 秒，120 秒缓冲一次跳转就吃掉 3/4，落点常贴着缓冲边缘，还要重新拉流；180 秒能让一次 90 秒跳转落在缓冲内。

没继续往上加，是因为 7 Mbps 以上给到 180 秒就会把 170MB 全部吃满（今天只有 4K 才吃满），而 512MB 堆上让中码率也顶到同一水位这件事没测过。低码率（≤4.7 Mbps）走满 180 秒也只占 67~122MB，留了余量。

实测深度（预算 170MB，回看 1/8，前向上限 180s）：

| 码率 | 前向 | 回看 | 合计 |
|---|---|---|---|
| 2.15 Mbps | 180s / 46MB | 82s / 21MB | 67MB |
| 3 Mbps | 180s / 64MB | 59s / 21MB | 86MB |
| 4.69 Mbps | 180s / 101MB | 38s / 21MB | 122MB |
| 7.09 Mbps | 175s / 149MB | 25s / 21MB | 170MB |
| 9.01 Mbps | 138s / 149MB | 19s / 21MB | 170MB |
| 16 Mbps | 77s / 149MB | 11s / 21MB | 170MB |
| 20 Mbps | 71s / 170MB | 0 | 170MB |
| 40.7 Mbps | 35s / 170MB | 0 | 170MB |
| 76.7 Mbps | 18s / 170MB | 0 | 170MB |

同一张表在 120s 上限下，2.15 Mbps 只拿到 120s / 31MB、合计 52MB —— 三成预算。7 Mbps 以上两种上限的结果一样，都是字节在管。

**回看不足一次跳转就不要了。** 回看按预算的 1/8 给，但最小的跳转步长是 10 秒（设置档位从 10 秒起步），所以短于 10 秒的回看永远走不到 —— 用户按一下左键就落到缓冲之外，照样重新拉流，等于白占字节。现在改成：算出来的回看短于 10 秒就置 0，那份字节全给前向。拐点在 17 Mbps（`21.25MB / 10s`），17 Mbps 以上前向因此多出 3~8 秒。

早先的下限是 3 秒，那是为了"至少留一点"，但它连一步都走不到，纯粹是浪费。76.7 Mbps 下 3 秒占 28MB，改成 0 之后前向从 15 秒涨到 18 秒。

顺带一条：回看也不能按秒硬给。76.7 Mbps 下 10 秒就是 96MB，比预算一半还多，所以它只能按预算份额给，份额不够就放弃。

前向下限仍是 10s，这一条不能松：`DefaultLoadControl` 的 `bufferForPlaybackAfterRebufferMs` 是 5000，`maxBufferMs` 低于它直接抛 `IllegalArgumentException`。极端码率下宁可超预算也不能崩。

"170MB 会不会太多"是量的，不是拍的：播放那部 4K 时 live Java heap 101MB（`.LOS` 47.5MB + 移动空间 54MB），PSS 148MB，`VmRSS` 稳态 154MB、峰值 203MB；整场 8 分钟只有 2 次 GC，暂停 3.5ms；系统 `MemAvailable` 600~690MB，无 swap，无 LMK（`am_kill` 全是 `empty #7` 的空进程回收）。前台 `oom_score_adj` 是 0，LMK 挑不到它。

只有码率超过约 100 Mbps 才会重新撞到 10 秒下限。

码率取 `MediaSource.bitrate`（服务端给的整源码率）。取不到就退回纯时间上限。

### 1.5 释放超时不是崩溃

Media3 在 `release()` / detach surface 等不到播放线程退出时**不往外抛异常**，而是 `ExoPlaybackException.createForUnexpected(ExoTimeoutException, ...)` 发给每个 `onPlayerError`。日志里看着像"未捕获异常"，其实是回调。

预算不是 5 秒：`ExoPlayer.Builder.DEFAULT_RELEASE_TIMEOUT_MS = 500`。实测卡住的是 AAC 解码器（`OMX.google.aac.decoder`，跑在 mediaserver 里）的 `native_release`，不是 4K 视频解码器。1080p H.264 退出 311ms 不超时，4K HEVC 超 500ms。

所以这**不是 bug**，是 500ms 预算 vs 这台机器 0.3~0.6s 的拆解码器耗时。唯一真正的错误是把它当播放失败去降级重启（退出播放器时能把播放又拉起来）。

三处防御，缺一不可：

1. `releasePlayer()` 先把 `engine` 置空再 `stop()/close()`
2. `onPlayerError` 里 `if (engine !== newEngine) return`
3. `PlaybackException.isTeardownTimeout()` 认 `TIMEOUT_OPERATION_RELEASE` / `TIMEOUT_OPERATION_DETACH_SURFACE`，直接 return。真正的 IO 超时是 2001/2002，不会误伤

**没去调大 `setReleaseTimeoutMs`** —— 调大只会让退出时主线程多冻一会儿，"提前返回 + 忽略回调"是更好的取舍。

### 1.6 进度必须由 ticker 记

`currentPosition` 在播放线程卡死或被释放时返回 0。`startSource()` 里现取一次的话，`if (>0)` 不成立 → 沿用片头位置。实测丢过 11 分钟进度。

所以 `uiTicker` 每 500ms `rememberPosition()`，只采信 `STATE_READY`。往回拖时位置会变小，所以**不做"只增不减"**。

`reportStopped()` 以前是 `currentPosition.takeIf { it > 0 } ?: resumeMs`，把 0 当成"没播过"。长按快退一路退到底就是 0，0 是用户自己选的位置，得照写。

位置除了上报服务端，还要在 `onPause` 写进 `Repo.localPositions`。详情页的 `onResume` 比播放器的 `onDestroy` 早，写在 `onDestroy` 里就赶不上，按钮只能等服务端刷新。本地记录只采信 30 秒，过了以服务端为准。

详情页回到前台不再请求服务端：片源还在内存里，位置刚写过，那一趟请求纯属多余，还压在返回键的响应上。首次进入是另一回事——intent 里没带 `mediaSources`，片源、音轨、字幕都得靠那一次 `loadItem`。

### 1.7 遥控器语义（用户定的，别改）

| 状态 | 键 | 行为 |
|---|---|---|
| 控制条隐藏 | OK | 暂停 / 继续（最常用，不该被别的事占掉） |
| | ↓ / ↑ | 弹出控制条 |
| | ← → 短按 | 松手后跳 10 秒（一次请求，掐得准） |
| | ← → 连按 | 每下 10 秒，第 3 下起放大到 10 / 20 / 30 / 40 / 60 / 80 / 90 秒，封顶 90 |
| | ← → 长按 | 底部出进度条，每 150ms 推进一次，步长 10 → 30 → 60 → 90 秒；松手才发一次 seek |
| 控制条显示 + 进度条聚焦 | ← → 短按 | 只移动指示器，不发请求 |
| | ← → 连按 / 长按 | 指示器连续移动，步长同上，仍然不发请求 |
| | OK | 确认跳转 |
| | 返回 | 取消这次调整，指示器弹回原位 |
| | ↓ | 切到剧集行（没有剧集就留在进度条） |
| | ↑ | 焦点上移到「从头播放」 |
| 控制条显示 + 自动连播 / 跳过片尾聚焦 | OK | 切换开关 / 切到下一档秒数 |
| | ← → | 在 自动连播 / 跳过片尾 / 从头播放 之间移动 |
| | ↓ | 回进度条 |
| | 返回 | 收起控制条 |
| 控制条显示 + 从头播放聚焦 | OK | 跳到片头继续播，收起控制条 |
| | ↓ | 回进度条 |
| | ← → | 在三个按钮之间移动焦点 |
| | 返回 | 收起控制条 |
| 控制条显示 + 剧集卡聚焦 | ← → | 在剧集行里移动焦点，**不 seek** |
| | OK | 切到那一集 |
| | ↑ | 回到进度条 |
| | 返回 | 收起控制条 |

精调要"先选位置再确认"，因为长按跳着走在 205ms 的远程流上会积压一堆 Range 请求，画面和声音对不上。拆成两步后，一次长按只发一次 `seekTo`。控制条隐藏时的长按也走同一条路：面板上的时间每 150ms 往前走，画面不动，松手才跳一次。两条路都只有一个落点，中途没有 seek。

**"按住"的唯一判据是 `repeatCount > 0`，不是时长。** 2026-12-09 为了"长按只走一步"折腾了一整天，最后发现根因是**遥控器电池电量低**：低电量时遥控器不再发 NEC 重复帧，一次按住被压成一次 70ms 点击（内核 `getevent` 抓到 74ms 一对，应用层 dispatch 日志抓到 69/78/70/77ms 四对，中间什么都没有）。换电池后长按立刻正常。**下次抓包先问电量**，否则量到的是电池，不是固件。

低电量还留了个有用的副产品：那时候"长按"退化成"连按"，用户反而觉得连按快进好用。所以现在两套驱动并存，靠 `repeatCount` 分开：

| | 触发 | 步长 | 手感 |
|---|---|---|---|
| 长按 | `repeatCount > 0` | ticker 每 `HOLD_TICK_MS`(150ms) 累加一次，步长按**按住时长**：10 / 30 / 60 / 90 秒（`HOLD_TIER_*` 1.2 / 2.5 / 4.0 秒，封顶 90）；`seekTo` 只在松手时发一次 | 越按越快，松手落点 |
| 连按 | 每次 `repeatCount == 0` 的按下 | 按**连击数**：10 / 10 / 20 / 30 / 40 / 60 / 80 / 90 秒（`tapStep`，第 3 下起每下加一档，封顶 90） | 一下一格，看得准 |

**为什么必须两套。** 长按时重复事件约 20 个/秒，连按约 3 个/秒，差 6 倍。用同一套"按次数递增"的阶梯，要么长按飞掉（8 下就冲到片尾，见下），要么连按根本不加速。长按按**时间**、连按按**次数**，两者才互不干扰。

**ticker 只负责累加，`seekTo` 只在松手时发一次。** 原来 ticker 每 150ms 直接发一次 seek，实测按住 4 秒发了 26 次，日志里每次后面都跟着一行"中途缓冲"——播放器永远在重新缓冲，画面根本没机会出帧，看起来就像"松开才跳"。后来改成每 320ms 一次，按住 4 秒也有十几次，205ms 的链路上照样排满 Range 请求。现在一次长按只有松手那一下 seek，面板上的时间照常走；代价是按住期间画面不动，落点靠面板上的时间确认。

**低电量是优雅降级**：重复帧消失 → 长按自动退化成连按，功能还在，只是加速的阶梯从按时间换成按次数。反过来不成立，所以判据只能用 `repeatCount`。

**一套阶梯会失控，有实测。** 早期版本按连击数放大成 10 / 10 / 30 / 60 / 120 秒，而且每按一下就 seek，1.9 秒里 8 次按下把位置从 937s 一路推到片尾 2529s，画面全程缓冲追不上，用户看到的是"按了没反应、还乱跳"。205ms 的远程流上一次 `seekTo` 要 150ms 以上，**叠加的请求才是问题，不是步长本身**：现在一轮连按只发一次请求，步长才敢放大到 90 秒。

**目标位置是攒的**：`holdTargetMs` 先加步长，松手时 `commitHoldSeek()` 只读这一个值，中途累加多少次都不会丢。连按也一样：每次按下只累加，`tapCommit` 在最后一次**松手** `TAP_SETTLE_MS`(300ms) 后统一发一次 seek，一轮连按最多一次请求。**不能每按一下就 seek**：205ms 的远程流上一次 seek 要 150ms 以上，连按几下就是几个 seek 叠在一起，第二次按下就开始"正在缓冲"。

**连按的判定窗口就是 `TAP_SETTLE_MS`。** 上一次松手到这一次按下超过 300ms，就算新的一轮：`holdTargetMs` 重新从当前位置起算，上一轮已经提交过，不会再补一次。窗口取的是"松手到按下"，不是"按下到按下"——一次按压本身就有几十毫秒，按 3 次/秒的节奏，松手到下一次按下只有 260ms 左右，仍然合并成一轮。两个值必须用同一个常数，否则会出现"窗口里还在累加、seek 已经发出去"的两条请求。

`holdTargetMs` 在**方向变了**的时候重新取 `livePositionMs`。左右混按时不重置，往右攒的目标会被往左接着用，一按就退回一大截——这是"快进反而后退"的真正原因：按住右键 1.9 秒攒到 +590 秒，接着按住左键沿用同一档步长退 −1200 秒，净退 10 分钟。

**累加只有 ticker 一个时间源。** 按住时长决定步长，只能由 ticker 每 150ms 读一次；另起 `postDelayed` 去算步长，主线程忙的时候实测 260ms 的延迟跑到了 380ms，反而让 450ms 的 ticker 先执行，一步被算两次。连按的提交是唯一的例外：松手时先 `stopHold()` 把 ticker 摘掉，再挂 `tapCommit`，两者不会同时跑。

**单击不弹面板，从第二下开始弹。** 按一下只跳 10 秒，弹一整块面板太重；连按时才需要知道"跳到哪了"。所以第一下静默跳，第二下起出底部面板：标题（快进 / 快退）、目标时间、总时长、进度条，下面一行"继续点按加速"；长按同一块面板，只把提示换成"松开确认　继续按住加速"。面板在最后一次松手 `PANEL_LINGER_MS`(1.2 秒) 后收起；**收起时如果播放器还在缓冲，补一条"正在缓冲…"**——手势期间不弹缓冲框（面板已经在报位置，两个框叠在一起更乱），但松手后画面还在追帧就必须有提示，否则就是黑着屏什么都不说。

`seekPending` 必须在 `seekTo()` **之前**置位。原来写在后面，`seekTo` 同步回调 `STATE_BUFFERING` 时读到的还是上一轮的 false，于是一次正常 seek 被当成"中途卡顿"，缓冲框的延迟从 1 秒缩到 400ms，点两下就弹出来。

双击跳到片头 / 片尾做过一版，删了。短按本来就跳 10 秒，连按两下是 20 秒，手快一点就整部片跳到片尾，还收不回来——这不是能靠调窗口大小解决的事，是同一个键背了两种语义。要回片头就连按快退，要跳片尾就连按快进：方向一致，按几下走多远，看得见。

长按期间只弹底部面板（当前时间 / 总时长 / 进度条），不再弹中间的提示条——两个提示同时出现会互相打架。松手后面板保留 1.2 秒，把最后落点留在屏幕上。

进度条刻度上限 10 万，必须和 layout 里的 `android:max` 一致。原来是 1000：2 小时的片子一格约 7 秒，按一次 10 秒有时候只走一格、甚至因取整纹丝不动 —— 老人看到的就是"按了没反应"。

不要用 ◀ ▶ ← → 这类符号：电视的默认字体里没有，会渲染成豆腐块。

**控制条里原来那颗居中的"暂停/播放"按钮删了。** 它不是唯一入口：控制条隐藏时 OK 就是暂停，`MEDIA_PLAY_PAUSE` 也是暂停，那颗按钮只是在重复。一部电视剧连着看，用户十次弹出控制条里九次是为了换集，为了那一颗按钮占掉半屏底边不划算。位置让给剧集行，暂停的手感一点没丢。

**← → 必须显式交还给 `super`。** `dispatchKeyEvent` 是全局拦左右键做 seek 的，焦点落在剧集行里时不放行，列表就没法左右移动 —— 表现为"按右键画面跳了 10 秒，焦点纹丝不动"。判据是 `rvEpisodes.hasFocus()`，不是 `controlsVisible`：进度条聚焦时左右键仍然要 seek。

**剧集行聚焦时不能自动收起。** `autoHide` 一进就查 `rvEpisodes.hasFocus()`，命中就 `resetAutoHide()` 重新计时。选集是个需要来回比对的活（看集名、看看到哪了），15 秒自动收起等于逼用户重按一次下键。

**挪过进度条之后也不能自动收起。** 用户把指示器移到目标位置、停下来想一下要不要按 OK，5 秒一到控制条连同指示器一起消失，等于白挪。判据用 `scrubMoved`，不能用 `scrubActive`：后者在进度条拿到焦点时就是 true（控制条一弹出就成立），拿它挡等于控制条永远不自动收起。取消（返回）时要清掉 `scrubMoved`，否则下一次也收不起来。

**标题搬到屏幕上方。** 原来标题挂在底部控制条里，控制条一展开，标题和进度条挤在同一块 200dp 高的区域，视线在几行字之间来回跳。现在控制条一出现，屏幕顶部同时出一块渐隐信息区：左侧强调色竖条 + 剧名 + 集名，右侧「从头播放」。电影没有集名，第二行放「2024 · 2小时15分」。用渐变遮罩（`player_top_scrim`）而不是底部那种实心 `scrim`：顶上一条硬边压画面太重，看着像画中画。

剧名由详情页用 intent 带进来（`E_SERIES_TITLE`），不在播放页拿 `seriesId` 去反查剧集列表。列表是异步的（缓存命中或走网络），反查会让标题先显示集名、几百毫秒后跳成剧名——那种"闪一下"比一开始就显示集名更难受，和详情页那个"播放器出来前页面先变一下"是同一类问题。

**第一下 ↑ 不给按钮焦点。** ↑ 的语义是"弹出控制条"，不是"选中按钮"。直接把焦点放到按钮上，左右键就不再是 seek，等于把上面那套语义改掉。所以焦点链是 进度条 `↑` → 按钮 `↓` → 进度条，剧集行 `↑` 仍然回进度条。代价是多按一下，换来的是旧手感一点没变。

**按钮聚焦时不能自动收起，← → 要吃掉，OK 要先判。** 三条都和剧集行是同一个形状：`autoHide` 里两个 `hasFocus()` 一起判；`dispatchKeyEvent` 全局拦左右键做 seek，不在按钮上吃掉的话按右键画面跳 10 秒而焦点不动；OK 分支原本最后落到 `togglePlay()`，按钮聚焦时按 OK 会变成暂停，所以按钮的判断要插在 `rvEpisodes.hasFocus()` 之前。

**长按期间 `autoHide` 不许收控制条。** 原来 scrub 靠每一次重复事件里的 `resetAutoHide()` 续命；重复事件现在被忽略，只剩 `holdDir != 0` 这一个判据。少了它，按住超过 5 秒控制条自己收起来，`hideControls()` 顺手把计时器停掉，长按走到一半断在半路。

**`findViewHolderForAdapterPosition` 刚滚完可能返回 null。** `scrollToPositionWithOffset` 只是提交了滚动意图，布局还没跑。`focusEpisodeAt` 带 2 次重试，拿不到 holder 就退到 `getChildAt(0)`，两个都失败就再 `post` 一轮。

### 1.8 音轨 / 字幕自动

音轨：中文优先（`zh` / `chi` / `zho` / `cmn` / `yue` 都算），没有中文就保持容器默认。

分两步，顺序不能反：

1. 容器里有语言标签 → 按语言精确定位
2. 一条标签都没有（老 MKV 常见）→ 用面板元数据，按音频流顺序对位

**不能只靠 `setPreferredAudioLanguages`**：Media3 打分里 default 标记也有权重，遇到"英轨标了默认、中轨没标"的片子会挑错。只要认出中文轨，就显式覆盖。

字幕：**中文观众默认就开中文字幕，其他语言维持"字幕语言跟音轨语言不一致才开"。** 早先的规则是"音轨不是中文才开中文字幕"，实机用下来这条判断对中文观众是错的：中文片也看字幕才是习惯 —— 对白听不清、方言口音、边看边聊，都要有字幕托底。但这条不能推广到所有语言，别国观众看母语片并不期待字幕。所以规则只对中文开口子：`SubtitlePolicy.autoOpens` 里字幕语言是中文就恒开，其余情况仍是"字幕语言与音轨语言不一致才开"，不替别的语言观众做决定。PGS/VobSub 这类 Media3 解不了的会被 `isTrackSupported` 挡掉 —— 选上了也只会黑屏，不如老实当它没有。

模式仍是三档：**自动 / 一直开 / 一直关**。自动档的行为由上面那条策略决定；"一直开"不看语言，有字幕轨就选上；"一直关"直接不选。三档的语义差别足够清楚，不必再合并。

「一直开」的"有就选上"包含一次兜底：偏好语言的字幕轨找不到时，退而选第一条 `isTrackSupported` 的轨，而不是一条都不开 —— 否则片源里没有日语字幕、偏好又设成日语，这一档就等于失效。字幕语言选「原声」（`LangPrefs.NONE`）时不兜底，那是明确的"不要字幕"。判断在 `SubtitlePolicy.wantsAnyTrack` 里，播放器的 `applySubtitleDecision` 只在 `wantSub == TRACK_AUTO`（首页直接起播、自动连播）时走这条路径；从详情页起播时播放器直接用详情页传过来的序号。

**显式选轨必须先打开这个类型。** `applyInitialTrackPrefs` 一上来就把 `C.TRACK_TYPE_TEXT` 设成 disabled，本意是不让渲染器自作主张开字幕。但 `DefaultTrackSelector` 里 `forceRendererDisabled = rendererDisabled || disabledTrackTypes.contains(type)`，这个判断压过一切 override —— 只调 `setOverrideForType` 不会把类型重新打开，字幕渲染器仍然是关的。所以详情页选了字幕却没反应，是这个原因，不是选错了轨。`overrideTrack` 现在一并 `setTrackTypeDisabled(g.type, false)`，音轨顺手也一致。

### 1.9 字幕长什么样

默认是黑底白字，而且**每句字幕各带一个黑方块**，不是整块底板。根因不在我们的代码里：`PlayerView` 构造时调 `subtitleView.setUserDefaultStyle()`，它去读系统的 `CaptioningManager`，而 `CaptionStyle.DEFAULT` 的第二个参数就是 `Color.BLACK`（`0xFF000000`）。所以哪怕系统里从没配过无障碍字幕，拿到的也是白字压黑底。

`CaptionStyleCompat(foreground, background, window, edgeType, edgeColor, typeface)` 六个参数里，第二个和第三个都设成 `TRANSPARENT` 才没有底板。去掉底板后文字压在亮画面上会糊，所以描边用 `EDGE_TYPE_OUTLINE` + 黑色 —— 比 `DROP_SHADOW` 在 1080p 大字号下边缘更利落。

还要 `setApplyEmbeddedStyles(false)` 和 `setApplyEmbeddedFontSizes(false)`：

- ASS/SSA 自带样式，其中就有不透明底框（`BorderStyle=3`）和字号。不关掉，用户设了"透明 + 大号"也会被字幕文件里的样式盖回去。
- 关掉只影响文字样式，`Cue.position` 的定位仍然生效，PGS 这类位图字幕也不受影响（`removeEmbeddedStyles` 不动 `Cue.bitmap`）。

字号用 `setFractionalTextSize(fraction)`，按视图高度取比例，不跟 density 走。电视是 1080p，`0.053` ≈ 57px；小 0.040 / 标准 0.053 / 大 0.064 / 特大 0.080。字体走 `CaptionStyleCompat.typeface`，只给 `SANS_SERIF` / `SERIF` / `MONOSPACE` 三档通用族 —— 具体字形由系统映射，这台上宋体实际落到哪种由电视决定，不保证是真正的宋体。

设置项在首页菜单的「设置 → 字幕样式」，改完下次起播生效（播放器创建时一次性应用）。

### 1.10 看门狗不能把"加载慢"当成"解码坏"

30 秒没出首帧就降级到软件解码，这条规则踩过坑：这部 1080p H.264（7.1 Mbps、1.1GB、续播到 297s）首次打开要 26 秒以上 —— 服务端在 Cloudflare 后面，起播要读 MKV 的 cues 再跳转到目标位置。硬件解码那一路其实一直在正常加载，只是还没轮到出画面，30 秒一到就被判死，切到软件解码。

代价很大：ffmpeg 解 1080p H.264 要吃掉 4 核里的 3.4 核（`av:h264:df0..df3` 四个线程各占 15%+，进程总占用 86%），帧就掉。用 `dumpsys SurfaceFlinger --latency` 量，帧间隔中位数 53ms、均值 79ms，换算约 12–19 fps，而片子是 23.976 —— 三分之一以上的帧被丢掉，看着就是"卡顿、不流畅"。

所以看门狗的判据不能只看时间，也不能按"续几次"来封顶。它每 30 秒检查一次，只做一件事：**播放器还在不在尝试**。

- `playbackState == BUFFERING` 且 `isLoading` 为真 —— 说明还有加载在飞，续 30 秒，不设上限。
- 否则才认为真的卡住：buffer 已经攒满、加载停了、还是没有画面，这才是解码器卡死，降级。

不设上限是安全的，因为这条链路自己会收敛：缓冲区最多 30 秒（`bufferMaxMs`），攒满后加载自然停止、`isLoading` 转 false，下一轮就落到降级分支。而连接层的失败不用看门狗操心 —— OkHttp 配了 15 秒 connect / 30 秒 read 超时，断网会直接抛 `IOException` 走 `onLoadError`。反过来，按次数封顶是有害的：网络差的时候连接还没建起来，缓冲区当然是 0，这时候"超时"只会把一条正在建立的连接掐掉、换个解码器从头再来，越换越慢。

诊断时另外补了三条日志，都挂在 `AnalyticsListener` 上：`onVideoDecoderInitialized`（解码器名，能直接区分 `OMX.amlogic.*` 和 ffmpeg）、`onDroppedVideoFrames`、`onLoadCompleted` 里超过 2 秒的慢加载。下次再"卡"，先看这三条。

### 1.11 网络失败不该换解码器

`shouldSkipSoftDecode(NETWORK)` 原来是 `false`，意思是：连接超时之后，下一次尝试会用**软件解码**重开同一个地址。这跟 1.10 是同一类错误 —— 换解码器治不了网络问题，只会把本来能硬解的片子拖进 3.4 核的软件解码。

现在 `NETWORK` 进跳过列表，并且在此之前先给同一次尝试一次重连机会（`MAX_NETWORK_RETRIES = 1`）。理由是这两种失败要分开处理：

- **网络抖了一下** → 同源同解码重开，往往就好了。换源是浪费，换解码是帮倒忙。
- **网络确实不通** → 换下一个源（`softLevel = 0`），跳过软件解码那一档。

超时也从 15s / 30s 抬到 **30s / 60s**。参考值：Media3 自己的 `DefaultHttpDataSource` 默认是 8s / 8s，我们本来就不算短。抬的理由是这条链路是海外 Cloudflare（RTT 205ms），而且实测起播要 26 秒 —— 中间多次 Range 请求，30 秒的读超时离一次正常的慢启动只差一点余量。`connectTimeout` 30 秒够 Linux 走完 4 次 SYN 重传（1/2/4/8 秒）。

### 1.12 音轨和字幕的语言不该写死中文

原来 `LangPrefs.PREFERRED` 是一个写死的 `arrayOf("zh","chi","zho","cmn","yue","chs","cht")`，`applyChineseAudio` / `findChineseTextTrack` 直接按"是不是中文"挑轨。对中文用户够用，但这是个只有一种用户的假设。

现在的规则是三级回退：

1. `Session.audioLang` / `Session.subtitleLang` 有值就用它（用户在设置里选过）；
2. 没选过就用 `Locale.getDefault().language`（首次启动按系统语言，这台电视是 `zh-CN` → `zh`，行为与改之前完全一致）；
3. 系统语言拿不到才退到 `en`。

**用 `null` 表示"跟随系统"**，不用空字符串占位：`SharedPreferences.putString(key, null)` 等价于 `remove`，所以"改回跟随系统"是删键，不需要额外的 `hasSet` 标志。

`LangPrefs` 从"判断是不是中文"泛化成 `matches(code, lang)` / `matchesText(text, lang)` / `matchesStream(stream, lang)`。语言码的写法太杂（ISO 639-1 的 `zh`、639-2 的 `chi`/`zho`、以及 `zh-CN`、`chs`、`cht` 这些非标准写法），所以维护一张别名表，匹配时先比全等，再比"别名 + 分隔符"前缀。`codesFor(lang)` 把别名表摊平成 Media3 的 `setPreferredAudioLanguages(...)` 参数。

**`none` 是个有效值**，表示"不指定"：字幕不自动挑，音轨用容器默认。它和"跟随系统"不同 —— 后者仍然会去找中文轨。`matches(code, "none")` 一律返回 false，避免把 `none` 当成语言码去比。

`SourcePicker.score()` 里的音频编码惩罚改用 `src.audioStream`（第一个音轨）而不是偏好音轨：打分是评片源质量，多音轨的编码通常一致，不该因为用户偏好英文就换一套分数。

字幕颜色走 `CaptionStyleCompat` 的第一个参数（前景色）。因为已经 `setApplyEmbeddedStyles(false)`，ASS 自带的颜色不会盖回来。

### 1.13 进度按事件上报，不定时轮询

原来 `progressTicker` 每 10 秒发一次 `Sessions/Playing/Progress`。一部两小时的片子是 720 次请求，而这条链路的 RTT 是 205ms —— 为了服务端面板上一个没人看的进度条，往本来就紧的带宽里塞了几百次往返。

现在只在状态真的变了的时候报：

| 时机 | 报什么 |
|---|---|
| 首次出画（`STATE_READY`） | `Playing`，一次 |
| 暂停 | `Progress`，`paused = true` |
| 恢复播放 | `Progress`，`paused = false` |
| 跳转落定 | `Progress`，`paused = false` |
| 退出 / 播完 | `Stopped` |

**恢复播放靠 `lastReportPaused` 判断，不能见 `isPlaying` 就报。** `onIsPlayingChanged(true)` 在首次起播时也会触发，那时 `reportStart()` 刚发过 `Playing`，再报一次就是白跑一趟。只有上一次报的是"暂停"才补这一条。

**跳转要防抖。** `scheduleSeekReport()` 先 `removeCallbacks` 再 `postDelayed(1200)`，连续几次跳转只报最后一条。`commitHoldSeek` 和 `commitScrub` 两个入口都要挂。

**没有心跳，这是刻意的。** 正常路径全都盖住了：`onStop` 报暂停，`onDestroy` 报停止，播完走 `finishPlayed` 也报。唯一漏的是进程被直接干掉 —— 崩溃、拔电源、强杀，这些都不走生命周期回调。

一开始我拿"LMK 会杀播放中的进程"当理由留了个 2 分钟心跳，是错的。1.4.1 量过：播放时进程 RSS 250MB，但 `oom_score_adj` 是 0，前台播放排在最前面，LMK 挑不到它。决定它会不会被杀的是前台优先级，不是堆占用 —— 拿堆上限去推进程会不会被杀，是把两件事混成了一件。

所以剩下的风险只有"异常终止"，频率低、后果轻（回到首页时位置停在最后一次上报处，重看几分钟）。为它换每部片子几十次请求不划算。

真要补这个洞，正确的做法不是网络心跳，是本地落盘：`applyLocalProgress` 现在只改内存里的 `homeCache`，如果改成写 SharedPreferences，下次进详情页时发现本地记录比服务端的 `PlaybackPositionTicks` 新，就用本地的。这条没做，记在这里备选。

服务端面板上的"正在播放"位置会一直停在起播点，直到暂停或退出才更新。用的人不看面板，可以接受。

### 1.14 进度条要显示缓冲带

`SeekBar` 天生有 `secondaryProgress`，对应 `layer-list` 里的 `@android:id/secondaryProgress`。填 `player.bufferedPosition` 就能看到"已经拿到手的部分"，不用自己画。

两个位置都要填：`uiTicker`（播放中）和 `restoreLivePosition`（跳转落定后）。只填 ticker 的话，跳转后那一瞬间缓冲带会停在旧位置，看起来像是缓存丢了。

**颜色必须是半透明白，不能是实心灰。** 原来写的 `#FF5A5A5A` 跟底下的 `@color/track` 亮度接近，在电视的深色遮罩上几乎看不出边界 —— 用户问"缓冲阴影呢"，其实它一直在，只是看不见。改成 `#59FFFFFF`：压在轨道上够亮，压在黄色已播段下面又被 `progress` 层盖住，不打架。

层级顺序不能改：`background` → `secondaryProgress` → `progress`。已播段画在缓冲带上面，否则播过的部分会被白色糊掉。

`secondaryProgress` 小于 `progress` 时系统直接不画，不用自己判断。

### 1.15 详情页：从头播放 + 选集

**"从头播放"只在有进度的时候出现**，阈值 `RESTART_MIN_MS = 30_000`。播了两分钟就有意义，播了 5 秒按了跟没按一样，还占掉一个焦点位。判据用 `positionMs(it)`，服务端 ticks 和本地记录取大的那个。

按钮文案不叫"重新播放"：那颗按钮是"从 0 开始"，不是"再放一遍"。

**选集列表的数据源是 `Repo.episodes(seriesId)`**，请求 `ParentId=<seriesId>&IncludeItemTypes=Episode&Recursive=true&SortBy=ParentIndexNumber,IndexNumber`。排序写在请求里，不在客户端排 —— 服务端知道 `ParentIndexNumber` 和 `IndexNumber` 的真实顺序，客户端拿到手的是已经排好的，跨季的剧集也不会错位。

结果进 `episodeCache`（进程级 `ConcurrentHashMap`），详情页和播放器共用同一份。详情页点进播放器、播放器里再选集，都不会重复请求。上限 `EPISODE_LIMIT = 500`，够覆盖任何一部剧。

**播放器里换集走 `startActivity` 到同一个 `PlayerActivity`**，靠 manifest 的 `launchMode="singleTask"` 落到 `onNewIntent`，不是新开一个 Activity 叠上去。叠上去的后果是按返回会回到上一集的播放器，用户以为"退出没退干净"。

换集前要 `reportStopped()`：告诉服务端这一集看到哪了，然后 `onPause` 里的 `rememberPosition` 再落一次本地。顺序不能反，`onNewIntent` 里 `itemId` 就变了。

**"当前集"只靠集号文字的颜色。** 先后试过两种底：2dp 半透明黄描边、20% 黄填充、中性亮灰填充。前两种跟聚焦态的视觉语言撞车（都是"描边/高亮"），第三种要为了和普通卡拉开距离把聚焦态也一起抬亮，否则聚焦当前集时卡片会变暗。最后结论是**这张卡不加任何底色差异**：当前集的集号文字用 `@color/accent`，其余文字和底色跟普通集完全一样。描边只说焦点，颜色只说当前，互不干扰。`episode_bg.xml` 因此只剩 focused 和 default 两个状态。

**换集时新集的起点用 `resumePositionMs` 算**，和从详情页点进去走同一套逻辑：服务端 ticks、本地记录、接近片尾就回 0。不能因为"是选集"就一律从 0 开始，用户跳出去看别的剧再回来，接着看才对。

**详情页要跟着刚看过的那一集走，而这台电视不允许页面"活着"。** 第一版在剧集行里选了第 5 集，看完返回，页面还认为自己停在第 3 集 —— 标题、海报、「继续播放 00:12」、行里的高亮全是指向第 3 集的。用户看到的是"我刚才那一集没了"。

前两版修法都错了，因为都假设详情页在播放器背后活着：先在 `onResume` 里比 `lastPlayedId`，后来又加了个 `launchedPlayer` 标志。`adb logcat -b events` 里的事实是：

```
am_create_activity   PlayerActivity
am_pause_activity    DetailActivity
am_destroy_activity  DetailActivity, always-finish   ← 播放器起来 0.5 秒后
...
am_restart_activity  DetailActivity                  ← 返回时重新 onCreate
```

**这台机器只要 Activity 不可见就销毁它**，打开详情页时 `HomeActivity` 也是同样被销毁的。所以返回时详情页是拿**最初那条 intent** 重建的：`item` 回到进来时那一集，页面字段、适配器、`sources` 全部归零，`onResume` 里那些比较一个都不会命中。这不是时序问题，是**页面级的局部状态根本不存在**。

现在的模型是"一个键一个值，写在入口"：

- `Repo.detailEpisode` 是唯一的"这一页在看第几集"。键是 `seriesId ?: id`，电影走同一条路。
- **四个入口都写**：`DetailActivity.intentFor`（从首页点进来）、`play()`（播放按钮）、`openEpisode()`（选集）、`PlayerActivity.switchEpisode()`（播放器里换集）。每个入口都是"用户此刻的选择"，所以不存在泄漏 —— 从首页点第 1 集，intent 里就把它写成第 1 集。
- 页面只在两处读：`startItem()` 决定 `onCreate` 拿哪条渲染，`resolveCurrent()` 在 `bind` / `applyEpisodes` / `onResume` 里把页面切到那个 id。

试过的两种错误模型记在这里，别再走回去：**`lastPlayedId`** 是"上一集播过什么"，跨页面不清，新开第 1 集的页面会被它带到第 6 集；**一次性的 pending 标记（取一次就清）** 会在适配器还没数据、或首页 `onResume` 兜底清理时被吃掉，然后无声无息地失效。map 不会丢，也不需要"消费"。

`E_SERIES` 必须进 intent：`itemFromIntent()` 造的那条合成条目要能自称 `type = "Episode"` 并带上 `seriesId`，否则第一帧 `isEpisode` 为 false，选集行不加载、`resolveCurrent()` 无从判断。有了这个 extra，缓存命中时 `startItem()` 直接画出正确那一集，不会先闪一下旧集。

`bind()` 里保留了"条目 id 变了就先清 `sources` / `sourceIdx` / 音轨字幕 / `probedSourceIds`"，并且 `resolveCurrent()` 切换之后必须 `return`：不返回的话外层这次 `bind` 会继续把**旧那一集**的 `mediaSources` 填进去，`play()` 拿着它进播放器，服务端要么拒绝要么放错片子。

**选集那一刻不要 `adopt()`。** 早先 `openEpisode()` 里先 `adopt(ep)` 再 `startActivity`，本意是"万一页面活着也能立刻对上"。实际效果是播放器起来前那 200~400ms 里，详情页标题和海报闪一下变成新那一集 —— 用户看到的是"点一下，页面抖了一下，然后才播"。既然页面每次都会被销毁重建、重建时由 `startItem()` 直接画出正确那一集，这次 `adopt` 只剩闪烁。

**标题不要重复集号。** 服务端给剧集的 `Name` 经常就是"第 1 集"（数字两边还带空格），而集号标签拼出来是"第1集"，直接 `contains` 判不中，于是详情页标题变成"第1集 · 第 1 集"。`episodeNameSuffix()` 把两边空白全部抹掉再比：完全相等就当没有名字，只显示集号；名字里已经含集号就原样用；否则才拼成"第1集 · 名字"。

**集卡只留集号，进度条用 `FrameLayout` 钉在底部。** 卡片原来有三行：集号、集名、进度条。集名在 240×96dp 的卡里最多两行 47dp，加上集号 22dp、间距和 padding，正好把 72dp 的内容区占满 —— 进度条那 5dp 只能挤进底部 padding，字体或缩放稍有变化就被卡片裁掉，用户报的是"有文字的卡片没有进度条"。试过用带权重的 `Space` 撑、给集名加 `weight`，都是在这 72dp 里挪来挪去，治不了根。

根子是集名对"选第几集"这件事没有帮助，却要吃卡片一半的高度、还要为它预留两行。去掉之后卡片 240×96 → 176×64dp，集号 18sp 居中在进度条上方，进度条变成 `FrameLayout` 里 `layout_gravity="bottom"` 的独立子视图 —— 它不再参与任何纵向的测量竞争，文字怎么变都顶不掉它。宽度 176dp 是按最长的"第2季 第6集"定的，一行能看三张卡。集号垂直居中要减去进度条占的 17dp（`paddingBottom`），否则 64dp 的卡里文字会压到进度条上。

省下来的高度全给简介：标题 38sp → 30sp、两个按钮 56dp/22sp → 48dp/19sp、选集块上边距 16 → 12dp、简介 19sp/行距 6dp → 18sp/行距 4dp 并关掉字体自带留白。改之前在这台电视上量过：`uiautomator dump` 里 `tvOverview` 只有 132px（86dp），而三行 19sp 要 104dp，第三行一直是半截。改完可用高度约 118dp，三行 18sp 约需 95dp。

进度条高度是 5dp 而不是 3dp：3dp 在电视上是一条发丝，再乘上 1% 的进度基本看不见。

**简介这类"吃剩余空间"的文本块，高度是 `weight` 给的，行数上限却写在 `maxLines` 里，两者必须对得上。** `maxLines` 大于盒子能容纳的行数时，`TextView` 不会省略号收尾，而是直接把最后一行裁掉一半 —— 看起来像渲染 bug。判断标准只能是"盒子够不够放下 `maxLines` 行"，所以要改就改字号、行距和上下的块，别只改 `maxLines`。

**没有总时长就画不出百分比。** 剧集列表里 `RunTimeTicks` 有一部分是 0（同一部剧里有的有一条没有），而卡片的判据是 `pos > 0 && total > 0`，于是刚播完的那一集位置明明记下来了，卡片还是空的。`adb logcat` 打出来是 `bind id=… pos=0 total=0` 与 `total=26305700000` 交替出现。详情页显示"14 分钟"是因为那条走的是 `loadItem()` 单条查询，带 MediaSources。

两条兜底一起上：**播放器把 `duration` 和位置一起记进 Repo**（`localPlayback()` 返回 `(位置, 时长)`），`applyPosition()` 发现条目没有 `runTimeTicks` 就用它补上；服务端算好的 `UserData.PlayedPercentage` 作为第二兜底，位置和时长都没有时按百分比画。前者管本次刚播的，后者管以前看过但列表没时长的。

### 1.16 连播、跳过片尾

**动作提示不再显示。** 一开始做过左上角的 `tvHint`（暂停、快进多少秒、已跳过片尾），实机用下来用户觉得碍事：这块浮层落在画面上沿，看剧时反复出现，而它说的每一件事画面本身已经讲清楚了 —— 暂停了画面就停，快进后进度条就在下面，跳过片尾直接跳走。删掉整块视图和 `showHint()` 之后，播放页只剩两类浮层：缓冲中、以及长按快进面板。开关类操作（自动连播、跳过片尾）的反馈由按钮自己的文字承担，按下即变，比闪一下的提示更持久。

快进/快退的秒数取目标位置与当前位置的差（`livePositionMs`，跳转后 1.5 秒内仍按上次落点算），不是步长常量：连按和长按的步长是变的，用户要知道的是"这一下跳了多远"。跳不动（delta 为 0）时退回"已跳到 05:30"，不显示"快进 0 秒"。

**连播默认关。** 关的时候一集播完回详情页，「播放」旁边出现「播放下一集」；开的时候播放器直接 `startActivity` 到下一集（`singleTask` → `onNewIntent`），不经过详情页。默认关是因为详情页才是"这一集看完了，接下来看什么"的决策点，自动跳走会让老人失去对选集的控制。开关在设置里和播放页 header 上都能改，两处读写同一个 `Session.autoPlayNext`。

**自动切的那一集一律从 0 起播**（`startEpisode(next, fromStart = true)`）。下一集可能留着以前看到一半的进度，自动跳过去再续播，观众看到的是半截戏；用户手动选集（剧集行、详情页）时仍然续播，因为那是他明确点的这一集。两条路都走 `startEpisode`，差别只有 `fromStart` 一个参数。

下一集的顺序就是服务端返回的顺序（`ParentIndexNumber,IndexNumber`），客户端不重排。`EpisodeQueue.next()` 是纯函数，`currentId` 找不到或已经是最后一集就返回 null，播放器据此决定"连播还是退出"。

**播完必须先 `reportStopped()` 再起下一集。** 顺序反了的话 `onNewIntent` 已经把 `itemId` 换掉，这一集的进度会记到下一集头上。`startEpisode()` 只负责起播，上报留在调用方，`switchEpisode()` 和 `finishPlayed()` 各自保证只报一次。

**跳过片尾的秒数是兜底，元信息优先。** `OutroSkip.thresholdMs()` 的判据：

1. 开关关着（`skipOutroSec <= 0`）→ 永不跳，元信息也不看；
2. 元信息给的起点落在后半段、且离结尾还有 5 秒以上 → 用它；
3. 否则用 `duration - 秒数`，且起点必须至少在第 30 秒（40 秒的短片配 30 秒片尾会把整部片跳掉）。

元信息来自 `Chapters`（`Fields=Chapters`，只在单条 `loadItem` 里请求，列表请求不加，避免一季几百集把章节全拉下来）。Emby 的 `MarkerType=CreditsStart` 直接用；没有标记时按章节名认"片尾/结尾/credits/outro"，并且**排除 opening**（"Opening Credits" 是片头）。详情页把算好的毫秒通过 intent 传给播放器，播放器不再多发一次请求。播放器内换集、自动连播拿不到章节，就走兜底秒数 —— 这正是"没有元信息时用设置的秒数"那条路。

跳的时候 seek 到 `duration - 500ms`，不是 `duration`：后者在部分片源上要等一次播放器状态刷新才进 `STATE_ENDED`，差半秒不值得赌。`outroSkipped` 每次起播只置一次，用户手动拖进片尾也只跳一次，不会和用户的 seek 打架。

**设置里给的是固定档位（关 / 10 / 15 / 30 / 45 / 60 / 75 / 90 / 120 / 150 / 180 秒），不是自由输入。** 电视上弹数字键盘输秒数是这个项目明确要避免的交互。低段密（10、15、30 秒）管情景喜剧和短片尾，60 往上每 15 秒一档，最后两个 30 秒跨度收在 150 / 180 —— 国产剧的片尾常见 90 到 180 秒，再细分只是让 OK 键多按几下。播放页 header 上按一下 OK 换下一档，到头回绕到「关」。

**header 现在有三个按钮，↑ 的第一下仍然只负责弹出控制条。** 第二下把焦点放到「从头播放」——它是最右边、也是用户最可能想按的那一个，落下即可确认；两个设置项从它往左移一步就到，比默认落在最左边、要按两下右键才够得着「从头播放」顺。← → 交给 `super` 做焦点搜索，否则从「从头播放」回不到左边两个按钮。三个按钮任何一个聚焦时都不自动收起控制条（`headerFocused()`），和剧集行是同一个理由：用户正在调东西。

**控制条不再是整块 `#CC000000`，换成上透明下深的渐变（`player_bottom_scrim`）。** 顶部 `endColor` 全透明，中间 60%，底边 80%，画面上沿透出来，底部仍压得住字幕和时间码。纯透明不做：`tvTrackInfo` 是 15sp 的次要灰字，压在亮画面上会糊成一片。配套给 `tvTrackInfo`、`tvPosition`、`tvDuration` 加了 `shadowRadius 6` 的黑影，渐变最淡的那一段也能读。长按快进面板用同一张图，两块底部浮层看起来是一套东西。

---

## 2. 焦点

这是这个项目最容易出错的地方，也是重构过一轮的地方。

### 2.1 唯一一份状态，一个出口

- `navFocus: FocusTarget?` 是**唯一**的"焦点该在哪"。导航动作显式写，全局焦点监听 `recordFocus()` 随时刷新。
- `applyFocus()` 是**唯一**出口。其余地方禁止 `requestFocus()`。
- `Focus.kt` 里的 `resolveFocus(targets, data)` 是纯函数，`FocusResolverTest` 覆盖。

`Slot` 只有四个值：`CONTINUE` / `RECENT` / `GRID` / `SEARCH`。**不含标签条** —— 标签条的焦点是"用户在挑哪个库"，由 `TabInput` 那套管，跟"上次停在哪张卡"不是一回事。

`TabInput` 三态：`None` / `Picking(at)` / `PlacedByUs`。区分三种焦点来源：用户按了 ←/→、我们自己摆的、系统丢过来的。第三种一律送回内容区，否则标签会留着高亮。

### 2.2 resolveFocus 的四条规则

每条都对应一个真实 bug：

1. **不可见的区域直接跳过。** 从分集网格退回首页时，焦点被要求落在"网格的第 4 集"上，而网格已经 `hide()` —— 屏幕上什么焦点框都没有。
2. **id 找不到就试下一个候选。** 看完的那一集会被从「继续观看」摘掉，但它还在「最近添加」里 —— 该落到那张卡上，而不是"继续观看第一张"。
3. **候选都落空时退到"候选所在区域的第一条"。** 那一排还在、只是这张卡没了，留在同一排比跳到别处更不容易让人懵。
4. **连区域都不可见，才按 `SLOT_FALLBACK_ORDER` 找第一个有内容的区域。** 都没有返回 null，调用方把焦点按在容器上。

`sawCandidate` 区分"压根没打算动焦点"（返回 null）和"目标不可达"（走兜底）。

`applyFocus` 必须有"焦点在标签条上就别抢"的守卫（除非 `force`），否则 `buildTabs` 会顺手把焦点从标签条抢进网格。`force` 只给：`pushDrill` / `popDrill` / `switchTab(!keepTabFocus)` / 首屏 / 焦点被系统丢到标签条之后。

### 2.3 系统会抢焦点

`ViewRootImpl.performTraversals` 在窗口第一次布局时，把焦点塞给**第一个可聚焦的 View**。由此引出三个坑：

**a) 网格被平滑滚动拉回顶部。** 焦点落到第 0 张卡 → `requestChildFocus` → `requestChildRectangleOnScreen(immediate=false)` → RecyclerView 起一段**平滑滚动**把列表拉回顶部。我们还原到 -313 是对的，250ms 内被它拖回 0。修法：`settleFocus()` 开头 `rv.stopScroll()`。

**b) 搜索页焦点停在输入框、键盘跟着弹。** `etSearch` 是搜索页里第一个可聚焦的 View，系统必然选中它。前两版都在"抢时机"（`pendingFocusRestore` / `onWindowFocusChanged` / `dispatchKeyEvent`），全失败 —— 抢的时机取决于有没有下一帧，本来就不可控。

**结构性的修法是不给它这个选项**：`etSearch` 默认 `android:focusable="false"`，`syncSearchBoxFocusable()` 是唯一开关。焦点正握着时不动开关（`setFocusable(false)` 会 clearFocus，打断打字）。

**c) 标签条闪一下"搜索"。** 网格清空/重建时系统重新分配焦点，挑的是"第一个能聚焦的控件" = 标签条第 0 格。修法：标签条平时 `FOCUS_BLOCK_DESCENDANTS`，只有 `focusTab()` 时临时放开。

### 2.4 布局没跑完时 requestFocus 会静默失败

`post` 只是把 Runnable 排进消息队列，完全可能跑在 measure/layout 之前 —— 那时子 View 还没 attach，`requestFocus()` 返回 false，焦点看着就是"丢了"。`postDelayed(32)` 是在赌帧率。

正确做法是 `doOnceAfterLayout()`（`OnPreDrawListener`）：测量、布局都做完、马上要绘制，这时子 View 一定在。

但它有个反面的坑：**pre-draw 只在"下一帧真的画"时派发**，窗口静止时可能压根没有下一帧，监听器永远挂着。实测日志里 `apply ... hit=Hit(SEARCH, 0)` 之后本该出现的 `settle` 那行没打印。所以 `afterLayoutOnce()` = pre-draw + `postDelayed(48ms)` 兜底，谁先到谁干活。

同一个坑的另一面：**布局没跑完时别调 `scrollToPosition`。** 冷启动首帧之前对标签条 `scrollToPosition(1)`，"首页"会被顶到最左边，"搜索"整个挤到屏幕外 —— 看着像少了个标签，按一下左键才回来。`LinearLayoutManager` 手里没有子 View 时把这个位置当**锚点**（从它开始往两边铺），不是"滚到看得见"；第二次打开正常只是因为 Activity 被复用、布局早就跑完了。现在 `focusTab()` 只在布局完成、holder 又确实拿不到（目标标签真在屏幕外）时才滚。

### 2.5 有 ViewHolder ≠ 用户看得见

RecyclerView 会把被父 View 裁掉的那一排也布局出来，`requestFocus()` 照样返回 true，焦点框就停在屏幕外。必须用 `fullyVisible()` 判实际可见范围（留 2px 余量，免得布局舍入把"刚好贴边"判成不可见、来回滚）。

`centerVertically()` 只许用在"卡片本来不在屏幕上"的分支。给一张已经在屏幕上的卡做居中 = 整页重新居中 = 用户看到"这张卡自己挪了位置"。

### 2.6 取位置不能直接调 getChildAdapterPosition

`rv.getChildAdapterPosition(v)` 内部是 `((RecyclerView.LayoutParams) v.getLayoutParams()).mViewHolder`，**要求 v 是 RecyclerView 的直接子 View**。而 `isInside(v, container)` 是往上找祖先，`isInside(rvGrid, rvGrid)` 也返回 true —— 传容器自己进去就 `ClassCastException`。

用 `itemPosition(rv, f)`（内部 `findContainingItemView`），找不到返回 -1 表示"焦点在网格自己身上"。

### 2.7 还原焦点要抢在系统之后

`onCreate` 里跑 `applyFocus()` 时窗口还没做第一次遍历。这次遍历里 `ViewRootImpl` 会给"第一个可聚焦的 View"分配焦点；RecyclerView 是 `FOCUS_AFTER_DESCENDANTS`，于是焦点落到**第 0 张卡**，`recordFocus` 顺手把 `navFocus` 改写成第 0 张。

后果：用户点开的是第 7 张，返回后焦点在第 1 张。搜索页最容易中招 —— 结果从 `PageStore` 同步取回，`onCreate` 时列表里已经有子 View；标签页的网格多数时候数据还没到，第一次遍历时列表是空的，反而躲过去了。

两个动作缺一不可：

1. **在系统动手之前把目标固化下来。** `restoreTarget` 在 `buildTabs` 里从 `openedId` 取（其次 `navFocus`），排在 `focusChain()` 最前面。`navFocus` 会被焦点事件改写，这个不会。
2. **首帧画完再强制落一次。** `afterFirstDraw()` 用 `OnDrawListener`（遍历的最后一步）回调，再 `post` 到遍历之外。`onWindowFocusChanged` 再兜一次 —— 它和第一次遍历谁先谁后不确定，两次都是幂等的。

`restoreTarget` 在 `onKeyDown` 第一行清掉：用户一动手就交还控制权，否则会和用户抢焦点。

### 2.8 openedId 必须同时进 Bundle

`PageStore` 是进程级的。系统把这个 Activity 回收掉（整机只有 1.67GB，开发机上还开着 "don't keep activities"）时，`PageStore` 跟着进程一起没，`openedId` 也就没了 —— 而 `navFocus` 因为进了 Bundle 还活着。

于是 `armRestore` 只剩 `navFocus` 这一条路。`navFocus` 是焦点事件顺手记的，返回过程中只要焦点被框架挪过一次，它就是错的。焦点于是落到第 0 张或第一个可见的卡上。

所以 `NavSnapshot` 多存一个 `openedId`，恢复时放进 `restoredOpenedId`，`openedTarget()` 读它作为 `PageStore` 的后备。`switchTab` / `pushDrill` 清掉，避免把上一个页面的目标带到新页面。

### 2.9 drill 状态下没有"当前搜索页"

`currentPageKey()` 原来只看 `currentTab.key == TAB_SEARCH`。但搜索页点开一部剧集（`Series`）走的是 `pushDrill`，此时 `drillStack` 非空、实际显示的是 `rvGrid`，`currentTab` 却仍然是搜索 —— 于是 `openedId` 被写进了搜索页的 `PageState`，`slot` 也被判成 `Slot.SEARCH`。

加 `drillStack.isEmpty()` 这个条件：只有真正停在搜索页时才认搜索页，其余一律按网格处理。

### 2.10 返回键的层级

首页也走"焦点先回标签条"这一级：内容区 → 本页标签 → 首页标签 → 退出。以前首页跳过了第一级，焦点在卡片上按返回直接进退出提示。

### 2.11 按住下键快速翻页，焦点会掉到列表自己身上

复现：在「电影」这类媒体标签页一直按住下键，翻到底再松手，屏幕上没有任何焦点框，之后按方向键也不动。

原因在框架那一侧：按住时重复事件约 20 个/秒，`focusSearch` 找到的下一张卡往往还没滚进可视区，`requestChildRectangleOnScreen` 起的是**平滑滚动**，焦点却已经移过去了。下一次布局按可视区回收子 View，那张"焦点卡"正好在回收范围内，`removeViewInternal` 把它的焦点清掉，`rootViewRequestFocus()` 又把焦点交给根 View —— 焦点于是停在 `RecyclerView` 或 `DecorView` 上。它仍然 `focusable`，只是没有子项，方向键从此没有落点。

三条一起做，缺一不可：

1. **追加一页不许动焦点。** `loadGrid()` 原来每次 `append` 之后都调 `applyFocus()`，而它落到 `settleFocus()` 时会 `stopScroll()` + `revealJustEnough()`，正好插在平滑滚动中间，把"焦点卡还在屏幕外"这个窗口拉长。现在只有 `reset` 才 `applyFocus()`；追加数据不改变用户已经站住的位置。
2. **每次全局布局之后查一次。** `setupFocusGuard()` 挂 `OnGlobalLayoutListener`：网格可见、里面没有任何子 View 持有焦点、而当前焦点又不在标签条/顶栏/菜单/搜索框上，就认定焦点掉了。回收发生在布局里，所以同一个遍历的 `dispatchOnGlobalLayout` 就能把它捡回来，用户看不到空窗。
3. **恢复的落点跟着滚动方向走。** 先看 `navFocus` 那张卡还在不在可视区（在就用它），否则按下行取**最后一张**完整可见的卡、上行取**第一张** —— 按住下键时焦点原本是往下的，回到底行才接得上；回到顶行等于把用户按住的这段路退回去。落点还要保持**列号**：同一列往下挪到目标行，否则每恢复一次就横向跳一格。

**"焦点掉了"必须包括"焦点在 RecyclerView 自己身上"这一种。** 第一版判断写的是 `rv.findFocus() != null` 就认为网格里还有焦点 —— 但 `ViewGroup.findFocus()` 在**自己**拿到焦点时返回 `this`，于是恰好把最常发生的那种情况当成正常放过了：真实遥控器按住时（约 30 个/秒，比脚本发的快得多）焦点几乎每次都落在 `rvGrid` 上，屏幕上没有任何焦点框，方向键也不再移动。改成 `inner !== rv` 才算"子 View 有焦点"之后才真正修好。

`FOCUS_RECOVER_MS`(200ms) 是防抖，不是节流：`applyFocus()` 万一没能立刻把焦点放上去（布局还没跑完），`afterLayoutOnce` 会再试一次，没有这道闸就会在布局监听里反复排队。

`onKeyDown` 开头还有一条兜底：`focusLost()`（`currentFocus` 为空，或者就是网格自己）时先恢复，恢复成功才把这次方向键吃掉。宁可少走一格，也不要让用户对着一个没有焦点的屏幕继续按键；恢复没成功就放行，让按键照常生效。

---

## 3. 页面状态与滚动

### 3.1 进程级缓存

这台电视整机只有 1.67GB，开个详情页就可能把首页挤掉；开发者选项里还可能开着"不保留活动"（`always_finish_activities=1`，实测这台 ROM 上每次离开首页都有 `am_destroy_activity`）。

所以分页缓存**不能挂在 Activity 上**。`PageStore` 是进程级 `object`，`accessOrder` LinkedHashMap，上限 14 页。

两个尾巴必须一起收：

- `onCreate` 里 `PageStore.resetTransient()`：旧 Job 已随旧 scope 取消，但 `loading` 停在半路，不清掉新的 `loadPages` 会以为"还在加载"直接返回 → 网格永远空。
- 半页数据（`items < MIN_FILL` 且 `!done`）要接着 `loadGrid(reset=false)`，否则永远停在半页，不满一屏时连滚动翻页都不触发。

**详情页的条目也要留一份。** 屏保或切后台时，系统会把停掉的 Activity 回收：实测屏保盖住 90 秒后详情页 `state=DESTROYED`、`app=null`，进程却还活着。回来时系统重建页面，`onCreate` 又 `loadItem` 一次，用户看到的就是"刷新了一次"。`Repo.itemCache` 留最近 8 条，重建时先拿缓存渲染，再静默刷新一次。播放结束调 `invalidateItem`，否则下次进详情页会先闪一下旧的播放位置。

### 3.2 滚动锚点

存"第一个可见条目 + 它相对 `paddingTop` 的偏移"，**不存绝对像素** —— 卡片尺寸跟着 `displayProfile().scale` 变，换台电视就对不上了。

**采集点在滚动监听里**，不在 `onPause` / `onSaveInstanceState`：`always_finish_activities` 开着时，离开那一刻根本读不到布局，列表就停在第一排。

`rvGrid.isSaveEnabled = false`：RecyclerView 自己存在 Bundle 里的那份是多余的，两套一起还原会打架（它会在我们还原完之后再滚一次）。

还原用 `scrollToPositionWithOffset` 而不是 `scrollBy`：这会儿数据刚 submit、子 View 还没布局出来，`scrollBy` 那一刻无处可滚。

**只有"退回这一页"才允许还原**（`isReturningTo`）。从别的标签切过来时焦点目标是上一个库的卡，把这一页还原到半中间反而会把它挤出屏幕。

### 3.3 openedId

`navFocus` 是焦点监听推出来的 —— 内容刷新、焦点临时被按到别的卡上，它都会被改写。一旦改了，返回时焦点就落到"别的卡"上，而用户明明点的是这张。

所以 `PageState.openedId` 在 `openItem` 那一刻写死，不经过焦点事件。`focusChain()` 里排在 `navFocus` 后面当第二候选（`resolveFocus` 找不到 id 会顺次往下试），navFocus 对的时候它一点不影响。

### 3.4 导航状态进 Bundle

Activity 被回收重建时，`drillStack` 等字段全没了，表现为"在剧集里点开一集 → 详情 → 返回，直接掉回首页"。

`NavSnapshot` 存导航状态（不存数据），整个塞进**一个** key：

- `drillStack`（每层 id/title/types/recursive/sortBy/anchorSlot）
- `currentTab.key` —— **存 key 不存下标**，标签顺序/隐藏库一变下标就错位
- `tabSort` / `tabFilter`
- `searchTerm` / `navFocus`
- `pages` **不存**：一页 60 条带简介和媒体流，会撞 Binder 1MB 上限

`restoreUiState` 必须在 `setContentView` **之前**调用 —— `buildTabs` 要按还原出来的标签定位，`showCurrentPage` 要按还原出来的 `drillStack` 决定画网格还是首页。

---

## 4. 搜索

搜索页的状态也是 `PageStore` 的一份，key 是 `search:<关键词>`。以前它单独挂在 Activity 字段上，所以"搜完点开一部片、返回"回来只剩一个空搜索框。

`renderSearchPage()` 负责把列表放回去，分四种情况：还没输词（空闲层）、有词没缓存（重搜）、有词有缓存有结果（灌回适配器 + 还原位置）、有词有缓存但零结果（显示"没有找到"或继续请求）。

**清空输入框 = 放弃这次搜索**：结果、滚动位置、在跑的请求一起扔掉（`PageStore.dropWhere`）。不扔的话会攒下一堆没人再用的 `search:<词>`，把标签页的缓存名额挤掉。

**换词时作废旧词缓存**，同一个词重复提交则留着 —— 用户可能只是想刷新一下。

`etSearch.setText(searchTerm)` 必须在挂 `TextWatcher` **之前**，否则防抖一跑又把列表重置了。

服务端 `SearchTerm` 硬上限：`Limit=200`、加 `ParentId`、`StartIndex=20` 这几条都实测过，超过就截断。所以"被截断了"的判断是 `next >= SEARCH_CAP`，不能用 `total` —— `total` 是命中总数，永远大于上限。

### 4.1 搜索空闲层（扫码那半）

`searchIdle` 在布局里是 `content` 下和 `pageHome` **平级**的居中层，不在搜索页里面 —— 只要它漏显一次，就直接叠在首页/网格上。

实测踩过两次：

- `ensureSearchQr()` 的协程在离开搜索页时没被取消，跑完照样 `show()`
- Activity 重建时 `EditText` 从 `savedInstanceState` 恢复文本，`setText` 触发 `afterTextChanged`，空文本分支直接 `showSearchIdle()`

所以 `showSearchIdle()` 必须自己确认 `currentTab.key == TAB_SEARCH && drillStack.isEmpty()`，不能信任调用方 —— 这个函数现在有两个入口，以后还会有第三个。

---

## 5. 筛选

### 5.1 多选的分隔符是反的

同一台面板实测（电影库 23679 部）：

```
Genres=动作              4939
Genres=动作|喜剧         10366   ← | 是"或"，能用
Genres=动作,喜剧             0   ← , 是"与"，几乎必然 0 条

AudioLanguages=chi       1797
AudioLanguages=eng       3046
AudioLanguages=chi,eng   4202   ← , 是"或"
AudioLanguages=chi|eng      0   ← | 不认
```

**类型用 `|`、语言用 `,`，不能统一。** 写错的表现是"筛完一条都没有"，不报错，很难看出来。改这里之前先按上面那张表复测一遍。

### 5.2 参数白名单

这个面板对不认识的参数是**静默忽略** —— 发错了不报错，只是"筛了没反应"。

实测有效：`Genres` / `GenreIds` / `Years` / `MinPremiereDate` / `MaxPremiereDate` / `AudioLanguages` / `OfficialRatings` / `Studios`。

实测无效：`ProductionLocations`、`Countries` —— 所以没有"国家"这一项。

面板没有 `/Items/Filters`（实测 404），类型列表只能走 `/Genres`。

### 5.3 年份

`Years=2022` 可用，多值用**逗号**（`Years=2022,2023` = 3738 条，是"或"）。`Years=2022|2023` 和 `Years=2020-2025` 都直接报错（非 200）。

所以年份继续用 `Min/MaxPremiereDate` 表达。**上限写 12-31 而不是次年 1-1** —— Emby 的 `MaxPremiereDate` 是闭区间，写次年 1-1 会把次年元旦首播的片子也带进来。

筛选面板逐年列最近 20 年 + "2007 年以前"一档。库最老到 1915 年，110 多年没法逐年列。注意 `olderThan = now - YEARS_BACK + 1`：列表最低是 2007，这一档才是"2007 以前"；写成 `now - YEARS_BACK` 会漏掉 2006 一整年。

### 5.4 交互：点一下不关窗

以前点一个值就直接应用并关窗，所以每个维度只能选一个 —— 想同时看"动作"和"喜剧"就得来回开两次窗口，第二次还会把第一次的选择覆盖掉。

现在 OK 只改草稿，窗口留着，**按返回才应用并关闭**。草稿一进来就等于当前条件，所以没改动时按返回什么都不会变。

一屏之内分四区，← → 换区，↑ ↓ 选值（抄的是 remby PC 端）。原来那版是"总面板 → 子面板 → 又回总面板"的三层弹窗，改两个条件要开关三次窗口。

维度名那一排不能聚焦，焦点永远只在下面的取值列表里，所以 ← → 的含义没有歧义。

**应用条件必须等窗口真的没了再干。** 在点击回调里就重取数据的话，重取那边会把焦点摆回标签条，紧接着窗口销毁，系统又把焦点丢给第一个能聚焦的控件 —— 焦点跑到"搜索"上（排序面板踩过一模一样的坑）。

### 5.5 默认值三级优先

本次会话手动改的 > 这个库的默认值 > 全局默认。

`Session.libraryPrefs` 按库存：`库id \t 排序下标 \t 筛选编码`。排序下标越界一律当没设过（排序选项以后可能增减），别让一条旧数据把首页弄崩。

改完默认值要清掉 `tabSort`/`tabFilter` 的覆盖 + 该库的分页缓存，否则看不到效果。

工具栏里的排序/筛选仍然只影响本次会话 —— 老人误按一下不会永久改掉列表。

---

## 6. 服务端接口

Emby 那部分是实测出来的。Jellyfin 那部分没有实机，是按 12.4.0 的 OpenAPI 和 12.x 服务端源码核对的行为，写在这里以便以后有人能复核。

### 6.1 请求头

Emby 面板对 header 敏感，能用的还是老那套：

```
X-Emby-Authorization: MediaBrowser Client="Emby", Device="remby",
                      DeviceId="<授权过的 id>", Version="4.8.0.80"[, Token="..."]
X-Emby-Client / X-Emby-DeviceId / X-Emby-DeviceName / X-Emby-Version / X-Emby-Token
```

**关键不是格式，而是 `DeviceId` 必须在面板设备白名单里，否则一律 403。** `CLIENT_NAME = "Emby"` / `CLIENT_VERSION = "4.8.0.80"` 是实测出来的组合，改之前得先确认面板白名单是否按它匹配 —— 所以这两个值只留给 Emby，没动。

Jellyfin 12.0 起把上面这些全归为 legacy：`EnableLegacyAuthorization` 默认 false，升级安装也会被迁移成 false，只剩两条路 —— `Authorization: MediaBrowser …` 和 `ApiKey=` 查询参数。而且 12.x 解析 `AuthenticateByName` 的 Client / DeviceId / Version **只**从 auth 头取，不读 `X-Emby-DeviceId`，所以只发老头的客户端连登录都是 400，不是 401，报错信息完全指不到原因。

`EmbyClient` 因此按方言分开：Jellyfin 多带一个标准 `Authorization`（老的 `X-Emby-*` 保留，10.8 之前只认它），客户端名用 `JebyTV` + `versionName`；Emby 一个字节没变。scheme 必须写 `MediaBrowser`，12.x 只在 legacy 打开时才认 `Emby`。

`detectKind` 探不到就返回 `UNKNOWN`，登录时按 Emby → Jellyfin 各试一次（400/401/404 才换，403 是设备白名单问题，换方言没用）。探不到就默认 Emby 的话，Jellyfin 12 上会卡在登录 400 且无从解释。

列表和详情仍然走 `/Users/{uid}/Items*`、`/Users/{uid}/Views` 这套老路由：Jellyfin 12.4 里它们还在，只是标了 `Obsolete`、不出现在 Swagger。别为了"新"换成 `/Items?userId=` —— Emby 只认老这套，换了等于把 Emby 打断。

所有请求共用一个 OkHttp 实例，连接池复用（RTT 205ms，握手很贵）。

### 6.2 直连取流地址要自己拼

这个面板的 `PlaybackInfo` **根本不返回 `DirectStreamUrl`**（字段不存在，只有 `Path` 一个服务器本地路径），所以必须自己拼：

```
{base}/emby/videos/{itemId}/original.{container}
    ?DeviceId=&MediaSourceId=&PlaySessionId=&api_key=
```

两个坑：

1. 路径是**小写** `videos`，且带 `emby` 前缀，不是 Emby 标准的 `/Videos/{id}/stream`
2. `PlaySessionId` 要跟 `PlaybackInfo` 返回的那个一致，否则面板不认这个会话

Jellyfin 走的是 `/Videos/{itemId}/stream.{ext}?static=true`，token 参数名是 `ApiKey=`；小写 `api_key=` 属 legacy，12.0 直接忽略。名字放在 `ServerProfile.tokenQueryParam` 里 —— Emby 只认小写，Jellyfin 10.8 起只认大写，写反了不报错，只是拿不到流。

`/Videos/{id}/stream` 在 Jellyfin 12.4 的 OpenAPI 里没有 security，是匿名可读的，所以就算 token 没生效也还能播；但一旦以后加外挂字幕、转码、trickplay 这类需要鉴权的 URL，参数名写错就是 401。

### 6.3 列表请求体积

实测（60 条一页，电影库）：

| Fields | 体积 |
|---|---|
| `MediaSources,MediaStreams,Overview` | 520 KB |
| `MediaSources,Overview` | 315 KB |
| `MediaSources` | 283 KB |

顶层的 `MediaStreams` 和 `MediaSources` 里嵌套的那份是**重复的**，去掉能省 40%，而角标和"能不能播"的判断全都只看嵌套那份。简介留着 —— 详情页第一帧就能显示，不用等第二次请求。

### 6.4 图片必须带 tag

这个面板不带 tag 返回 500。`ServerProfile.imageTagRequired` 控制这个行为 —— 换到不要求 tag 的服务端时，缺 tag 也照样出图，而不是整片没有海报。

海报 `maxHeight` 要贴着卡片实际高度要。卡片只有 156dp（2 倍屏 ≈ 312px），以前统一要 480：Coil 只按 2 的幂采样，480 落不回 312，于是一张海报按 480 解码 —— 每张白占 0.6MB，一屏十几张就是十几 MB。

### 6.5 排序

`SortName` 对中文是按拼音排的（爸 → 白 → 吃 → 大 → 骗），老人想找某部片子能顺着往下翻。

`sortOrder` **不能写死升序**：`DateCreated` / `CommunityRating` 这类指标，用户要的是"最近添加""评分最高"，升序会给出最旧/最差的那批。以前统一拼 `Ascending`，"最近添加"给出的其实是"最旧"。

媒体库默认按添加日期倒序。以前默认"名称升序"，一进电影就是按拼音排的一大片，最新加的反而在最后。

### 6.6 地址补全

用户只填 `192.168.1.10:8096` 时不能一律补 `https://`：家里跑的 Emby / Jellyfin 默认就是明文 http 的 8096，补成 https 会直接 SSL 失败，而用户只是少打了几个字符。私有网段（10/8、172.16/12、192.168/16、127/8）补 http，其余补 https。规则放在 `ServerAddress` 里，可以单测。

### 6.7 外挂字幕

Emby / Jellyfin 把同名的 `xxx.srt` 列进 `MediaStreams` 并标 `IsExternal`，但文件不在容器里。直接播原文件时 ExoPlayer 只看容器里的轨，这些轨不会出现在 `Tracks` 里 —— 不是 ExoPlayer 不支持外挂字幕，是没人把那个文件交给它。

接法是 `MediaItem.SubtitleConfiguration` + `/Videos/{itemId}/{mediaSourceId}/Subtitles/{index}/Stream.{ext}`。`DefaultMediaSourceFactory` 见到 `subtitleConfigurations` 会自己把正片和每条字幕合成 `MergingMediaSource`，所以正片那条链路一行没改。

**字幕不走远端 URL，先落到 `cacheDir` 再给 `file://`。** 坑不在合成，在错误处理：1.11.1 默认 `parseSubtitlesDuringExtraction = true`，字幕走 `ProgressiveMediaSource`，404 被 `DefaultLoadErrorHandlingPolicy` 重试 3 次（约 3 秒）后抛成整条播放错误；反而是标了 deprecated 的 `SingleSampleMediaSource` 路径默认 `treatLoadErrorsAsEndOfStream = true`，只丢字幕不丢播放。本地文件不会 404，这条死路就不存在了。下载 4 秒超时、上限 2MB，失败就静默退回无字幕 —— 老人不该看到"字幕下载失败"这种话。

下完还要验一眼内容（`looksLikeSubtitle`：SRT/VTT 找 `-->`，ASS 找 `[Events]`）。200 但返回错误页、或者文件根本不是字幕时，Media3 的 `ParserException` 同样会把整条播放打断，这道检查比错误处理便宜。

取扩展名要和文件本身一致（`subrip→srt`、`ass→ass`、`webvtt→vtt`），服务端才会直接吐原文件：Jellyfin 的 `SubtitleEncoder.GetSubtitles` 在 `info.Format == outputFormat` 时短路返回，不过 ffmpeg；`GetSubtitleStream` 还会检测字符集转成 UTF-8，所以 GBK 的 `.srt` 到这里已经是 UTF-8，客户端不用管编码。

图形字幕（PGS / VobSub）不接：`IsTextSubtitleStream` 为 false 且 codec 不在文本白名单里的外挂轨，直接不进选单。位图字幕要另一套渲染路径，这个项目的场景里不值当。

**选轨不能再用序号。** 内嵌轨按容器顺序排，外挂轨被合到最后，两边的第 N 条不是同一条 —— 拿 MediaStreams 的序号当 ExoPlayer 的轨道号，就会重演"选中文出英文"。现在外挂轨带 `id = "sub:<streamIndex>"`（`SubtitleConfiguration.setId`），选中时按 `Format.id` 精确匹配；内嵌轨仍走位置，但位置取自 `embeddedSubtitleStreams`，和外挂轨彻底分开。

`subtitleStreams` 现在包含外挂文本轨（详情页选单里会显示"外挂"），`embeddedSubtitleStreams` 是原来那份只有内嵌的列表，给播放器做位置映射用。两者别再混用。

---

## 7. 设备与网络

### 7.1 设备 id 每台一个

第一次读到 `deviceId` 时随机生成 16 位十六进制并立刻落盘，之后一直不变（退出登录也不清）。

**写死一个共用 id 等于把白名单作废** —— 服务端没法按设备限流/封禁/审计。所以 `EmbyClient` / `EmbyAdapter` / `JellyfinAdapter` 的 `deviceId` 都是必填，没有默认值。

403 提示里直接带出设备 ID（登录页 / 播放器 / 首页），老人不用去设置里翻。

### 7.2 局域网桥

在电视上起一个**只服务一个页面**的 HTTP 服务，手机扫码打开填表，数据回到电视上。遥控器输入密码、输片名是这套 UI 最难受的地方，手机有键盘。

安全边界：

- 只监听局域网（拿不到内网 IP 就不启动，二维码也不显示）
- URL 里带一次性随机 token，路径不对一律 404
- 生命周期跟着界面走：离开登录页 / 搜索页就关掉

实现要点：

- 端口交给系统分配，不跟别的 App 抢；绑具体内网地址而不是 `0.0.0.0`（后者会把 4G / 热点也监听）。有些电视的网卡不允许绑具体地址，退回通配
- 读 HTTP 头到 `\r\n\r\n` 为止，**不能每读一个字节就 `toByteArray()`** —— 那是 O(n²)：16KB 的头要复制约 128MB 内存，而这是每个手机请求都要走的热路径。用 4 字节滚动窗口
- 找电视地址优先 `wlan` / `eth` —— 电视上常有一堆虚拟网卡（p2p、rmnet），取错了手机就连不上

### 7.3 电视上聚焦输入框不会自动弹键盘

触摸屏是"手指点一下"触发的，遥控器没有"点"这个动作。必须显式 `showSoftInput`，否则用户就卡在一个空输入框前面（第一次登录时尤其致命）。

要重试：刚 `requestFocus` 时窗口可能还没拿到输入法焦点，直接调会被忽略；`showSoftInput` 返回 false 也要再来一次。不重试的话，冷启动第一次登录经常"按了没反应"。

按返回键收键盘时，事件被输入法自己吃掉，焦点还留在输入框里 —— 此时按 OK 必须能把键盘重新叫出来。`autoIme()` 里那条"点击就弹键盘"指望不上：它绑的 `OnClickListener` 紧接着被 `wakeSearchBox()` 覆盖了，而后者在输入框已经聚焦时 `requestFocus()` 直接返回 true、什么也不做。所以在 `etSearch` 上用 `setOnKeyListener` 直接接管确认键（down/up 都吃掉，避免留下按下态），up 时 `showIme`。

**登录页提交时先收键盘。** 状态行和按钮就在键盘正下方，不收的话 `setBusy` 改了文案用户也看不见，表现为"按了没反应"。按钮**不禁用**（`isEnabled = false`）：它这时正拿着焦点，禁用会把焦点甩给密码框，`autoIme` 立刻又把键盘弹回来。改用 `busy` 标志挡住重复提交。失败时再把键盘叫回来，否则用户对着一张改不了的表格。

### 7.4 显示档位

`displayProfile().scale` 在低密度大屏上把卡片等比放大，`AUTO` / `COMPACT` 时 `scale = 1`。

**分档看 dp 宽度，不看 density。** 原来的阶梯按 density 判（`d >= 1.9` → 1.0 倍），背后假设"density 越高屏越小"。4K 面板上这假设成立：宽度固定 3840，density 和 dp 宽度严格反向。8K 上不成立 —— 7680@2.0 的 dp 宽度是 3840，和 4K@1.0 是同一块屏的同一档，但 density 2.0 会被判成"正常密度"，列数算成 31。

改成按 `widthDp` 分：< 2000 → 1.0，< 3000 → 1.25，其余 1.5。4K 三种 density 的结果和改之前完全一致（1920 / 2560 / 3840 dp 分别对应 1.0 / 1.25 / 1.5），8K 则自动落到和同尺寸 4K 相同的档位。

**列数封顶 20。** 上限不是拍的：4K 低密度那档本来就会算到 20，再宽只会让卡片缩成邮票。8K 面板报 1.5 / 1.0 这种密度时 dp 宽度能到 5120 / 7680，不设限会算出 27 / 41 列，D-pad 根本走不动。

**海报高度跟 density 走，不跟面板宽度走。** 图片按 px 请求，同一块屏在 8K 上是 4K 的 2 倍 px，所以 `posterMaxHeight` 乘 `density / 2`，封顶 2 倍（720 → 1440）。LITE 档不参与：那档存在的理由就是省堆，480 不动。

`allowScaledOverflow` 按各列表**自己的 XML padding** 乘系数，`scale == 1` 直接 return。写死一套 10/8/10/6 会在 1080p 上把 `rvGrid`/`rvSearch` 底部改 2dp、`rvRecent` 顶部改 2dp。

各列表为了聚焦放大 1.06 倍都开了 `clipChildren=false`，但**竖直滚动**时滚出上边的那一行也会画出来，直接压到标签条上。所以内容区 `content` 改 `clipChildren=true` —— 内容区是画布，越界一律不画。放大余量在各列表自己的 padding 里，不受影响。

图片内存缓存比例：Lite 0.10（低端机优先保堆）、Standard 0.16。以前是全局 0.12。如果 OOM 回潮，先把这个值调回 0.12。

### 7.5 稳定 id 用 64 位

`setHasStableIds(true)` 之后 RecyclerView 会在布局前后记住"焦点在哪一条"，数据重排、重建之后焦点还能留在原来那条上。

**不能用 `id.hashCode()`**：32 位，两万条时撞车概率约 6%（生日悖论 n²/2·2³²）。撞了会把两条当成同一条 —— 动画错乱、焦点跑到别的卡上，而且偶发，最难查。用 64 位 FNV-1a（质数 1099511628211），两万条撞车概率约 1e-11。

也不维护 `id → Long` 映射表：两万条要 1~2MB，这台电视整机总共才 1.67GB。

返回值一定非负：`RecyclerView.NO_ID` 是 -1，不能被占用。

---

## 8. 其它约定

**崩溃兜底。** S905 上硬解在某些片源上会在 native 层崩，栈是 `MediaCodec.native_flush` 之类，Java 层 try/catch 抓不到。`App` 里的 `Thread.setDefaultUncaughtExceptionHandler` 把栈写进 `files/crash.log`，然后 0.7~2.2 秒后回到首页。

**重启不是修复。** 崩了说明代码有问题，重启一次不会让它变对。它买到的只有一件事：用户不会停在 launcher 上拿遥控器去找应用图标。对这台机器的主要用户，那是个死胡同。

**但重启要有效，必须换掉出事时的状态。** 解码器崩是片源级的，同一部片子同一个片源，重进一次还崩在同一个地方，那就成了「崩三次然后应用彻底死掉」，比崩一次更糟。所以 `PlayerActivity.startSource()` 把 `itemId` 和片源 id 写进 `App.playingItem` / `App.playingSource`（进程内静态，崩溃处理器在进程死之前读得到），处理器把它们记进 `bad_sources`；`SourcePicker.pick()` 的 `exclude` 参数在详情页和播放器两处选源时都跳过这些片源。只有一个片源时忽略黑名单，否则等于不播。详情页的手动选源列表不隐藏它们，只标一个「（上次崩溃）」。黑名单没有过期时间：记错的代价是那部片子默认换一个片源，用户在手动列表里还能选回来。

**只重启一次。** 第一次重启是赌这次崩是偶发的（OOM、竞态、一条坏响应）。2 分钟内再崩一次就说明赌输了，第三次尝试不会带来新信息，只是让用户多看两次闪屏。

**计数器必须 `commit()`，不能 `apply()`。** 处理器返回后默认处理器立刻杀进程，异步落盘会被一起带走，计数器永远停在 1，这道闸就形同虚设。

**闹钟用 `setWindow()` 而不是 `set()`。** 从 API 19 起 `set()` 是非精确闹钟，推迟多久由系统说了算；`setWindow` 至少把幅度框在 700ms~2.2s，也不用申请精确闹钟权限。

**它盖不住的：** native 层的 SIGSEGV 根本不走 `UncaughtExceptionHandler`，进程直接没，既不会写 crash.log 也不会重启。那要靠 tombstone，不在应用层能做的范围里。

**`@Volatile`。** `Repo` 里的缓存都是"IO 线程写、主线程读"，少了它 JVM 没有可见性保证，主线程可能一直看到旧的 null，表现为"首页明明加载过却还是空白"。

**`Repo.homeCache` 的 key 要带 `serverKind`。** 同一个地址从 Jellyfin 换成 Emby 时，token/deviceId 可能完全一样，漏了它就会继续用旧 adapter。

**「最近添加」失败不能清空整排。** 三级兜底：`/Items/Latest` → 普通列表按 `DateCreated` 倒序 → 上次缓存。以前是 `if (resume.isEmpty()) throw else emptyList()` —— 继续观看能取到就说明网络是通的，这时候「最近添加」单独失败会让首页下半屏一片空白且没有任何提示。

**首页渲染两排都要无条件 submit。** `PosterAdapter.submit()` 自己判断"id 和顺序都没变就直接返回"，不再靠调用方"少调一次"来保焦点。以前 `posterAdapter.submit()` 被写在 `else` 分支里，`keepFocus=true` 时海报排永远是空的 —— 表现为"第二次打开应用，最近添加空白"。

**角标只写一个友好词**：4K / 高清 / 标清。不写"1080p HEVC · DTS 5.1"，老人看不懂，也不该他关心。没有信息就不显示，绝不瞎猜。角标选源必须和真正会播的那个用同一套 `exclude`，否则崩过一次之后角标还写着 4K、实际播的是 1080p。

**筛选条件是否过滤"可能播不了"的条目交给调用方。** 过滤会让每页实际条数变少，分页游标必须按**服务端返回的条数**推进，不能按过滤后的条数。

**详情页三个胶囊的字必须比弹窗里短。** 三颗胶囊挤在同一行，一行只有 550dp 左右："中文 EAC3 5.1" + "中文 SUBRIP" 加起来就顶出去了，最后那颗会被压成"字幕：中文 SU…"。编码格式是弹窗里才需要的信息。

**图标用「电视 + 金色屏幕 + 播放键」。** 旧的通用播放三角在电视 launcher 里和别的播放器撞脸；新图形沿用 `docs/assets/banner.svg` 的金色屏幕与深色三角，缩小到 48dp 仍能辨认。Launcher 图标和 Leanback banner 共用同一形状，避免设置页与主页显示两套东西；边框取浅灰而不是纯白，防止和黄色屏幕抢视觉。生成器在 `tools/make_icons.py`，不依赖 Pillow。

**应用名是 JebyTV / 捷播TV。** 默认 `values/strings.xml` 放英文 JebyTV，`values-zh/strings.xml` 覆盖成捷播TV；登录页标题引用 `@string/app_name`，不在布局里再存一份硬编码。包名、类名和历史方案文件名不动 —— 改这些只会破坏升级和既有文档引用。日志 tag、User-Agent、扫码页标题跟着改名，调试命令相应变成 `adb logcat -s JebyTV:I`。

**`lintVitalRelease` 的 `InvalidSetHasFixedSize` 是误报，别改布局。** 规则在 recyclerview 的 lint jar 里：它把**任何**带 `wrap_content` 的 id 收集起来（不看方向，也不看是不是 RecyclerView），然后在 `setHasFixedSize(true)` 所在的整个类里找 `findViewById`，命中就报。这里命中的是 `rvContinue`（横向列表，`layout_height=wrap_content` 是合法的交叉轴），被算到了 `rvGrid` / `rvSearch` 头上。两个网格在滚动方向上都是定高的（`match_parent` / `0dp+weight`），`setHasFixedSize(true)` 本身没问题，所以只在两个 `setup*()` 上加了 `@SuppressLint("InvalidSetHasFixedSize")`。把 `rvContinue` 改成定高能让 lint 闭嘴，但那是拿布局迁就工具。

---

## 9. 调试方法（比结论更容易忘）

- **adb 按键时序不可靠。** `uiautomator dump` + 读 `focused="true"` 比截图可靠。
- **判断列表是否真到顶**要看 `findFirstVisibleItemPosition()`，不要靠"看起来第一行在上面"。
- **判断卡顿**用"内容推进 / 墙钟"的比值，不要数 `state` 跳变。一次 15 秒窗口里两次 `state=2` 就下结论，样本太薄（实测 260.9s 内容 / 261s 墙钟 = 1.000，一秒没卡）。
- **这台机器的 logcat 被 `bt_vendor` 刷屏**，缓冲区只有 337 行，应用日志几秒就被冲掉。要 `adb logcat -s JebyTV:I` 流式抓，不能事后 `-d` 回看。
- **adb 命令一定套 `timeout`。** 有过 `logcat -c` 把用户复现的日志清掉、adb server 挂掉导致命令全卡住的情况。
- **焦点问题的现场只有日志能说清。** 别猜，先打 `nav` / `cur` / `hit` 三件套。

---

## 10. 自动发布

- 触发用 `v*` tag push，不用 `release: published`：推完标签就有产物，不必先建空 Release 再等流水线回填。`workflow_dispatch` 是手动兜底，可指定已有标签。
- CI 装 JDK 17 / Platform 36 / Build-Tools 36.0.0 / Gradle 8.14.8，和 README 的本地要求一致。`android.builder.sdkDownload=false` 下必须先用 `sdkmanager` 装齐 SDK，否则 AGP 会直接失败。
- checkout 用 `fetch-depth: 0`：`versionCode` 来自 `git rev-list --count HEAD`，浅克隆会把每个构建都算成 1。
- 发布 release 构建类型：签名交给 Gradle 的 `signingConfigs.release`，`assembleRelease` 直接产出 `app-<abi>-release.apk`。早先是 gradle 出 unsigned、流水线再拿 `apksigner` 补签，同一个决定写在两个地方，本地 `assembleRelease` 永远拿不到能装的包。
- 只有一把 keystore：`signing/jeby-release.p12`（PKCS12，RSA 4096，别名 `jeby`，有效期 10000 天），口令在同目录的 `keystore.properties`，整个 `signing/` 进 `.gitignore`。本机 Gradle 读 properties，CI 读环境变量（`SIGNING_KEYSTORE` / `SIGNING_STORE_PASSWORD` / `SIGNING_KEY_ALIAS` / `SIGNING_KEY_PASSWORD`），两条路指向同一把钥匙 —— 这是"本地包能覆盖安装 CI 包"的唯一前提。PKCS12 不允许 store 与 key 用不同口令，所以两个密码 Secret 必须填一样的值。
- 签名显式钉住 v1：电视是 Android 6.0.1（API 23），APK Signature Scheme v2 从 API 24 才有，只剩 v1 一条路。AGP 现在按 minSdk 自动开 v1，但这是"丢了就装不上"的硬约束，写进配置比信任默认值划算。
- keystore 丢了就再也签不出能覆盖安装的包：电视上已装的版本签名不匹配，只能卸载重装，设置和登录状态一起没。`signing/` 要单独备份，不能只留在工作区。
- 流水线用 `apksigner verify --print-certs` 做硬校验：没签名直接 `exit 1`，证书 SHA-256 顺带写进 Release 说明，装完能对一下是不是同一把钥匙。
- 流水线构建时排除 `lintVital*`：现有 `HomeActivity` 里 `rvGrid` / `rvSearch` 的 `setHasFixedSize(true)` 被 lint 判为 fatal（wrap_content 与固定尺寸冲突），本地出 `dist` 时同样绕过了这一步。这是先于发布流程存在的告警，改 RecyclerView 属于焦点敏感改动，不在发布 workflow 里顺手改；要消除就得单独修 `HomeActivity` 并在电视上走焦点路径。
- 发布资源名带 `JebyTV` 前缀和标签，别再叫 `app-*-debug.apk`，老人看 Release 页面时认不出哪个是电视要装的。
- Gradle 停在 8.14.8，不上 9.x：8.14 是 8 系最后一个仍在收补丁的版本，够消掉 EOL 提示。构建结束时 Gradle 自己会报 `incompatible with Gradle 9.0`，用的是 AGP 8.11.1 / Kotlin 2.2.10 插件里的旧 API；而 AGP 9.5 要求 Gradle ≥ 9.6，所以上 9 必须连 AGP 一起跳大版本，再重新验证全部编译产物。和发布链路无关，不做。
- 用 `gh` CLI 发 Release，权限只给 `contents: write`；同一个标签重跑时 `gh release upload --clobber` 覆盖旧资源。
- Release 说明不再用 `--generate-notes`，也不从提交标题反推：提交标题是实现日志，直接列出来会把"给本期新功能打补丁"的 fix 写成对上一版的修复。面向用户的改动在 commit body 里写 `Release-Note: 中文 | English`，CI 只汇总带这个 trailer 的提交；没有标记的实现细节不会进 Release。
- `scripts/release-notes.py` 本地模式会补上未标记 `feat:` 的 `待补中文：` 占位，方便手动补；CI 模式只读 trailer，不会把占位发出去。`docs/release-notes/<tag>.md` 仍可作为人工覆盖，优先级最高。发布链路不需要 API key 或网络翻译。
- 脚本用 `git describe --tags --abbrev=0 <tag)^` 找上一个 tag，按 Conventional Commits 类型分组，对比链接写成 `compare/<prev>...<tag>`；手动触发时 tag 不存在，就用短 SHA 作为链接终点。同一个标签重跑时用 `gh release edit --notes-file` 重写说明。

---

## 11. 多用户

**账号列表是唯一的事实来源。** `Session` 里 `accounts` 一个键存全部账号（`server\tuserId\tuserName\ttoken\tkind`，一行一个），`token` / `userId` / `userName` / `serverKind` 全部改成从"当前账号"派生的只读属性。反过来做——既存账号列表又存一份当前 token——两处状态迟早对不上，而这类 bug 只在切换账号时才现形，最难查。派生还有一个好处：`Repo`、详情页、播放器那 18 处调用点一行都不用改。

**当前账号用 `server|userId` 定位，不用序号。** 序号会在删账号后错位；`userId` 单独也不够——同一个人在两个服务器上可以有同一个 id。

**只有 `libraries` 和 `lastItemId` 按用户分开存。** 媒体库列表受服务端权限控制，A 能看的库 B 未必能看，混用会让 B 点进一个 403；`lastItemId` 是"上次看到哪"，本来就是人的属性。其余（排序、筛选、字幕样式、语言、跳过片尾）是这台电视的显示偏好，全家共用一份：老人只需要理解一套界面，不必每换一个人就重新适应。

**换账号必须清空 `Repo` 的全部缓存。** 续播进度、剧集列表、条目详情都带着 `userData`，不清就会拿上一个人的进度去续播——表现为"我明明没看过，它却从第 12 分钟开始"。`invalidate()` 现在清 `homeCache` / `libCache` / `itemCache` / `episodeCache` / `detailEpisode` / `localPositions`，不只是换 adapter。

**切换后回到首页标签、清空下钻栈。** 新账号可能没有那个媒体库，留着 `drillStack` 会渲染一个空页面，且 `navFocus` 指向别人列表里的条目。`resetForNewUser()` 一并清掉，然后 `focusTab()` 把焦点放回标签条。

**401 只在首页拦。** 冷启动时 `isLoggedIn` 只判断 token 非空，服务端那边早失效了，于是首页请求 401，以前只显示一句"登录已过期，请重新登录"，然后把用户留在那儿——设置里翻到第 10 项才能重新登录，对老人是死胡同。现在首页的两条加载路径（`loadHome` 和 `loadPages`）统一走 `handleAuth()`：登出当前账号、清缓存、提示一句、跳登录页并带上 `EXTRA_EXPIRED`。播放器和详情页不拦：播放中途被踢出去比让视频报错更糟，退到首页自然会撞上同一条路。

**登录失败的焦点分两种。** 401 是密码问题，焦点回密码框并全选，直接重打；其它（连不上、TLS、5xx）不是用户填错了，焦点放到「登录」按钮上，按一下就是重试——比弹一个"是否重试"的对话框少一次选择，也不用再摸键盘。文案里补上"按「登录」再试"。

**添加账号不结束首页。** `LoginActivity` 带 `EXTRA_ADD` 启动时，登录成功只 `finish()`，首页还在栈里，`onResume` 发现 `userId` 变了就 `resetForNewUser()`。这样按返回键取消添加是回到首页，而不是退出应用。

**上限 8 个账号，按最近使用排序。** 电视上没人会存几十个账号；`upsert` 把用过的提到最前面，切换列表的顺序就是使用频率。

---

## 12. 设置界面

**一级菜单是分组面板，不是 AlertDialog 列表。** 原来七项排成一列纯文字，每项把当前值写进句子里（"自动播放下一集：开"），眼睛必须读完整行才知道现在是什么状态。现在按播放 / 字幕 / 界面 / 系统分四组，左边名字、右边值，扫一列就够了。开关类（自动连播）左右键直接切，不再弹一次对话框再确认一次；多档位和需要选列表的（跳过片尾有 11 档）仍然进子弹窗，左右键按十几次不是"更少的操作"。

**从子页面回来落在原来那一行。** 每次打开子对话框前先 `dismiss()` 设置面板，返回时重建；如果不记住焦点，从"高级设置"退回来会跳回第一项，等于让用户重新找一遍。`SettingsDialog` 暴露 `focusIndex`，`HomeActivity` 存一份，重开时传回去。

**标签的显隐和顺序合在一个列表里。** 原来是两个对话框：先勾选要显示的库，再进另一个排顺序。对老人来说这是两次记忆负担，而且两次之间看不出关联。现在一个列表，OK 切换显示、左右移动位置、底部「保存」一次提交；`TabOrder.apply()` 负责把存下来的顺序和当前的库列表对齐（新增的库排最后，删掉的忽略）。

**字幕四项合成一个对话框，带实时预览。** 模式、字号、字体、颜色、语言分散在四个地方时，改完字号得退出去看播放效果。现在上面是预览行，下面五行设置，左右键直接改，预览立刻跟着变。语言需要跳转到语言选择列表，所以那一行是"导航行"而不是"循环行"。

**高级设置用真对话框，不用 AlertDialog 的列表。** `setItems` 只能列文字，当前值得写进每一项的标题里（"显示全部影片：开"），每次都要读完整行才知道现在是什么状态。对话框里每行左边是名字、右边是当前值，值会随操作立刻刷新，眼睛只需要看右边一列。

**面板尺寸按屏幕的 dp 算，不按像素百分比。** 这台电视是 1920×1080、density 320，也就是 960×540dp——一直按 1080p 的像素去想，就会得出"600dp 只占三成屏宽"这种错的结论。早先按 `屏宽像素 × 0.6` 取宽，得到 1150px，正好是屏宽的六成，名字和值之间空出一大片；后来改成固定 480dp 宽、上下各留 25dp（即高 490dp），两个面板一样大，来回切不会跳。高度不是让内容自己撑：内容撑出来的高度随行数变，高级设置只有 7 行就会比设置矮一截，所以 `SettingsPanelDialog` 直接按 `屏高 - 50dp` 定死，列表区用 `layout_weight` 吃掉多余空间，底部提示始终贴着下边。

**运行信息单独用 600dp。** 它的值是分辨率、设备 ID、内存这类长字符串，和"名字 + 短值"的设置项不是一回事，挤到 480dp 会折行。

**「继续观看」取 24 条留 20 条。** 原来只要 12 条，Emby 的 `Resume` 里排在前面的可能包含刚点开、进度还是 0 的条目，被 `.filter { position > 0 }` 滤掉后不足 12，表现为"明明还有没看完的却不见了"。现在过滤条件改成 `played != true`，向服务端多要 8 条做缓冲。

## 13. 联网字幕与自动纠偏

**开关默认关，key 由用户填。** 联网取字幕要往外发片名和 IMDB id，还要用户自己的 SubDL key，默认打开等于替用户做决定。设置里「字幕 → 联网找字幕」是总开关，「字幕源」里填 key、开纠偏、清缓存。key 不编进 APK —— 编进去的免费 key 被别人蹭配额时，用户连换都没得换。

**触发条件用音轨语言，不用 `OriginalLanguage`。** 一部日语片配了国语配音，用户要的是中文字幕，不是日文字幕。`SubtitlePolicy.needsRemote(audioLang, subtitleLang, hasMatchingTrack)` 把三件事收成一个纯函数：偏好不是「原声」、片源里没有匹配轨、音轨语言和偏好对不上。音轨语言缺失（`und`）按外文处理。

**先下到本地，再交给播放器。** 这条在 6.7 已经说过一次，联网字幕是同一个理由：远端 URL 交给 ExoPlayer，404 会把整片拖死。现在统一走 `SubtitleFetcher` 下载 → `SubtitleText.unwrap` 归一化 → 落 `cacheDir/subs`，播放器只读本地文件。

**归一化做三件事，缺一不可。** SubDL 给的是 zip（实测 `Inception` 的包内是 `....hk.srt`，UTF-8），所以先按 `PK` 头判断、流式解出第一个 `.srt/.ass/.ssa/.vtt`，单条上限 4MB；再解字符集，严格 UTF-8 → GB18030 → Big5，中文外挂字幕 GBK 很常见，不转码就是满屏乱码；最后用 `SourcePicker.looksLikeSubtitle` 验内容，200 但返回错误页的情况在 6.7 也踩过。

**排序只做一件事：让同版本优先。** 版本名 token 的 Jaccard 打底，分辨率、片源、发布组各给一次加分，SDH 扣分。分数低于 0.45 且不是唯一候选就放弃 —— 宁可没字幕，也不要错位的字幕，因为错位比没有更让人困惑。

**预取在详情页，播放器不等网络。** 205ms RTT 下搜索加下载是两次往返，在 `startSource` 里同步等就是两三秒黑屏。详情页元数据到位就发请求，播放器只查缓存；没找到写 7 天的 miss 标记，同一部片子不会反复问。

**纠偏默认关，且只在联网字幕上生效。** 内嵌字幕的时间轴由容器保证，没有纠的必要；联网字幕才可能整体偏移。开启后这条字幕不走 `SubtitleConfiguration`，而是自己解析、自己画 —— 因为 Media3 没有"播放中改字幕时间轴"的接口，重新 prepare 每次都要黑一下屏。

**判断要不要纠，比纠本身更重要。** 死区 250ms：小于它一律不动。为了纠 100ms 跳一次，收益为零、代价是当前那条字幕闪一下。测量本身的成本可以忽略（音频已经解码，tee 一份只是几十毫秒的相关运算），所以闸门存在的理由不是省算力，是避免无谓的跳动。

**一次「看着对」不能永久关检查。** 23.976 和 25 互转的片子，前三十秒几乎必然对齐，两小时后差五分钟。所以只在两个条件同时成立时才允许停止探测：帧率一致、时长差小于 1 秒；否则只能降频。降频梯度是 60s → 5min → 30min。

**锚点靠 `onPositionDiscontinuity`，不靠轮询。** `TeeAudioProcessor` 的 `handleBuffer` 不带时间戳，只有 `flush` 时能重新对表。seek 时立刻更新 `SyncProbe.positionMs`，比每秒轮询准得多；即使如此仍有几十毫秒误差，字幕容差在 200ms 以上，可以接受。

**透传时静默退出。** 音频以 AC3/DTS 直通给电视或功放时，`AudioProcessor` 链被跳过，一个 PCM 样本都拿不到。`EnvelopeSink.flush` 里检查编码是不是 `ENCODING_PCM_16BIT`，不是就让估计器一直拿不到数据，自然退出，不影响播放、不报错。

## 14. 剧集详情页与「继续观看」的移除

**长按 OK 弹菜单，不是加一颗按钮。** 「继续观看」的卡片只有 200×112dp，再挂按钮就没地方放标题了；而且这两个动作一个月也用不上一次，常驻在界面上只会让第一屏更挤。长按的判据用 `setOnLongClickListener`：`View.onKeyDown` 对确认键在 `repeatCount == 0` 时就会 `checkForLongClick`，`onKeyUp` 看到 `mHasPerformedLongPress` 就不再触发点击，两件事框架已经分开了，不用自己数 `repeatCount`。

**菜单里先「移除」后「详情」。** 两个都是低频动作，顺序按用户的原话排。焦点落在第一项，长按本身已经是一次明确的意图，不需要再让用户多按一下。

**「移除」只藏起来，不写服务端。** 隐私需求是"别让家里人看见我在看什么"，`/Sessions/Playing/Stopped` 之类的接口改的是账号数据，会影响别的客户端，而且需要额外权限。所以存在本机 `Session.hiddenResume` 里，按 `server + userId` 分账，跟着 `Repo.loadHome()` 的 `resume` 一起过滤。

**重新播放就是撤销。** `Repo.applyLocalProgress()` 收到进度先把这条从隐藏集合里摘掉。没有单独的「恢复」入口 —— 老人不会去找它，而"我重新看了它就该回来"符合直觉。这也顺带解释了为什么隐藏集合不设过期时间：它只在用户真的再打开那一集时才失效。

**`Repo.hideResume()` 同时改缓存。** 只写 SharedPreferences 的话，`homeCache` 里还留着那条，返回首页又会出现（`homeCache` 的 TTL 是 30 分钟）。所以它顺手把缓存里的 `resume` 摘掉并返回新的 `HomeData`，首页直接重绘，不走网络。

**剧集页是"整部剧"的页，不是某一集的页。** 现有的 `DetailActivity` 是**条目**级的：片源、音轨、字幕、从头播放、下一集，全部围绕"马上要播的这一集"。而「继续观看」里的条目是一集，用户想知道的是"这部剧一共多少集、我看到第几集了、下一集从哪开始"。两件事塞进一页就会变成"这一集的片源"和"整部剧的集数"混在一起。

所以 `SeriesActivity` 只有四样东西：整部剧的海报、标题、简介、**整季的集数网格**。没有片源/音轨/字幕胶囊 —— 那些是"这一集怎么播"的问题，点了某一集直接开播，播放器里再调。

**集数网格不分季。** 分季就要有季的选择器，那是一次额外的"请选择"。一页铺开、标签写成「第2季 第5集」（`episodeNumberLabel` 已有的规则：第一季只写集号），滚动即可，焦点还能直接落在上次看的那一集上。

**默认动作是"继续"，不是"第一集"。** `targetEpisode()` 的优先级：入口带进来的那一集（没看完）→ 任何有进度的一集 → 第一个没看过的 → 第一集。按钮文案跟着变（「继续播放 第5集」/「播放 第5集」），有进度时才出现「从头播放」。

**电影没有"整部剧"这一层。** `seriesId` 为空说明它就是一部电影，直接走原来的 `DetailActivity` —— 那一页本来就是整部电影的信息，再套一层是多余的。

**简介给到五行，靠缩小集数卡片腾空间。** 这一页的主角仍是集数网格，但三行简介装不下剧情梗概。原来四行时网格只剩 1.7 行、第二行永远露半截，是因为空间全花在文字上；现在简介放宽到五行，同时把集数卡片从 84dp 压到 64dp、文字 18sp 压到 16sp，行高从 94dp 降到 72dp，按钮和标签的上边距再各收 4dp —— 省下的高度足够覆盖多出的两行简介，一屏能看到的集数不减反增。

**列数从 12 提到 16，卡片才真的整体变小。** 只压高度时，1080p 下网格仍是 12 列，卡片变成 120×64dp 的扁条（1.9:1），大屏上更扁。`gridSpan()` 的目标列宽从 112dp 降到 96dp、上限从 12 提到 16：1080p 的 1538dp 可用宽正好排 16 列，每张约 88×64dp，回到接近方形的比例；只改上限不改列宽没用，112dp 算出来是 13 列。上限 16 仍低于主网格的 20（见 7.4），D-pad 横向能走。

**网格必须裁剪自己。** 一开始 `rvEpisodes` 抄了旧详情页的 `clipChildren="false"`（那边是单行横向条，不会纵向溢出，所以没事）。到了网格上，`scrollToPositionWithOffset` 把当前集所在的那一行顶到可视区顶部，上一行就跑到网格边界外面 —— 而 `clipChildren="false"` 让它照样画，于是第 1~5 集的卡片直接盖在「继续播放」「从头播放」和「选集 共 12 集」上面。焦点缩放（1.04）只需要 3dp 的余量，网格自带的 6dp/10dp padding 就够，不用开 `clipChildren`。

**定位用"最小滚动"，不是"顶到最上面"。** `scrollToPositionWithOffset(index, 0)` 会让目标行贴顶，用户一进来就看见列表停在中途。改成算行高（卡片高 + 上下 margin）、拿当前滚动量，只补足"这一行看不全"的差额；顺带把向上越界也处理了，`focusEpisodeAt()` 复用同一个函数。

**下键从按钮进网格，落在当前集上。** 从「继续播放 第 10 集」按下键却跳到第 1 集，等于把用户的意图丢了。按钮上挂 `OnKeyListener` 截 `DPAD_DOWN`，直接 `requestFocus()` 到 `targetEpisode()` 那张卡；其它方向键照常交给框架。

**看完一集回来，焦点还在那一集上。** `playEpisode()` 记下 `returnFocusId`，`onResume` 时把它放回去。光靠这个不够：这台 ROM 上"不保留活动"是开着的（见 3.1），去播放器就等于销毁页面，回来是全新实例 —— 所以焦点还要进 `onSaveInstanceState`，`onCreate` 里读回来，等网格布局完再落焦点（`doOnceAfterLayout`，此时 `findViewByPosition` 才拿得到 View）。两条路都走，哪种回收方式都对。
