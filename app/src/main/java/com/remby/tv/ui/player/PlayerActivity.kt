package com.remby.tv.ui.player

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoTimeoutException
import androidx.media3.ui.PlayerView
import com.remby.tv.App
import com.remby.tv.BuildConfig
import com.remby.tv.R
import com.remby.tv.api.EmbyException
import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.audioStream
import com.remby.tv.api.model.videoStream
import com.remby.tv.data.LangPrefs
import com.remby.tv.data.SourcePicker
import com.remby.tv.player.Diagnostics
import com.remby.tv.player.FailureClassifier
import com.remby.tv.player.FailureKind
import com.remby.tv.player.PlaybackAttempt
import com.remby.tv.player.PlaybackPolicy
import com.remby.tv.player.engine.Media3Config
import com.remby.tv.player.engine.Media3Engine
import com.remby.tv.player.engine.PlaybackEngine
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.toast
import com.remby.tv.ui.common.tvFocusScale
import com.remby.tv.util.formatDuration
import com.remby.tv.util.msToTicks
import java.util.concurrent.atomic.AtomicBoolean
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播放页。
 *
 * 这里的核心不是 UI，是**怎么在 S905 上把一个五花八门的文件放出来**：
 *   1. 服务器不转码 → 只能直连原始文件
 *   2. 21% 是 DTS、25% 是 HEVC 10bit、12% 是 4K → 硬解覆盖不了
 *   3. 所以默认 AUTO（能用硬解就用），失败一次立刻整体切 FFmpeg 软解
 *   4. 还不行就换下一个片源；所有片源都不行才告诉用户"换一部吧"
 *
 * 全程不出现"请选择片源/解码方式"的对话框。老人只需要按一个键。
 */
class PlayerActivity : Activity() {

    companion object {
        private const val TAG = "RembyTV"
        private const val E_ID = "item_id"
        private const val E_TITLE = "title"
        private const val E_START = "start_ms"
        private const val E_SOURCE = "media_source_id"
        private const val E_AUDIO = "audio_ordinal"
        private const val E_SUB = "subtitle_ordinal"

        /** 用户在详情页没动过 → 音轨/字幕交给下面的自动逻辑挑 */
        const val TRACK_AUTO = -1

        /** 用户明确把字幕关掉了（和"没选过"要区分开） */
        const val SUB_OFF = -2

        private const val AUTO_HIDE_MS = 5_000L
        private const val PROGRESS_INTERVAL_MS = 10_000L

        /** 起播后等多久取一次链路读数（带宽估计头几秒不准） */
        private const val LINK_SAMPLE_DELAY_MS = 10_000L
        private const val UI_TICK_MS = 500L

        /** 释放超过这个时长就打线程栈（debug 用，见 startReleaseWatchdog） */
        private const val RELEASE_WARN_MS = 350L

        /** 控制条隐藏时，← → 的快捷步长 */
        private const val SEEK_STEP_MS = 10_000L
        private const val SEEK_THROTTLE_MS = 130L

        /**
         * 精调时的步长分档：按得越久走得越快。
         * 单次点按永远是 10 秒，好掐位置；一直按住就自动升到 2 分钟/步，
         * 2 小时的片子扫到头也就几秒。
         */
        private const val SCRUB_STEP_1 = 10_000L
        private const val SCRUB_STEP_2 = 30_000L
        private const val SCRUB_STEP_3 = 60_000L
        private const val SCRUB_STEP_4 = 120_000L
        private const val SCRUB_TIER_2_MS = 1_200L
        private const val SCRUB_TIER_3_MS = 2_500L
        private const val SCRUB_TIER_4_MS = 4_000L

        private const val HINT_MS = 900L
        private const val WATCHDOG_MS = 30_000L

        /** 看门狗最多等几轮（每轮 30s）就明确失败，避免无限转圈 */
        private const val MAX_WATCHDOG_ROUNDS = 3

        /**
         * 进度条刻度的上限，必须和 layout 里的 android:max 一致。
         *
         * 原来是 1000：2 小时的片子一格约 7 秒，按一次 10 秒有时候只走一格、
         * 甚至因为取整纹丝不动 —— 老人看到的就是"按了没反应"。10 万格之后
         * 一格 0.07 秒，位置完全跟手，也不会有取整的呆区。
         */
        private const val SEEK_MAX = 100_000

        /**
         * 圆圈"滑"到新位置用的时长，按位移算而不是固定值。
         * 挪 10 秒要跟手（90ms 就够），挪半小时得能看清是滑过去的（最多 320ms）。
         */
        private const val SLIDE_MIN_MS = 90L
        private const val SLIDE_MAX_MS = 320L
        private const val SLIDE_MS_PER_PX = 1.5f

        /** seekTo 之后这段时间内按目标位置显示，别让进度条弹回老位置 */
        private const val SEEK_SETTLE_MS = 1_500L

        fun intentFor(
            context: Context,
            itemId: String,
            title: String,
            startMs: Long,
            mediaSourceId: String? = null,
            audioOrdinal: Int = TRACK_AUTO,
            subtitleOrdinal: Int = TRACK_AUTO,
        ): Intent =
            Intent(context, PlayerActivity::class.java).apply {
                putExtra(E_ID, itemId)
                putExtra(E_TITLE, title)
                putExtra(E_START, startMs)
                putExtra(E_SOURCE, mediaSourceId)
                putExtra(E_AUDIO, audioOrdinal)
                putExtra(E_SUB, subtitleOrdinal)
            }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var playerView: PlayerView
    private lateinit var controls: View
    private lateinit var tvTitle: TextView
    private lateinit var tvTrackInfo: TextView
    private lateinit var tvPosition: TextView
    private lateinit var tvDuration: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var tvScrubHint: TextView
    private lateinit var btnPlay: TextView
    private lateinit var tvHint: TextView
    private lateinit var tvError: TextView
    private lateinit var loadingPanel: View
    private lateinit var tvLoading: TextView

    private var loadingVisible = false

    private var slideAnim: ValueAnimator? = null

    private var engine: PlaybackEngine? = null
    private val player: Player? get() = engine?.player

    private var itemId: String = ""
    private var title: String = ""
    private var startMs: Long = 0L

    /** 详情页指定要哪个版本；null = 用第一个 */
    private var wantSourceId: String? = null

    /** 详情页指定的音轨 / 字幕；TRACK_AUTO = 让下面自己挑 */
    private var wantAudio: Int = TRACK_AUTO
    private var wantSub: Int = TRACK_AUTO

    private var sources: List<MediaSource> = emptyList()
    private var sourceIndex = 0
    private var softLevel = 0          // 0 = AUTO，1 = 全 FFmpeg
    private var attempts: List<PlaybackAttempt> = emptyList()
    private var attemptIndex = 0
    private var playSessionId: String? = null

    private var resumeMs: Long = 0L
    private var startedReported = false

    /** 本次 Activity 出过画没有 —— 决定缓冲圈要不要延迟 400ms 再显示 */
    private var firstFrameSeen = false

    /**
     * 本次播放里**真的卡过**没有（已经出画之后又退回缓冲）。
     *
     * 这是唯一可信的"网络/解码跟不上"证据 —— 是已经发生的事实，不是估计。
     * buildEngine 用它决定要不要把缓冲加大。只加不减：卡过一次就说明
     * 这台机器在这个片源上需要更大余量，再退回小缓冲只会重复卡。
     */
    private var rebufferSeen = false

    /**
     * **当前这个播放器实例**出过画没有。
     *
     * 换源/换解码器时必须清零：不然看门狗第一行就 return，
     * 新起的播放器如果一直不出画面，就再也没人管它了（黑屏卡死）。
     */
    private var renderedThisSource = false

    /** 本轮起播看门狗已经跳了几次，用于给它一个终点 */
    private var watchdogRounds = 0

    /** prepare 的协程。singleTask 复用时要取消上一次，见 prepare() */
    private var prepareJob: Job? = null

    /** 链路探测的协程。与 prepare 解耦，起播后才跑 */
    private var linkJob: Job? = null

    private var trackInfoApplied = false
    private var controlsVisible = false
    private var lastSeekAt = 0L
    private var destroyed = false

    // ---- 进度精调（进度条聚焦）状态 ----
    private var scrubActive = false

    /**
     * 这次打开控制条之后，到底有没有真的按过左右键。
     *
     * 不能再用"指示器和播放位置差多少"来判断：播放一直在往前走，
     * 打开控制条两秒后再按 OK，差值自然就是 -2 秒，会被误判成"用户调过"，
     * 于是不关控制条反而往回跳一下。只有按键才算数。
     */
    private var scrubMoved = false

    private var scrubTargetMs = 0L
    private var scrubDir = 0
    private var scrubHoldStart = 0L
    private var lastSeekTargetMs = -1L
    private var lastSeekIssuedAt = 0L

    // ------------------------------------------------------------ 生命周期

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)

        playerView = findViewById(R.id.playerView)
        controls = findViewById(R.id.controls)
        tvTitle = findViewById(R.id.tvTitle)
        tvTrackInfo = findViewById(R.id.tvTrackInfo)
        tvPosition = findViewById(R.id.tvPosition)
        tvDuration = findViewById(R.id.tvDuration)
        seekBar = findViewById(R.id.seekBar)
        tvScrubHint = findViewById(R.id.tvScrubHint)
        btnPlay = findViewById(R.id.btnPlay)
        tvHint = findViewById(R.id.tvHint)
        tvError = findViewById(R.id.tvError)
        loadingPanel = findViewById(R.id.loadingPanel)
        tvLoading = findViewById(R.id.tvLoading)

        // 刻度上限写在代码里也设一次，避免哪天 layout 和常量对不上
        seekBar.max = SEEK_MAX

        readIntent(intent)

        if (itemId.isEmpty()) {
            showError("参数错误")
            return
        }

        tvTitle.text = title
        tvDuration.text = "00:00"

        btnPlay.tvFocusScale(1.04f)
        btnPlay.setOnClickListener { togglePlay() }

        // 进度条拿到焦点 = 进入"精调"状态：← → 只动指示器，不发请求
        seekBar.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                beginScrub()
            } else {
                scrubActive = false
                tvScrubHint.hide()
                restoreLivePosition()
            }
        }

        prepare()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        // singleTask：同一时间只留一个播放器实例
        setIntent(intent)
        releasePlayer()
        readIntent(intent)
        startedReported = false
        firstFrameSeen = false
        renderedThisSource = false
        attempts = emptyList()
        attemptIndex = 0
        sourceIndex = 0
        softLevel = 0
        scrubActive = false
        trackInfoApplied = false
        tvTitle.text = title
        tvError.hide()
        hideLoading()
        prepare()
    }

    /**
     * 从 Intent 里取出这次要播什么。
     * 首次进来和 singleTask 复用（onNewIntent）走的都是这一份，别写两遍。
     */
    private fun readIntent(intent: Intent?) {
        itemId = intent?.getStringExtra(E_ID).orEmpty()
        title = intent?.getStringExtra(E_TITLE).orEmpty()
        startMs = intent?.getLongExtra(E_START, 0L) ?: 0L
        resumeMs = startMs
        wantSourceId = intent?.getStringExtra(E_SOURCE)
        wantAudio = intent?.getIntExtra(E_AUDIO, TRACK_AUTO) ?: TRACK_AUTO
        wantSub = intent?.getIntExtra(E_SUB, TRACK_AUTO) ?: TRACK_AUTO
    }

    override fun onStop() {
        super.onStop()
        // 看门狗和两个 ticker 都挂在主线程 Handler 上，退到后台照样会跑。
        // 尤其是看门狗：30 秒后它会 startSource()，而新播放器是 playWhenReady=true ——
        // 人不在电视机前，画面也能突然出声
        cancelWatchdog()
        ui.removeCallbacks(uiTicker)
        ui.removeCallbacks(progressTicker)

        val p = player ?: return
        if (p.isPlaying) p.pause()
        reportProgress(paused = true)
    }

    override fun onStart() {
        super.onStart()
        // 从后台回来接着转：上面 onStop 把三个定时器都停了
        if (destroyed || player == null) return
        startUiTicker()
        startProgressTicker()
        startWatchdog()
    }

    override fun onDestroy() {
        destroyed = true
        ui.removeCallbacksAndMessages(null)
        reportStopped()
        releasePlayer()
        linkJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------ 准备

    private fun prepare() {
        // singleTask 复用时会连着进来两次（按 HOME 再点播放）。不取消上一次的话，
        // 它回来时用的是**已经被覆盖**的 itemId + 自己的 mediaSources，
        // 会再起一个播放器，playSessionId 也串台
        prepareJob?.cancel()
        showLoading("正在打开…")
        prepareJob = scope.launch {
            try {
                val uid = App.session.userId
                if (uid.isNullOrEmpty()) {
                    showError("登录状态失效，请回首页重新登录")
                    return@launch
                }
                val info = withContext(Dispatchers.IO) {
                    App.repo.server.playbackInfo(
                        itemId = itemId,
                        userId = uid,
                        startTicks = startMs.msToTicks(),
                        maxBitrate = maxStreamingBitrate(),
                    )
                }
                playSessionId = info.playSessionId
                val list = info.mediaSources.orEmpty()
                if (list.isEmpty()) {
                    showError("这部片子暂时播不了\n换一部试试吧")
                    return@launch
                }
                sources = list
                // 详情页指定了版本就用那个；没指定（继续观看、外部拉起）或对不上
                // （服务端换了 id）时，必须自己按同一套打分重选一遍。
                // 直接取 list[0] 等于绕过 SourcePicker —— 服务端把 4K 版排第一，
                // 这台 1080p 的电视就会去拉 3.7Mbps 的 2160p HEVC，一直卡缓冲。
                sourceIndex = wantSourceId
                    ?.let { id -> list.indexOfFirst { it.id == id } }
                    ?.takeIf { it >= 0 }
                    ?: bestSourceIndex(list)
                softLevel = 0
                attempts = PlaybackPolicy.plan(list.size, sourceIndex)
                attemptIndex = 0
                // ★ 速率读数在起播之后异步取，绝不挡在 startSource() 前面
                logBandwidth()
                startSource()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showError(friendly(e))
            }
        }
    }

    /**
     * 没有外部指定版本时的兜底：和详情页用同一套打分挑一条。
     *
     * 这条路径原来写死成 `0`，也就是"服务端排第一的那条"。Emby 的
     * PlaybackInfo 默认把最高画质排在第一位，于是「继续观看」进来必播 4K，
     * SourcePicker 里那套分辨率/位深/码率扣分完全没生效。
     */
    private fun bestSourceIndex(list: List<MediaSource>): Int {
        val best = SourcePicker.pick(
            sources = list,
            runtimeTicks = list.firstOrNull()?.runTimeTicks ?: 0L,
            linkMbps = App.linkMbps,
            policy = App.sourcePreset.policy,
        ) ?: return 0
        return list.indexOf(best).coerceAtLeast(0)
    }

    /**
     * 向服务端要流时声明的码率上限。
     *
     * 「流畅优先」预设本来就有 8Mbps 的硬上限，这里必须跟着走，
     * 否则服务端照样会把 20Mbps 的片源丢过来，预设等于没设。
     */
    private fun maxStreamingBitrate(): Int {
        val cap = App.sourcePreset.policy.maxCapMbps
        return if (cap.isFinite()) (cap * 1_000_000.0).toInt() else 20_000_000
    }

    /**
     * 打一条下载速率读数到日志，**只用于诊断，不参与任何决策**。
     *
     * 这个数字来自播放器自己的 DefaultBandwidthMeter，它量的是"播放器最近
     * 一次读数据有多快"。问题在于**播放器自己会节流**：缓冲填满就停手，
     * 于是这个读数天然被当前片源的码率卡住，只能当链路容量的**下界**，
     * 不是容量本身。实测 1080p（2.4Mbps 码率）播放时报 2.4 Mbps，
     * 而同一时刻 wlan0 逐秒采样是 26~46 Mbps。
     *
     * 所以它绝不能喂给 App.setLinkMbps()：
     *   - 选源会把上限压成"当前这条流的码率"，越选越低，自我强化；
     *   - `lowBandwidth`（<8Mbps）会永远成立，缓冲被从 20s/45s 砍到 10s/20s，
     *     反而更容易卡。
     * 之前那个 HTTP Range 探测同样量不准（六次探测 1.2/2.4/3.4/6.3/31.3/40.9
     * Mbps，探测连接还跟播放抢带宽），已经删掉了。结论是：**这条链路上
     * 量不到真实容量**，宁可不量。
     *
     * 注意不能塞进 prepareJob：那条协程会被 onNewIntent 取消，
     * 而 runCatching 会连 CancellationException 一起吞掉，
     * 于是旧任务继续往下走、用新的 itemId 起一次播放器。
     */
    private fun logBandwidth() {
        linkJob?.cancel()
        linkJob = scope.launch {
            // 头 10 秒还在起播/缓冲，估计值不准，等它稳下来
            delay(LINK_SAMPLE_DELAY_MS)
            val mbps = engine?.bandwidthMbps ?: return@launch
            if (mbps > 0) {
                Log.i(TAG, "download rate ${"%.1f".format(mbps)} Mbps (下界估计，不参与决策)")
            }
        }
    }

    /** 按当前 sourceIndex / softLevel 起播 */
    private fun startSource() {
        val src = sources.getOrNull(sourceIndex)
        if (src == null) {
            showError("这部片子暂时播不了\n换一部试试吧")
            return
        }
        val url = sourceUrl(src)
        if (url.isEmpty()) {
            escalate("没有播放地址")
            return
        }

        // 换源/换解码器前先记住位置
        player?.let { if (it.currentPosition > 0) resumeMs = it.currentPosition }
        releasePlayer()
        // 新实例还没出过画，看门狗要重新算
        renderedThisSource = false

        showLoading(if (softLevel > 0) "正在换一种解码方式…" else "正在打开…")
        // url 尾巴带 api_key，整条打进 logcat 等于把 token 写在日志里
        Log.i(TAG, "startSource idx=$sourceIndex soft=$softLevel ${url.substringBefore('?')}")

        val newEngine = buildEngine(src)
        engine = newEngine
        playerView.player = newEngine.player
        trackInfoApplied = false

        applyInitialTrackPrefs(newEngine.player)
        newEngine.prepare(buildMediaItem(src, url), resumeMs.coerceAtLeast(0L))

        startUiTicker()
        startProgressTicker()
        startWatchdog()
    }

    private fun buildEngine(src: MediaSource): PlaybackEngine {
        val profile = App.runtimeProfile
        // 这里以前是"链路探测 < 8Mbps 就把缓冲砍到 10s/20s"。那个读数其实量的是
        // 当前流的下载速率（播放器自己会节流），永远小于 8Mbps，于是每次播放都
        // 被误判成弱网、缓冲被砍一半 —— 反而更容易卡。现在改成用**真的卡过**
        // 这个事实：只有中途已经出画又回缓冲了，才把缓冲加大，没出问题就不动。
        val grown = rebufferSeen
        val config = Media3Config(
            softwareOnly = softLevel > 0,
            videoNeedsFfmpeg = SourcePicker.videoNeedsFfmpeg(src.videoStream),
            audioNeedsFfmpeg = SourcePicker.audioNeedsFfmpeg(
                SourcePicker.preferredAudioStream(src)?.codec,
            ),
            bufferMinMs = if (grown) minOf(profile.bufferMinMs + 10_000, 30_000)
            else profile.bufferMinMs,
            bufferMaxMs = if (grown) minOf(profile.bufferMaxMs + 15_000, 60_000)
            else profile.bufferMaxMs,
            token = App.session.token,
        )
        val newEngine = Media3Engine(this, config)
        newEngine.player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                Log.i(TAG, "state=$state dur=${player?.duration} pos=${player?.currentPosition}")
                when (state) {
                    Player.STATE_READY -> {
                        // 首次出画要等 onRenderedFirstFrame 才撤圈（READY 时屏幕可能还是黑的）；
                        // 但中途 seek 回来不会再触发首帧回调，这里必须自己撤，否则圈会一直转。
                        val seen = firstFrameSeen
                        firstFrameSeen = true
                        cancelWatchdog()
                        if (!startedReported) {
                            startedReported = true
                            reportStart()
                        }
                        if (seen) hideLoading()
                        hideHint()
                        updatePlayButton()
                    }
                    Player.STATE_BUFFERING -> {
                        // 已经出过画又回缓冲 = 真的卡了，记下来给下一次 buildEngine
                        if (firstFrameSeen) {
                            rebufferSeen = true
                            Log.w(TAG, "中途缓冲 pos=${player?.currentPosition}")
                        }
                        // 起播时立刻转，中途小缓冲延迟 400ms 再转，免得一闪一闪
                        showLoading("正在缓冲…", if (firstFrameSeen) 400L else 0L)
                    }
                    Player.STATE_ENDED -> finishPlayed()
                    else -> Unit
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePlayButton()
                if (isPlaying) {
                    hideHint()
                    // 真的在播了就说明有画面，圈必须撤（暂停时 seek 也走 STATE_READY 那条）
                    hideLoading()
                }
            }

            /** 画面真的出来了才撤掉转圈 —— STATE_READY 只代表"准备好"，屏幕可能还是黑的 */
            override fun onRenderedFirstFrame() {
                renderedThisSource = true
                firstFrameSeen = true
                hideLoading()
            }

            override fun onTracksChanged(tracks: Tracks) {
                // 第一次拿到完整轨道列表时决定音轨/字幕。
                // 注意要等音频轨出现 —— 首帧的 tracks 可能只有视频，过早决策会漏掉音轨。
                val hasAudio = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO }
                if (!trackInfoApplied && hasAudio) {
                    trackInfoApplied = true
                    onTracksReady()
                } else {
                    refreshTrackInfo()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // 只认当前这个播放器。换源、释放的过程中旧播放器还会继续回调，
                // 尤其是 release() 超时 —— Media3 不往外抛，而是给监听器发一条
                // onPlayerError，当成播放失败处理就会在退出时把播放重新拉起来。
                if (engine !== newEngine) return
                onPlaybackFailure(error)
            }
        })
        return newEngine
    }

    /**
     * 这条源最终要播的地址。
     *
     * 「服务端给了直链就用、没给就自己拼」这件事已经下沉到 adapter（A5），
     * Activity 只负责把 itemId / 会话 / token 递过去。
     */
    private fun sourceUrl(src: MediaSource): String =
        App.repo.server.sourceUrl(
            src = src,
            itemId = itemId,
            playSessionId = playSessionId,
            token = App.session.token,
        )

    private fun buildMediaItem(src: MediaSource, url: String): MediaItem {
        val builder = MediaItem.Builder().setUri(App.repo.server.absolute(url))
        // 显式指定容器：URL 尾巴带一堆 query，ExoPlayer 有时猜不出来
        val ext = src.container?.lowercase()?.takeIf { it.isNotEmpty() }
            ?: url.substringBefore('?').substringAfterLast('.', "").lowercase()
        when (ext) {
            "mkv" -> builder.setMimeType(MimeTypes.VIDEO_MATROSKA)
            "mp4", "m4v", "mov" -> builder.setMimeType(MimeTypes.VIDEO_MP4)
            "ts", "m2ts", "mts" -> builder.setMimeType(MimeTypes.VIDEO_MP2T)
            "webm" -> builder.setMimeType(MimeTypes.VIDEO_WEBM)
            else -> Unit
        }
        return builder.build()
    }

    private fun releasePlayer() {
        cancelWatchdog()
        ui.removeCallbacks(uiTicker)
        ui.removeCallbacks(progressTicker)
        playerView.player = null
        // 先摘掉引用再释放：release() 超时会回调 onPlayerError，
        // 那时 engine 已经不是这个了，监听器里的 `engine !== newEngine` 才会生效
        val dying = engine
        engine = null
        dying?.let { e ->
            val finished = AtomicBoolean(false)
            if (BuildConfig.DEBUG) startReleaseWatchdog(finished)
            val t0 = SystemClock.elapsedRealtime()
            runCatching { e.player.stop() }
            runCatching { e.close() }
            val cost = SystemClock.elapsedRealtime() - t0
            if (cost > 300L) Log.w(TAG, "释放播放器耗时 ${cost}ms")
            finished.set(true)
        }
    }

    /**
     * 释放看门狗（仅 debug）。
     *
     * 真机上偶尔出现 `ExoTimeoutException: Player release timed out` —— release()
     * 等播放线程回应 EXIT 等满 5 秒。播放线程是解码/渲染线程，不是下载线程，
     * 所以卡住的多半是 `MediaCodec.release()` / Surface 摘除这类 native 调用。
     * 真卡住时把相关线程的 Java 栈打出来，才能确定是哪一步。
     */
    private fun startReleaseWatchdog(finished: AtomicBoolean) {
        Thread {
            runCatching {
                Thread.sleep(RELEASE_WARN_MS)
                if (finished.get()) return@Thread
                Log.w(TAG, "release 超过 ${RELEASE_WARN_MS}ms 未返回，打线程栈")
                Thread.getAllStackTraces().forEach { (t, st) ->
                    val name = t.name
                    val interesting = name.startsWith("ExoPlayer") ||
                        name.contains("Codec") || name.contains("OMX") ||
                        name.contains("Surface") || name == "main"
                    if (!interesting) return@forEach
                    Log.w(TAG, "STUCK[$name] ${t.state}\n" + st.joinToString("\n") { "    at $it" })
                }
            }
        }.apply {
            isDaemon = true
            name = "release-watchdog"
            start()
        }
    }

    // ------------------------------------------------------------ 音轨 / 字幕

    /**
     * 起播前的偏好设置。
     *
     * 音轨：中文优先（zh / chi / zho / cmn / yue 都算），没有中文就保持容器默认。
     * 字幕：先一律关掉。等拿到轨道列表、知道音轨是不是中文之后，再决定要不要开中文字幕 ——
     *      中文片还叠一层中文字幕纯属碍事，外语片没字幕老人根本看不懂。
     */
    private fun applyInitialTrackPrefs(p: Player) {
        runCatching {
            val b = p.trackSelectionParameters.buildUpon()
            b.setPreferredAudioLanguages(*LangPrefs.PREFERRED)
            b.setPreferredTextLanguages(*LangPrefs.PREFERRED)
            b.setSelectUndeterminedTextLanguage(false)
            b.setIgnoredTextSelectionFlags(C.SELECTION_FLAG_FORCED or C.SELECTION_FLAG_DEFAULT)
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            p.trackSelectionParameters = b.build()
        }
    }

    private fun onTracksReady() {
        val p = engine?.player ?: return
        val currentAudio = engine?.selectedAudioFormat

        // 详情页让用户改过音轨就按他的来，否则走自动（自动那套更懂
        // 硬解/软解两份轨道该挑哪一份）
        val audioCn = if (wantAudio >= 0) {
            applyTrackPick(p, C.TRACK_TYPE_AUDIO, wantAudio)
            LangPrefs.isChinese(currentAudio?.language)
        } else {
            applyChineseAudio(p, currentAudio)
        }

        when {
            wantSub == SUB_OFF -> disableSubtitles(p)
            wantSub >= 0 -> applyTrackPick(p, C.TRACK_TYPE_TEXT, wantSub)
            else -> applySubtitleDecision(p, audioCn)
        }
        refreshTrackInfo()
    }

    /**
     * 按序号选轨。
     *
     * 同一条轨可能同时挂在硬解和 FFmpeg 两个渲染器下，所以先找"这个序号能播"的那一组，
     * 都不行再退回第一个够长的组 —— 不这么做会选到一条渲染器根本不支持的轨。
     */
    private fun applyTrackPick(p: Player, type: Int, ordinal: Int) {
        val groups = groupsOf(p, type)
        if (groups.isEmpty()) return
        val g = groups.firstOrNull { ordinal < it.length && it.isTrackSupported(ordinal) }
            ?: groups.firstOrNull { ordinal < it.length }
            ?: return
        if (!g.isTrackSelected(ordinal)) overrideTrack(p, g, ordinal)
    }

    /** 用户明确关掉字幕 */
    private fun disableSubtitles(p: Player) {
        runCatching {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        }
    }

    private data class TrackRef(val group: Tracks.Group, val index: Int)

    private fun groupsOf(p: Player, type: Int): List<Tracks.Group> =
        p.currentTracks.groups.filter { it.type == type }

    private fun anyTrackHasLanguage(p: Player, type: Int): Boolean =
        groupsOf(p, type).any { g ->
            (0 until g.length).any { !g.getTrackFormat(it).language.isNullOrEmpty() }
        }

    private fun overrideTrack(p: Player, g: Tracks.Group, index: Int) {
        runCatching {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, index))
                .build()
        }
    }

    /**
     * 挑中文音轨，返回最终选中的到底是不是中文。
     *
     * 分两步，顺序不能反：
     *   ① 容器里有语言标签（chi / zh-CN / zh-TW / ...）→ 按语言精确定位
     *   ② 一条标签都没有（老 MKV 常见）→ 用面板元数据，按音频流顺序对位
     *
     * 为什么不只靠 setPreferredAudioLanguages：Media3 打分里 default 标记也有权重，
     * 遇到"英轨标了默认、中轨没标"的片子会挑错。所以只要认出中文轨，就显式覆盖。
     */
    private fun applyChineseAudio(p: Player, current: Format?): Boolean {
        if (LangPrefs.isChinese(current?.language)) return true

        // ① 按语言标签，把所有中文轨收集起来
        val cnRefs = ArrayList<TrackRef>(2)
        for (g in groupsOf(p, C.TRACK_TYPE_AUDIO)) {
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                if (LangPrefs.isChinese(f.language) || LangPrefs.isChineseText(f.label)) {
                    cnRefs.add(TrackRef(g, i))
                }
            }
        }

        if (cnRefs.isNotEmpty()) {
            // 同一个音轨可能同时出现在硬解和 FFmpeg 两个渲染器下，优先选能播的那份
            val supported = cnRefs.filter { it.group.isTrackSupported(it.index) }
            val pool = supported.ifEmpty { cnRefs }
            // 都是中文，那就挑最省 CPU 的：AC3/EAC3/AAC 有硬解，DTS 次之，TrueHD 只能软解
            val best = pool.minByOrNull { audioCost(it.group.getTrackFormat(it.index)) } ?: pool.first()
            if (!best.group.isTrackSelected(best.index)) {
                overrideTrack(p, best.group, best.index)
            }
            return true
        }

        // ② 按位置 —— 只有在容器完全没给语言时才敢这么干
        if (!anyTrackHasLanguage(p, C.TRACK_TYPE_AUDIO)) {
            val pos = SourcePicker.chineseAudioPosition(currentSource())
            if (pos >= 0) {
                val g = groupsOf(p, C.TRACK_TYPE_AUDIO).firstOrNull() ?: return false
                if (pos < g.length) {
                    if (!g.isTrackSelected(pos)) overrideTrack(p, g, pos)
                    return true
                }
            }
        }
        return false
    }

    /** 音轨的解码代价：0 = 有硬解，越大越吃 CPU */
    private fun audioCost(f: Format): Int {
        val mime = f.sampleMimeType ?: return 1
        return when {
            mime.contains("truehd") || mime.contains("true-hd") -> 3
            mime.contains("dts") -> 2
            else -> 0
        }
    }

    /**
     * 字幕：
     *   自动（默认）—— 音轨不是中文、且有中文字幕时才开
     *   一直开 / 一直关 —— 设置里指定的
     *
     * 中文片再叠一层中文字幕纯属碍事；外语片没字幕老人根本看不懂。
     */
    private fun applySubtitleDecision(p: Player, audioIsChinese: Boolean) {
        val mode = App.session.subtitleMode
        if (mode == 2) return
        if (mode == 0 && audioIsChinese) return

        val ref = findChineseTextTrack(p) ?: return
        runCatching {
            val b = p.trackSelectionParameters.buildUpon()
            b.setPreferredTextLanguages(*LangPrefs.PREFERRED)
            b.setSelectUndeterminedTextLanguage(false)
            b.setIgnoredTextSelectionFlags(C.SELECTION_FLAG_FORCED or C.SELECTION_FLAG_DEFAULT)
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            b.setOverrideForType(TrackSelectionOverride(ref.group.mediaTrackGroup, ref.index))
            p.trackSelectionParameters = b.build()
        }
    }

    /**
     * 找一条"真能显示出来"的中文字幕轨。
     * PGS/VobSub 这类 Media3 解不了的会被 isTrackSupported 挡掉 —— 选上了也只会黑屏，
     * 不如老实当它没有。
     */
    private fun findChineseTextTrack(p: Player): TrackRef? {
        for (g in groupsOf(p, C.TRACK_TYPE_TEXT)) {
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                if (LangPrefs.isChinese(f.language) || LangPrefs.isChineseText(f.label)) {
                    return TrackRef(g, i)
                }
            }
        }

        // 容器没语言标签 → 按面板的字幕顺序对位
        if (!anyTrackHasLanguage(p, C.TRACK_TYPE_TEXT)) {
            val pos = SourcePicker.subtitleStreams(currentSource())
                .indexOfFirst { LangPrefs.isChineseStream(it) }
            if (pos >= 0) {
                val all = ArrayList<TrackRef>()
                for (g in groupsOf(p, C.TRACK_TYPE_TEXT)) {
                    for (i in 0 until g.length) all.add(TrackRef(g, i))
                }
                val ref = all.getOrNull(pos)
                if (ref != null && ref.group.isTrackSupported(ref.index)) return ref
            }
        }
        return null
    }

    private fun refreshTrackInfo() {
        val p = engine?.player ?: return
        val parts = ArrayList<String>(2)

        engine?.selectedAudioFormat?.let { f ->
            parts.add(
                when {
                    LangPrefs.isChinese(f.language) -> "国语"
                    !f.label.isNullOrEmpty() -> f.label!!
                    f.language.isNullOrEmpty() -> "原声"
                    else -> f.language!!.uppercase()
                }
            )
        }

        selectedTextFormat(p)?.let { f ->
            parts.add(
                when {
                    LangPrefs.isChinese(f.language) -> "中文字幕"
                    !f.label.isNullOrEmpty() -> f.label!!
                    else -> "字幕"
                }
            )
        }

        tvTrackInfo.text = parts.joinToString(" · ")
    }

    private fun selectedTextFormat(p: Player): Format? {
        for (g in p.currentTracks.groups) {
            if (g.type != C.TRACK_TYPE_TEXT || !g.isSelected) continue
            for (i in 0 until g.length) {
                if (g.isTrackSelected(i)) return g.getTrackFormat(i)
            }
        }
        return null
    }

    // ------------------------------------------------------------ 失败处理

    private fun onPlaybackFailure(error: PlaybackException) {
        Log.w(TAG, "onPlaybackFailure ${error.errorCodeName}: ${error.message}", error)
        // 退出中 / 正在拆播放器：这时候的错误不是"播不下去"，重试只会把播放拉回来
        if (destroyed) return
        if (error.isTeardownTimeout()) {
            Log.w(TAG, "释放播放器超时，不是播放失败，不降级")
            return
        }
        val kind = FailureClassifier.classify(error)
        val httpCode = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        when {
            httpCode == 403 -> {
                Diagnostics.record("http 403", FailureKind.SOURCE, sourceIndex, softLevel)
                showError("这台电视没有播放权限\n设备 ID：${App.session.deviceId}")
                return
            }
            httpCode == 404 -> {
                Diagnostics.record("http 404", FailureKind.SOURCE, sourceIndex, softLevel)
                showError("服务器上找不到这个视频")
                return
            }
            httpCode != null && httpCode in 500..599 -> {
                if (sources.size > 1) {
                    escalate("服务器出错，换个片源", FailureKind.NETWORK)
                } else {
                    Diagnostics.record("http $httpCode", FailureKind.NETWORK, sourceIndex, softLevel)
                    showError("服务器忙，稍后再试")
                }
                return
            }
        }
        escalate(error.errorCodeName, kind)
    }

    /**
     * 是不是"拆播放器"时的超时，而不是播放本身出错。
     *
     * Media3 在 release() / detach surface 等不到播放线程退出时，不往外抛异常，
     * 而是用 `ExoPlaybackException.createForUnexpected(ExoTimeoutException, ...)`
     * 给每个监听器发一条 onPlayerError。日志里看着像"未捕获异常"，
     * 其实是回调 —— 但当成播放失败就会触发降级重启，退出播放器时能把播放又拉起来。
     */
    private fun PlaybackException.isTeardownTimeout(): Boolean {
        val cause = cause as? ExoTimeoutException ?: return false
        return cause.timeoutOperation == ExoTimeoutException.TIMEOUT_OPERATION_RELEASE ||
            cause.timeoutOperation == ExoTimeoutException.TIMEOUT_OPERATION_DETACH_SURFACE
    }

    /**
     * 有界降级：按 PlaybackPolicy 生成的序列逐步推进，绝不无限重试。
     *
     * 归因结果会参与决策：容器解不开、音频输出拿不下、片源本身坏了这几类，
     * 换软解也没用 —— 直接把"软解重试"跳过去，少让用户等一整个失败周期。
     */
    private fun escalate(reason: String, kind: FailureKind = FailureKind.UNKNOWN) {
        Diagnostics.record(reason, kind, sourceIndex, softLevel)

        val skipSoft = PlaybackPolicy.shouldSkipSoftDecode(kind)
        var nextIndex = attemptIndex + 1
        if (skipSoft) {
            while (nextIndex < attempts.size && attempts[nextIndex].softLevel > 0) nextIndex++
        }
        if (nextIndex >= attempts.size) {
            showError(FailureClassifier.userMessage(kind))
            return
        }
        attemptIndex = nextIndex
        val next = attempts[attemptIndex]
        // ★ 这里是从播放器回调里进来的，不能在回调里直接 release 播放器
        ui.post {
            if (destroyed) return@post
            sourceIndex = next.sourceIndex
            softLevel = next.softLevel
            startSource()
        }
    }

    // ------------------------------------------------------------ 看门狗

    /**
     * 看门狗。
     *
     * 第一轮（30s 没出画）：换软解试一次 —— 这是唯一一次"重建播放器"的机会。
     * 之后只更新提示文字，不反复重建：慢网真的在缓冲时，重建只会从头再来。
     * 但必须有终点：连续 [MAX_WATCHDOG_ROUNDS] 轮还没出画就明确失败，
     * 不能让转圈圈永远转下去（方案里的"必然终止"）。
     */
    private val watchdog = Runnable {
        // 判"这一个播放器"出没出画，不能拿 firstFrameSeen（那是整个 Activity 的）
        if (renderedThisSource || destroyed) return@Runnable
        watchdogRounds++
        when {
            watchdogRounds == 1 && softLevel == 0 ->
                escalate("watchdog: no first frame", FailureKind.UNKNOWN)

            watchdogRounds >= MAX_WATCHDOG_ROUNDS -> {
                Diagnostics.record(
                    "watchdog: give up after ${watchdogRounds * WATCHDOG_MS / 1000}s",
                    FailureKind.UNKNOWN,
                    sourceIndex,
                    softLevel,
                )
                showError(FailureClassifier.userMessage(FailureKind.UNKNOWN))
            }

            else ->
                // 还在等，别让转圈圈停下 —— 停下了就变成"黑屏卡死"的样子
                updateLoadingText("网络有点慢，正在继续加载…")
        }
    }

    private fun startWatchdog() {
        ui.removeCallbacks(watchdog)
        watchdogRounds = 0
        ui.postDelayed(watchdog, WATCHDOG_MS)
    }

    private fun cancelWatchdog() {
        ui.removeCallbacks(watchdog)
    }

    // ------------------------------------------------------------ 进度回报

    private fun currentSource(): MediaSource? = sources.getOrNull(sourceIndex)

    private fun reportStart() {
        val src = currentSource() ?: return
        val pos = (player?.currentPosition ?: resumeMs).msToTicks()
        App.bgScope.launch {
            runCatching { App.repo.server.reportStart(itemId, src.id, playSessionId, pos) }
        }
    }

    private fun reportProgress(paused: Boolean) {
        val src = currentSource() ?: return
        val p = player ?: return
        val pos = p.currentPosition.coerceAtLeast(0L).msToTicks()
        App.bgScope.launch {
            runCatching { App.repo.server.reportProgress(itemId, src.id, playSessionId, pos, paused) }
        }
    }

    private fun reportStopped() {
        // currentPosition 在引擎已经挂掉时是 0，这时要用 ticker 记下的位置，
        // 否则上报 0 等于把进度清零
        val pos = player?.currentPosition?.takeIf { it > 0 } ?: resumeMs
        // 先把进度写进首页缓存：返回时那张卡的进度条直接是新的，不用重新拉列表
        App.repo.applyLocalProgress(itemId, pos.msToTicks())

        val src = currentSource() ?: return
        App.bgScope.launch {
            runCatching { App.repo.server.reportStopped(itemId, src.id, playSessionId, pos.msToTicks()) }
        }
    }

    private val progressTicker = object : Runnable {
        override fun run() {
            if (destroyed) return
            val p = player ?: return
            if (p.isPlaying) reportProgress(paused = false)
            ui.postDelayed(this, PROGRESS_INTERVAL_MS)
        }
    }

    private fun startProgressTicker() {
        ui.removeCallbacks(progressTicker)
        ui.postDelayed(progressTicker, PROGRESS_INTERVAL_MS)
    }

    // ------------------------------------------------------------ 控制条

    private val uiTicker = object : Runnable {
        override fun run() {
            if (destroyed) return
            val p = player ?: return
            // 位置必须一直记着。播放线程卡死或被释放时 currentPosition 会返回 0，
            // 那时候再去问就晚了 —— 换源重启会退回**片头**（实测丢过 11 分钟进度）。
            rememberPosition(p)
            // 控制条收起来时不用刷。一场两小时的片子，这里每秒两次
            // String.format + SeekBar 重绘，纯属白烧 CPU
            if (!controlsVisible) {
                ui.postDelayed(this, UI_TICK_MS)
                return
            }
            val dur = p.duration
            if (dur > 0) tvDuration.text = formatDuration(dur)

            // 精调时进度条归用户；但"控制条刚弹出来、还没按过左右键"的话，
            // 指示器要跟着播放往前走，否则会僵在打开那一刻的位置上，看着像卡住了
            if (!scrubActive || !scrubMoved) {
                val pos = livePositionMs(p)
                tvPosition.text = formatDuration(pos)
                if (dur > 0) {
                    slideAnim?.cancel()
                    seekBar.progress = progressFor(pos)
                }
                if (scrubActive) scrubTargetMs = pos
            }
            updatePlayButton()
            ui.postDelayed(this, UI_TICK_MS)
        }
    }

    /**
     * 记住最后一个可信位置。
     *
     * 只在 READY 时采信：卡缓冲时位置是冻住的，播放线程出问题时是 0，
     * 这两种情况都不该覆盖掉上一个好位置。用户往回拖时位置会跟着变小，
     * 所以这里不做"只增不减"。
     */
    private fun rememberPosition(p: Player) {
        if (p.playbackState != Player.STATE_READY) return
        val pos = p.currentPosition
        if (pos > 0) resumeMs = pos
    }

    private fun startUiTicker() {
        ui.removeCallbacks(uiTicker)
        ui.post(uiTicker)
    }

    private fun updatePlayButton() {
        val p = player ?: return
        btnPlay.text = if (p.isPlaying) "暂停" else "播放"
    }

    private val autoHide = Runnable {
        if (!controlsVisible) return@Runnable
        scrubActive = false
        hideControls()
    }

    private fun showControls() {
        controlsVisible = true
        controls.show()
        resetAutoHide()
        // 刚弹出来先刷一帧，别等下一个 500ms 周期（那半秒里显示的还是旧时间）
        ui.removeCallbacks(uiTicker)
        ui.post(uiTicker)
        // 焦点直接落在进度条上 —— 弹出控制条就是为了"跳一段"，
        // 此时 OK 的含义是"确认跳转"，不是暂停。没有控制条时 OK 才是暂停。
        val focused = if ((player?.duration ?: 0L) > 0L) seekBar.requestFocus() else false
        if (!focused) btnPlay.requestFocus()
    }

    private fun hideControls() {
        controlsVisible = false
        scrubActive = false
        scrubMoved = false
        tvScrubHint.hide()
        tvPosition.setTextColor(getColor(R.color.text_primary))
        controls.hide()
    }

    private fun resetAutoHide() {
        ui.removeCallbacks(autoHide)
        ui.postDelayed(autoHide, AUTO_HIDE_MS)
    }

    // ------------------------------------------------------------ 进度精调

    /**
     * 进入精调：把指示器放到当前位置，之后 ← → 只改这个值，不发任何网络请求。
     * 一次长按 = 松手后一次 seekTo，205ms 的 RTT 完全不是问题。
     */
    private fun beginScrub() {
        val p = player ?: return
        val now = SystemClock.uptimeMillis()
        // 刚 seek 过、播放器还没跟上时，从上次的目标位置接着调，别弹回老位置
        scrubTargetMs = if (lastSeekTargetMs >= 0 && now - lastSeekIssuedAt < 2_000L) {
            lastSeekTargetMs
        } else {
            p.currentPosition.coerceAtLeast(0L)
        }
        scrubActive = true
        scrubMoved = false
        scrubDir = 0
        scrubHoldStart = 0L
        updateScrubUi()
    }

    private fun moveScrub(dir: Int, repeat: Boolean) {
        val p = player ?: return
        val now = SystemClock.uptimeMillis()

        // 第一次按键：以"此刻"的播放位置为基准。
        // 打开控制条时记下的位置到现在已经过时了，拿它当基准会莫名往回跳。
        if (!scrubMoved) {
            scrubMoved = true
            scrubTargetMs = livePositionMs(p)
            scrubDir = 0
            scrubHoldStart = 0L
        }

        // 只有"一直按住不放"（系统自动重复）才升档。
        // 老人连点 6 下应该走 60 秒，不能因为点得快就当成按住不放、一下跳到 457 秒。
        if (dir != scrubDir || !repeat) {
            scrubDir = dir
            scrubHoldStart = now
        }
        val held = if (scrubHoldStart == 0L) 0L else now - scrubHoldStart
        val step = when {
            held >= SCRUB_TIER_4_MS -> SCRUB_STEP_4
            held >= SCRUB_TIER_3_MS -> SCRUB_STEP_3
            held >= SCRUB_TIER_2_MS -> SCRUB_STEP_2
            else -> SCRUB_STEP_1
        }

        val dur = p.duration
        var target = scrubTargetMs + dir * step
        if (target < 0L) target = 0L
        if (dur > 0L && target > dur) target = dur
        scrubTargetMs = target
        updateScrubUi()
    }

    private fun updateScrubUi() {
        val p = player ?: return
        val dur = p.duration

        tvPosition.text = formatDuration(scrubTargetMs)
        tvPosition.setTextColor(getColor(R.color.accent))

        // 圆圈平滑滑过去 —— 大跨度跳转时不能"瞬移"，得让老人看见它是走过去的
        if (dur > 0L) slideProgressTo(progressFor(scrubTargetMs))

        val delta = scrubDelta()
        tvScrubHint.text = if (!scrubMoved || kotlin.math.abs(delta) < 1_000L) {
            // 不要用 ◀ ▶ ← → 这类符号：电视的默认字体里没有，会渲染成两个豆腐块
            "按左右键调整位置　　返回关闭"
        } else {
            val sign = if (delta > 0) "+" else "-"
            "$sign${formatDuration(kotlin.math.abs(delta))}　OK 跳转　返回取消"
        }
        tvScrubHint.show()
    }

    /**
     * 指示器相对"当前该算作的位置"偏了多少。
     * 用 livePositionMs 而不是 currentPosition —— 刚 seek 完播放器还没跟上，
     * 直接读 currentPosition 会把差值算错，按 OK 时会莫名其妙地"不跳"。
     */
    private fun scrubDelta(): Long {
        val p = player ?: return 0L
        return scrubTargetMs - livePositionMs(p)
    }

    /** OK：真正发一次 seekTo */
    private fun commitScrub() {
        val p = player ?: return
        val target = scrubTargetMs
        scrubActive = false

        p.seekTo(target)
        lastSeekTargetMs = target
        lastSeekIssuedAt = SystemClock.uptimeMillis()

        hideControls()
        showHint("已跳到 ${formatDuration(target)}")
    }

    /** 返回：放弃这次调整，指示器回到实际播放位置 */
    private fun cancelScrub() {
        scrubActive = false
        tvScrubHint.hide()
        restoreLivePosition()
        showHint("已取消")
    }

    private fun restoreLivePosition() {
        tvPosition.setTextColor(getColor(R.color.text_primary))
        val p = player ?: return
        val pos = livePositionMs(p)
        tvPosition.text = formatDuration(pos)
        val dur = p.duration
        if (dur > 0L) {
            slideAnim?.cancel()
            seekBar.progress = progressFor(pos)
        }
    }

    // ------------------------------------------------------------ 进度条的视觉反馈

    /**
     * 播放位置对应的刻度。
     * 用 Double 算再取整 —— 用 Long 除法的话 2 小时的片子会按 7 秒一档跳。
     */
    private fun progressFor(posMs: Long): Int {
        val dur = player?.duration ?: 0L
        if (dur <= 0L) return 0
        return ((posMs.toDouble() / dur) * SEEK_MAX).toInt().coerceIn(0, SEEK_MAX)
    }

    /**
     * seekTo 之后播放器要几百毫秒才真的跳过去，这段时间按目标位置显示。
     * 不这么做的话，按完 OK 进度条会先弹回老位置、再"嗖"地跳回来。
     */
    private fun livePositionMs(p: Player): Long {
        val now = SystemClock.uptimeMillis()
        if (lastSeekTargetMs >= 0L && now - lastSeekIssuedAt < SEEK_SETTLE_MS) return lastSeekTargetMs
        return p.currentPosition.coerceAtLeast(0L)
    }

    /**
     * 圆圈滑到新位置。
     *
     * 时长按位移算 —— 挪 10 秒和挪半小时的观感必须不一样：
     * 小步要跟手，大跳要让人看清"它是滑过去的"，固定时长会让大跨度变成瞬移。
     * 连按时每次都从当前动画值接着走，所以按住不放看到的是一条连续滑动。
     */
    private fun slideProgressTo(target: Int) {
        val clamped = target.coerceIn(0, SEEK_MAX)
        val from = seekBar.progress
        slideAnim?.cancel()
        if (from == clamped) return

        val thumbW = seekBar.thumb?.intrinsicWidth ?: 0
        val travel = (seekBar.width - seekBar.paddingLeft - seekBar.paddingRight - thumbW)
            .coerceAtLeast(1)
        val distPx = kotlin.math.abs(clamped - from).toFloat() / SEEK_MAX * travel
        val durationMs = (SLIDE_MIN_MS + distPx * SLIDE_MS_PER_PX).toLong()
            .coerceIn(SLIDE_MIN_MS, SLIDE_MAX_MS)

        slideAnim = ValueAnimator.ofInt(from, clamped).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator(1.4f)
            addUpdateListener { seekBar.progress = it.animatedValue as Int }
            start()
        }
    }

    // ------------------------------------------------------------ 转圈圈

    /**
     * 加载面板：只要还没出画面就一直转。
     *
     * 为什么不能只靠 tvHint：那是一次性提示，900ms 就没了，剩下的时间里屏幕是纯黑的，
     * 老人会以为电视坏了、或者以为按错了，开始乱按遥控器。
     *
     * delayMs 用来压掉"小缓冲"的闪烁：一次 10 秒快进也会短暂 BUFFERING，
     * 几百毫秒的转圈闪一下反而更晃眼，所以延迟一小会儿再显示，好了就撤掉。
     */
    private fun showLoading(text: String, delayMs: Long = 0L) {
        tvLoading.text = text
        ui.removeCallbacks(loadingDelay)
        if (loadingVisible) return
        if (delayMs <= 0L) {
            applyLoading()
        } else {
            ui.postDelayed(loadingDelay, delayMs)
        }
    }

    private val loadingDelay = Runnable { applyLoading() }

    private fun applyLoading() {
        if (destroyed || loadingVisible) return
        loadingVisible = true
        loadingPanel.show()
    }

    /** 换文案但不改变"转不转"的状态，用在看门狗那种"还在等，没死"的场合 */
    private fun updateLoadingText(text: String) {
        if (loadingVisible) tvLoading.text = text
    }

    private fun hideLoading() {
        ui.removeCallbacks(loadingDelay)
        if (!loadingVisible) return
        loadingVisible = false
        loadingPanel.hide()
    }

    private fun showHint(text: String) {
        // 转圈圈的时候不弹一次性提示：两个都在屏幕正中，会叠在一起糊成一团
        if (loadingVisible) return
        tvHint.text = text
        tvHint.show()
        ui.removeCallbacks(hideHintRunnable)
        ui.postDelayed(hideHintRunnable, HINT_MS)
    }

    private val hideHintRunnable = Runnable { tvHint.hide() }

    private fun hideHint() {
        ui.removeCallbacks(hideHintRunnable)
        tvHint.hide()
    }

    private fun showError(msg: String) {
        hideHint()
        hideLoading()
        hideControls()
        runCatching { player?.pause() }
        tvError.text = msg
        tvError.show()
        cancelWatchdog()
    }

    // ------------------------------------------------------------ 交互

    private fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) {
            p.pause()
            reportProgress(paused = true)
        } else {
            p.play()
        }
        updatePlayButton()
        if (controlsVisible) resetAutoHide()
    }

    private fun seekBy(deltaMs: Long) {
        val p = player ?: return
        val now = System.currentTimeMillis()
        if (now - lastSeekAt < SEEK_THROTTLE_MS) return
        lastSeekAt = now

        val dur = p.duration
        val target = (p.currentPosition + deltaMs).coerceAtLeast(0L)
        val clamped = if (dur > 0) target.coerceAtMost(dur) else target
        p.seekTo(clamped)
        lastSeekTargetMs = clamped
        lastSeekIssuedAt = SystemClock.uptimeMillis()
        tvPosition.text = formatDuration(clamped)
        showHint(if (deltaMs < 0) "后退 10 秒" else "快进 10 秒")
    }

    /**
     * 按键分工：
     *
     *   控制条隐藏            OK     = 暂停 / 继续（最常用，不该被别的事占掉）
     *                        ↓ / ↑  = 弹出控制条
     *                        ← →    = 立即跳 10 秒（一次请求，掐得准）
     *
     *   控制条显示 + 进度条聚焦  ← →  = 只移动指示器，不发请求
     *                        OK     = 确认跳转
     *                        返回   = 取消这次调整，指示器弹回原位
     *                        ↓      = 切到暂停按钮
     *
     *   控制条显示 + 按钮聚焦    OK     = 暂停 / 继续
     *                        ↑      = 回到进度条
     *                        返回   = 收起控制条
     *
     * 为什么精调要"先选位置再确认"：长按跳着走在 205ms 的远程流上会积压一堆
     * Range 请求，画面和声音对不上。拆成两步后，一次长按只发一次 seekTo。
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (tvError.visibility == View.VISIBLE) {
            // 出错时只留返回键
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_DOWN) finish()
                return true
            }
            return true
        }

        val down = event.action == KeyEvent.ACTION_DOWN

        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            -> {
                if (!down) return true
                if (!controlsVisible) {
                    // 播放中按 OK = 暂停，再按 = 继续
                    togglePlay()
                    return true
                }
                if (scrubActive) {
                    // 没按过左右键 = 只是"弹出来看一眼"，OK 就是关掉它，不跳
                    if (!scrubMoved) {
                        hideControls()
                        return true
                    }
                    commitScrub()
                    return true
                }
                togglePlay()
                resetAutoHide()
                return true
            }

            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (!down) return true
                return onHorizontal(-1, event.repeatCount > 0)
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!down) return true
                return onHorizontal(1, event.repeatCount > 0)
            }

            KeyEvent.KEYCODE_DPAD_UP -> {
                if (!down) return true
                if (!controlsVisible) {
                    showControls()
                    return true
                }
                if ((player?.duration ?: 0L) > 0L) seekBar.requestFocus()
                resetAutoHide()
                return true
            }

            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!down) return true
                if (!controlsVisible) {
                    showControls()
                    return true
                }
                btnPlay.requestFocus()
                resetAutoHide()
                return true
            }

            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK,
            -> {
                if (down) togglePlay()
                return true
            }

            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (down) seekBy(SEEK_STEP_MS)
                return true
            }

            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (down) seekBy(-SEEK_STEP_MS)
                return true
            }

            KeyEvent.KEYCODE_BACK -> {
                if (!down) return true
                // 返回键的三层：取消调整 → 收起控制条 → 退出播放
                if (scrubActive) {
                    // 没动过指示器，那就只是关掉控制条
                    if (!scrubMoved) {
                        hideControls()
                        return true
                    }
                    cancelScrub()
                    return true
                }
                if (controlsVisible) {
                    hideControls()
                    return true
                }
                finish()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun onHorizontal(dir: Int, repeat: Boolean): Boolean {
        if (!controlsVisible) {
            seekBy(dir * SEEK_STEP_MS)
            return true
        }
        if (!scrubActive) {
            // 焦点在按钮上时按 ← →，直接回到进度条继续调
            seekBar.requestFocus()
            if (!scrubActive) beginScrub()
        }
        moveScrub(dir, repeat)
        resetAutoHide()
        return true
    }

    private fun finishPlayed() {
        hideLoading()
        reportStopped()
        toast("看完了")
        finish()
    }

    private fun friendly(e: Throwable): String = when {
        e is EmbyException && e.isDeviceRejected -> "这台电视没有播放权限\n设备 ID：${App.session.deviceId}"
        e is EmbyException -> e.message
        e is java.net.SocketTimeoutException -> "连不上服务器，检查一下网络"
        e is java.net.UnknownHostException -> "找不到服务器，检查一下网络"
        else -> "打开失败：${e.message ?: e.javaClass.simpleName}"
    }
}
