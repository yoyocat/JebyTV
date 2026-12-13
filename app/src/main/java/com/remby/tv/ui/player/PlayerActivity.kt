package com.remby.tv.ui.player

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaItem.SubtitleConfiguration
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoTimeoutException
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.remby.tv.App
import com.remby.tv.BuildConfig
import com.remby.tv.R
import com.remby.tv.api.EmbyException
import com.remby.tv.api.Net
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.MediaStream
import com.remby.tv.api.model.audioStream
import com.remby.tv.api.model.videoStream
import com.remby.tv.api.server.ServerProfile
import com.remby.tv.data.LangPrefs
import com.remby.tv.data.SourcePicker
import com.remby.tv.data.SubtitlePolicy
import com.remby.tv.player.BufferPlan
import com.remby.tv.player.Diagnostics
import com.remby.tv.player.EpisodeQueue
import com.remby.tv.player.FailureClassifier
import com.remby.tv.player.FailureKind
import com.remby.tv.player.OutroSkip
import com.remby.tv.player.PlaybackAttempt
import com.remby.tv.player.PlaybackPolicy
import com.remby.tv.player.engine.Media3Config
import com.remby.tv.player.engine.Media3Engine
import com.remby.tv.player.engine.PlaybackEngine
import com.remby.tv.settings.SkipOutro
import com.remby.tv.settings.SubtitleStyle
import com.remby.tv.subs.SubtitleFetcher
import com.remby.tv.subs.SubtitleText
import com.remby.tv.sync.CueRenderer
import com.remby.tv.sync.OffsetEstimator
import com.remby.tv.sync.SpeechEnvelope
import com.remby.tv.sync.SubtitleCues
import com.remby.tv.sync.SyncCurve
import com.remby.tv.sync.SyncGate
import com.remby.tv.sync.SyncProbe
import com.remby.tv.sync.TimedCue
import com.remby.tv.ui.common.EpisodeAdapter
import com.remby.tv.ui.common.doOnceAfterLayout
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.toast
import com.remby.tv.ui.common.tvFocusScale
import com.remby.tv.util.episodeTitle
import com.remby.tv.util.formatDuration
import com.remby.tv.util.msToTicks
import com.remby.tv.util.resumePositionMs
import java.io.File
import java.util.concurrent.TimeUnit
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
import okhttp3.Request

class PlayerActivity : Activity() {

    companion object {
        private const val TAG = "JebyTV"
        private const val E_ID = "item_id"
        private const val E_TITLE = "title"
        private const val E_START = "start_ms"
        private const val E_SOURCE = "media_source_id"
        private const val E_AUDIO = "audio_ordinal"
        private const val E_SUB = "subtitle_ordinal"
        private const val E_SERIES = "series_id"
        private const val E_SERIES_TITLE = "series_title"
        private const val E_META = "meta"
        private const val E_OUTRO = "outro_ms"

        const val TRACK_AUTO = -1

        const val SUB_OFF = -2

        private const val AUTO_HIDE_MS = 5_000L

        private const val SEEK_REPORT_DELAY_MS = 1_200L

        private const val LINK_SAMPLE_DELAY_MS = 10_000L
        private const val UI_TICK_MS = 500L

        private const val RELEASE_WARN_MS = 350L

        private const val REBUFFER_PANEL_MS = 400L
        private const val SEEK_PANEL_MS = 1_000L
        private const val SEEK_LOAD_TIMEOUT_MS = 8_000L

        private const val HOLD_DELAY_MS = 450L
        private const val HOLD_TICK_MS = 150L
        private const val TAP_SETTLE_MS = 300L
        private const val PANEL_LINGER_MS = 1_200L

        private const val TAP_STEP_1 = 10_000L
        private const val TAP_STEP_2 = 10_000L
        private const val TAP_STEP_3 = 20_000L
        private const val TAP_STEP_4 = 30_000L
        private const val TAP_STEP_5 = 40_000L
        private const val TAP_STEP_6 = 60_000L
        private const val TAP_STEP_7 = 80_000L
        private const val TAP_STEP_8 = 90_000L

        private const val HOLD_STEP_1 = 10_000L
        private const val HOLD_STEP_2 = 30_000L
        private const val HOLD_STEP_3 = 60_000L
        private const val HOLD_STEP_4 = 90_000L
        private const val HOLD_TIER_2_MS = 1_200L
        private const val HOLD_TIER_3_MS = 2_500L
        private const val HOLD_TIER_4_MS = 4_000L

        private const val OUTRO_END_GAP_MS = 500L
        private const val WATCHDOG_MS = 30_000L

        private const val MAX_WATCHDOG_ROUNDS = 3

        private const val MAX_NETWORK_RETRIES = 1

        private const val SEEK_MAX = 100_000

        private const val SLIDE_MIN_MS = 90L
        private const val SLIDE_MAX_MS = 320L
        private const val SLIDE_MS_PER_PX = 1.5f

        private const val SEEK_SETTLE_MS = 1_500L

        private const val SUBTITLE_ID_PREFIX = "sub:"
        private const val NET_SUBTITLE_ID = "sub:net"
        private const val SYNC_TICK_MS = 100L
        private const val SYNC_WINDOW_MS = 60_000L
        private const val FIRST_PROBE_MS = 30_000L
        private const val PROBE_RETRY_MS = 5_000L
        private const val SUBTITLE_FETCH_TIMEOUT_MS = 4_000L
        private const val MAX_SUBTITLE_BYTES = 2L * 1024 * 1024
        private const val SUBTITLE_SNIFF_BYTES = 16 * 1024

        fun intentFor(
            context: Context,
            itemId: String,
            title: String,
            startMs: Long,
            mediaSourceId: String? = null,
            audioOrdinal: Int = TRACK_AUTO,
            subtitleOrdinal: Int = TRACK_AUTO,
            seriesId: String? = null,
            seriesTitle: String? = null,
            meta: String? = null,
            outroMs: Long = 0L,
        ): Intent =
            Intent(context, PlayerActivity::class.java).apply {
                putExtra(E_ID, itemId)
                putExtra(E_TITLE, title)
                putExtra(E_START, startMs)
                putExtra(E_SOURCE, mediaSourceId)
                putExtra(E_AUDIO, audioOrdinal)
                putExtra(E_SUB, subtitleOrdinal)
                putExtra(E_SERIES, seriesId)
                putExtra(E_SERIES_TITLE, seriesTitle)
                putExtra(E_META, meta)
                putExtra(E_OUTRO, outroMs)
            }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var playerView: PlayerView
    private lateinit var syncSubtitleView: SubtitleView
    private lateinit var header: View
    private lateinit var tvHeaderTitle: TextView
    private lateinit var tvHeaderSub: TextView
    private lateinit var btnAutoPlay: TextView
    private lateinit var btnSkipOutro: TextView
    private lateinit var btnRestart: TextView
    private lateinit var controls: View
    private lateinit var tvTrackInfo: TextView
    private lateinit var tvPosition: TextView
    private lateinit var tvDuration: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var tvScrubHint: TextView
    private lateinit var rvEpisodes: RecyclerView
    private lateinit var episodeAdapter: EpisodeAdapter
    private lateinit var tvError: TextView
    private lateinit var loadingPanel: View
    private lateinit var tvLoading: TextView

    private lateinit var holdPanel: View
    private lateinit var tvHoldTitle: TextView
    private lateinit var tvHoldPosition: TextView
    private lateinit var tvHoldDuration: TextView
    private lateinit var tvHoldHint: TextView
    private lateinit var holdBar: ProgressBar

    private var loadingVisible = false

    private var slideAnim: ValueAnimator? = null

    private var engine: PlaybackEngine? = null
    private val player: Player? get() = engine?.player

    private var syncEnvelope: SpeechEnvelope? = null
    private var syncProbe: SyncProbe? = null
    private var syncCues: List<TimedCue> = emptyList()
    private var syncRenderer: CueRenderer? = null
    private var syncActive = false
    private var syncMeasuring = false
    private var nextProbeAt = 0L
    private var probeInFlight = false
    private val syncCurve = SyncCurve()
    private val syncGate = SyncGate()

    private var itemId: String = ""
    private var title: String = ""
    private var startMs: Long = 0L

    private var wantSourceId: String? = null

    private var seriesId: String = ""
    private var seriesTitle: String = ""
    private var meta: String = ""
    private var outroMetaMs: Long = 0L

    private var episodes: List<BaseItem> = emptyList()
    private var outroSkipped = false

    private var wantAudio: Int = TRACK_AUTO
    private var wantSub: Int = TRACK_AUTO

    private var sources: List<MediaSource> = emptyList()
    private var sourceIndex = 0
    private var softLevel = 0
    private var attempts: List<PlaybackAttempt> = emptyList()
    private var attemptIndex = 0
    private var playSessionId: String? = null

    private var resumeMs: Long = 0L
    private var startedReported = false

    private var firstFrameSeen = false

    private var rebufferSeen = false

    private var seekPending = false

    private var renderedThisSource = false

    private var watchdogRounds = 0

    private var networkRetries = 0

    private var prepareJob: Job? = null

    private var linkJob: Job? = null

    private var trackInfoApplied = false
    private var controlsVisible = false
    private var destroyed = false

    private var scrubActive = false

    private var scrubMoved = false

    private var scrubTargetMs = 0L
    private var lastSeekTargetMs = -1L
    private var lastSeekIssuedAt = 0L

    private var holdDir = 0
    private var holdStartAt = 0L
    private var holdTargetMs = -1L
    private var tapCount = 0
    private var tapDir = 0
    private var tapAt = 0L

    private var lastReportPaused: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)

        playerView = findViewById(R.id.playerView)
        syncSubtitleView = findViewById(R.id.syncSubtitle)
        header = findViewById(R.id.header)
        tvHeaderTitle = findViewById(R.id.tvHeaderTitle)
        tvHeaderSub = findViewById(R.id.tvHeaderSub)
        btnAutoPlay = findViewById(R.id.btnAutoPlay)
        btnSkipOutro = findViewById(R.id.btnSkipOutro)
        btnRestart = findViewById(R.id.btnRestart)
        controls = findViewById(R.id.controls)
        tvTrackInfo = findViewById(R.id.tvTrackInfo)
        tvPosition = findViewById(R.id.tvPosition)
        tvDuration = findViewById(R.id.tvDuration)
        seekBar = findViewById(R.id.seekBar)
        tvScrubHint = findViewById(R.id.tvScrubHint)
        rvEpisodes = findViewById(R.id.rvEpisodes)
        tvError = findViewById(R.id.tvError)
        loadingPanel = findViewById(R.id.loadingPanel)
        tvLoading = findViewById(R.id.tvLoading)

        holdPanel = findViewById(R.id.holdPanel)
        tvHoldTitle = findViewById(R.id.tvHoldTitle)
        tvHoldPosition = findViewById(R.id.tvHoldPosition)
        tvHoldDuration = findViewById(R.id.tvHoldDuration)
        tvHoldHint = findViewById(R.id.tvHoldHint)
        holdBar = findViewById(R.id.holdBar)

        applySubtitleStyle()

        seekBar.max = SEEK_MAX

        readIntent(intent)

        if (itemId.isEmpty()) {
            showError(getString(R.string.player_param_error))
            return
        }

        bindHeader()
        tvDuration.text = "00:00"

        episodeAdapter = EpisodeAdapter(
            onClick = { ep -> switchEpisode(ep) },
            onFocus = { resetAutoHide() },
        )
        rvEpisodes.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvEpisodes.adapter = episodeAdapter
        rvEpisodes.itemAnimator = null

        seekBar.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                beginScrub()
            } else {
                scrubActive = false
                tvScrubHint.hide()
                restoreLivePosition()
            }
        }

        btnRestart.tvFocusScale(1.04f) { if (it) resetAutoHide() }
        btnRestart.setOnClickListener { restartFromStart() }

        btnAutoPlay.tvFocusScale(1.04f) { if (it) resetAutoHide() }
        btnAutoPlay.setOnClickListener { toggleAutoPlay() }
        btnSkipOutro.tvFocusScale(1.04f) { if (it) resetAutoHide() }
        btnSkipOutro.setOnClickListener { cycleSkipOutro() }
        refreshHeaderChips()

        prepare()
        loadEpisodes()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        releasePlayer()
        readIntent(intent)
        startedReported = false
        firstFrameSeen = false
        renderedThisSource = false
        attempts = emptyList()
        attemptIndex = 0
        networkRetries = 0
        sourceIndex = 0
        softLevel = 0
        scrubActive = false
        trackInfoApplied = false
        episodes = emptyList()
        bindHeader()
        tvError.hide()
        hideLoading()
        prepare()
        loadEpisodes()
    }

    private fun readIntent(intent: Intent?) {
        itemId = intent?.getStringExtra(E_ID).orEmpty()
        title = intent?.getStringExtra(E_TITLE).orEmpty()
        startMs = intent?.getLongExtra(E_START, 0L) ?: 0L
        resumeMs = startMs
        wantSourceId = intent?.getStringExtra(E_SOURCE)
        wantAudio = intent?.getIntExtra(E_AUDIO, TRACK_AUTO) ?: TRACK_AUTO
        wantSub = intent?.getIntExtra(E_SUB, TRACK_AUTO) ?: TRACK_AUTO
        seriesId = intent?.getStringExtra(E_SERIES).orEmpty()
        seriesTitle = intent?.getStringExtra(E_SERIES_TITLE).orEmpty()
        meta = intent?.getStringExtra(E_META).orEmpty()
        outroMetaMs = intent?.getLongExtra(E_OUTRO, 0L) ?: 0L
        outroSkipped = false
    }

    private fun bindHeader() {
        val isSeries = seriesTitle.isNotEmpty()
        tvHeaderTitle.text = if (isSeries) seriesTitle else title
        val sub = if (isSeries) title else meta
        if (sub.isEmpty()) {
            tvHeaderSub.hide()
        } else {
            tvHeaderSub.text = sub
            tvHeaderSub.show()
        }
    }

    override fun onPause() {
        super.onPause()
        val p = player ?: return
        if (p.playbackState == Player.STATE_IDLE) return
        App.repo.rememberPosition(
            itemId = itemId,
            positionTicks = p.currentPosition.coerceAtLeast(0L).msToTicks(),
            durationTicks = p.duration.coerceAtLeast(0L).msToTicks(),
        )
    }

    override fun onStop() {
        super.onStop()
        cancelWatchdog()
        stopHold()
        ui.removeCallbacks(uiTicker)
        ui.removeCallbacks(seekReporter)

        val p = player ?: return
        if (p.isPlaying) p.pause()
        reportProgress(paused = true)
    }

    override fun onStart() {
        super.onStart()
        if (destroyed || player == null) return
        startUiTicker()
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

    private fun prepare() {
        prepareJob?.cancel()
        showLoading(getString(R.string.player_opening))
        prepareJob = scope.launch {
            try {
                val uid = App.session.userId
                if (uid.isNullOrEmpty()) {
                    showError(getString(R.string.login_expired))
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
                    showError(getString(R.string.player_fail_unknown))
                    return@launch
                }
                sources = list
                sourceIndex = wantSourceId
                    ?.let { id -> list.indexOfFirst { it.id == id } }
                    ?.takeIf { it >= 0 }
                    ?: bestSourceIndex(list)
                softLevel = 0
                attempts = PlaybackPolicy.plan(list.size, sourceIndex)
                attemptIndex = 0
                networkRetries = 0
                logBandwidth()
                startSource()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showError(friendly(e))
            }
        }
    }

    private fun bestSourceIndex(list: List<MediaSource>): Int {
        val best = SourcePicker.pick(
            sources = list,
            runtimeTicks = list.firstOrNull()?.runTimeTicks ?: 0L,
            linkMbps = App.linkMbps,
            policy = App.sourcePreset.policy,
            exclude = App.badSources(itemId),
        ) ?: return 0
        return list.indexOf(best).coerceAtLeast(0)
    }

    private fun maxStreamingBitrate(): Int {
        val cap = App.sourcePreset.policy.maxCapMbps
        return if (cap.isFinite()) (cap * 1_000_000.0).toInt() else 20_000_000
    }

    private fun logBandwidth() {
        linkJob?.cancel()
        linkJob = scope.launch {
            delay(LINK_SAMPLE_DELAY_MS)
            val mbps = engine?.bandwidthMbps ?: return@launch
            if (mbps > 0) {
                Log.i(TAG, "download rate ${"%.1f".format(mbps)} Mbps (下界估计，不参与决策)")
            }
        }
    }

    private fun startSource() {
        val src = sources.getOrNull(sourceIndex)
        if (src == null) {
            showError(getString(R.string.player_fail_unknown))
            return
        }
        val url = sourceUrl(src)
        if (url.isEmpty()) {
            escalate(getString(R.string.player_no_url))
            return
        }

        player?.let { if (it.currentPosition > 0) resumeMs = it.currentPosition }
        releasePlayer()
        renderedThisSource = false
        App.markPlaying(itemId, src.id)

        showLoading(if (softLevel > 0) getString(R.string.player_switching_decoder) else getString(R.string.player_opening))
        Log.i(TAG, "startSource idx=$sourceIndex soft=$softLevel ${url.substringBefore('?')}")

        val choice = chooseSubtitle(src)
        val newEngine = buildEngine(src, choice is SubtitleChoice.Local && App.session.subtitleSync)
        engine = newEngine
        playerView.player = newEngine.player
        trackInfoApplied = false

        applyInitialTrackPrefs(newEngine.player)
        val mediaItem = buildMediaItem(src, url)
        when (choice) {
            SubtitleChoice.None -> newEngine.prepare(mediaItem, resumeMs.coerceAtLeast(0L))
            is SubtitleChoice.Server -> scope.launch {
                val config = fetchSubtitle(src, choice.stream)
                if (destroyed || engine !== newEngine) return@launch
                newEngine.prepare(attach(mediaItem, config), resumeMs.coerceAtLeast(0L))
            }
            is SubtitleChoice.Local -> {
                val sync = App.session.subtitleSync
                val ready = if (sync) mediaItem else attach(mediaItem, localSubtitleConfig(choice))
                newEngine.prepare(ready, resumeMs.coerceAtLeast(0L))
                if (sync) startSync(choice)
            }
        }

        startUiTicker()
        startWatchdog()
    }

    private fun chooseSubtitle(src: MediaSource): SubtitleChoice {
        if (wantSub == SUB_OFF) return SubtitleChoice.None
        val subs = SourcePicker.subtitleStreams(src)
        if (wantSub >= 0) {
            return serverChoice(subs.getOrNull(wantSub))
        }
        val mode = App.session.subtitleMode
        if (mode == 2) return SubtitleChoice.None
        val audioLang = SourcePicker.preferredAudioStream(src, App.audioLang)?.language
        if (mode == 0 && !SubtitlePolicy.autoOpens(audioLang, App.subtitleLang)) {
            return SubtitleChoice.None
        }
        subs.firstOrNull { LangPrefs.matchesStream(it, App.subtitleLang) }?.let {
            return serverChoice(it)
        }
        val lang = App.subtitleLang
        if (lang.isEmpty() || lang == LangPrefs.NONE) return SubtitleChoice.None
        if (!App.session.subtitleOnline) return SubtitleChoice.None
        val entry = SubtitleFetcher.hit(itemId, lang) ?: return SubtitleChoice.None
        return SubtitleChoice.Local(entry.file, entry.ext)
    }

    private fun serverChoice(s: MediaStream?): SubtitleChoice {
        if (s == null) return SubtitleChoice.None
        if (!s.isExternal) return SubtitleChoice.None
        if (SourcePicker.subtitleKind(s) == null) return SubtitleChoice.None
        return SubtitleChoice.Server(s)
    }

    private fun localSubtitleConfig(c: SubtitleChoice.Local): SubtitleConfiguration? {
        val kind = SubtitleText.kindOf(c.ext) ?: return null
        if (!c.file.isFile || c.file.length() == 0L) return null
        return SubtitleConfiguration.Builder(Uri.fromFile(c.file))
            .setMimeType(kind.mime)
            .setLanguage(App.subtitleLang)
            .setLabel(getString(R.string.subtitle_source_net))
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .setId(NET_SUBTITLE_ID)
            .build()
    }

    private fun attach(item: MediaItem, config: SubtitleConfiguration?): MediaItem =
        if (config == null) item else item.buildUpon().setSubtitleConfigurations(listOf(config)).build()

    private sealed interface SubtitleChoice {
        object None : SubtitleChoice
        data class Server(val stream: MediaStream) : SubtitleChoice
        data class Local(val file: File, val ext: String) : SubtitleChoice
    }

    private fun startSync(c: SubtitleChoice.Local) {
        scope.launch {
            val cues = withContext(Dispatchers.IO) {
                runCatching { SubtitleCues.parse(c.file.readText(), c.ext) }.getOrDefault(emptyList())
            }
            if (destroyed || cues.isEmpty()) return@launch
            syncCues = cues
            syncRenderer = CueRenderer(cues)
            syncCurve.reset()
            syncGate.reset()
            syncActive = true
            syncMeasuring = true
            probeInFlight = false
            nextProbeAt = SystemClock.uptimeMillis() + FIRST_PROBE_MS
            applySyncStyle()
            syncSubtitleView.visibility = View.VISIBLE
            playerView.subtitleView?.visibility = View.GONE
            ui.removeCallbacks(syncTicker)
            ui.post(syncTicker)
            Log.i(TAG, "sync: cues=${cues.size}")
        }
    }

    private fun stopSync() {
        syncActive = false
        syncMeasuring = false
        syncRenderer = null
        syncCues = emptyList()
        ui.removeCallbacks(syncTicker)
        runCatching {
            syncSubtitleView.visibility = View.GONE
            syncSubtitleView.setCues(emptyList())
            playerView.subtitleView?.visibility = View.VISIBLE
        }
    }

    private fun applySyncStyle() {
        syncSubtitleView.setStyle(SubtitleStyle.caption(App.subtitleFont, App.subtitleColor))
        syncSubtitleView.setApplyEmbeddedStyles(false)
        syncSubtitleView.setApplyEmbeddedFontSizes(false)
        syncSubtitleView.setFractionalTextSize(App.subtitleSize.fraction)
    }

    private fun renderSync(pos: Long) {
        val renderer = syncRenderer ?: return
        val active = renderer.activeAt(pos, syncCurve.offsetAt(pos))
        val cues = if (active.isEmpty()) {
            emptyList()
        } else {
            active.map { Cue.Builder().setText(it.text).build() }
        }
        syncSubtitleView.setCues(cues)
    }

    private fun maybeMeasure(pos: Long) {
        if (!syncMeasuring || probeInFlight) return
        if (SystemClock.uptimeMillis() < nextProbeAt) return
        val envelope = syncEnvelope ?: return
        val cues = syncCues
        if (cues.isEmpty()) return
        val from = (pos - SYNC_WINDOW_MS).coerceAtLeast(0L)
        val window = envelope.window(from, pos)
        if (window == null) {
            nextProbeAt = SystemClock.uptimeMillis() + PROBE_RETRY_MS
            return
        }
        probeInFlight = true
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching { OffsetEstimator.estimate(window, cues) }.getOrNull()
            }
            probeInFlight = false
            if (destroyed || !syncActive) return@launch
            nextProbeAt = SystemClock.uptimeMillis() + syncGate.nextProbeMs()
            if (result != null) {
                Log.i(TAG, "sync: measure off=${result.offsetMs} score=${"%.2f".format(result.score)}")
            }
            when (val action = syncGate.onResult(result)) {
                is SyncGate.Action.Commit -> {
                    syncCurve.commit(pos, action.offsetMs)
                    Log.i(TAG, "sync: commit off=${action.offsetMs}")
                }
                SyncGate.Action.Stop -> {
                    syncMeasuring = false
                    Log.i(TAG, "sync: stop probes=${syncGate.probes}")
                }
                SyncGate.Action.Idle -> Unit
            }
        }
    }

    private val syncTicker = object : Runnable {
        override fun run() {
            if (destroyed || !syncActive) return
            val p = player ?: return
            val pos = p.currentPosition
            renderSync(pos)
            maybeMeasure(pos)
            ui.postDelayed(this, SYNC_TICK_MS)
        }
    }

    private suspend fun fetchSubtitle(src: MediaSource, stream: MediaStream): SubtitleConfiguration? =
        withContext(Dispatchers.IO) {
            runCatching {
                val kind = SourcePicker.subtitleKind(stream) ?: return@runCatching null
                val url = App.repo.server.subtitleUrl(
                    itemId = itemId,
                    mediaSourceId = src.id.ifEmpty { itemId },
                    index = stream.index,
                    format = kind.ext,
                    token = App.session.token,
                )
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", Net.UA)
                    .build()
                val bytes = Net.http.newBuilder()
                    .callTimeout(SUBTITLE_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    .build()
                    .newCall(request)
                    .execute()
                    .use { resp ->
                        val body = resp.body ?: return@use null
                        if (!resp.isSuccessful) return@use null
                        if (body.contentLength() > MAX_SUBTITLE_BYTES) return@use null
                        body.bytes()
                    } ?: return@runCatching null
                if (bytes.isEmpty()) return@runCatching null
                val head = String(bytes, 0, minOf(bytes.size, SUBTITLE_SNIFF_BYTES), Charsets.UTF_8)
                if (!SourcePicker.looksLikeSubtitle(kind, head)) {
                    Log.w(TAG, "subtitle idx=${stream.index} not parseable, skipped")
                    return@runCatching null
                }

                val file = File(cacheDir, "sub_${itemId}_${stream.index}.${kind.ext}")
                file.writeBytes(bytes)
                Log.i(TAG, "subtitle idx=${stream.index} ${kind.ext} ${bytes.size}B")

                SubtitleConfiguration.Builder(Uri.fromFile(file))
                    .setMimeType(kind.mime)
                    .setLanguage(stream.language)
                    .setLabel(stream.displayTitle ?: stream.language)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .setId(trackId(stream))
                    .build()
            }.getOrNull()
        }

    private fun buildEngine(src: MediaSource, sync: Boolean = false): PlaybackEngine {
        val envelope = if (sync) SpeechEnvelope() else null
        val probe = if (sync) SyncProbe() else null
        syncEnvelope = envelope
        syncProbe = probe
        val budget = App.bufferBudgetBytes
        val buffer = BufferPlan.plan(
            src.bitrate,
            App.runtimeProfile,
            budget,
            rebufferSeen,
        )
        val config = Media3Config(
            softwareOnly = softLevel > 0,
            videoNeedsFfmpeg = SourcePicker.videoNeedsFfmpeg(src.videoStream),
            audioNeedsFfmpeg = SourcePicker.audioNeedsFfmpeg(
                SourcePicker.preferredAudioStream(src, App.audioLang)?.codec,
            ),
            bufferMinMs = buffer.minMs,
            bufferMaxMs = buffer.maxMs,
            backBufferMs = buffer.backMs,
            bitrateBps = src.bitrate,
            targetBufferBytes = budget,
            token = App.session.token,
            modernAuth = App.repo.server.profile.kind == ServerProfile.Kind.JELLYFIN,
            syncEnvelope = envelope,
            syncProbe = probe,
        )
        val newEngine = Media3Engine(this, config)
        newEngine.player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> {
                        val seen = firstFrameSeen
                        firstFrameSeen = true
                        seekPending = false
                        cancelWatchdog()
                        if (!startedReported) {
                            startedReported = true
                            reportStart()
                        }
                        if (seen) hideLoading()
                    }
                    Player.STATE_BUFFERING -> {
                        val now = SystemClock.uptimeMillis()
                        val seekLoading = seekPending && now - lastSeekIssuedAt < SEEK_LOAD_TIMEOUT_MS
                        if (firstFrameSeen && !seekLoading) {
                            rebufferSeen = true
                            Log.w(TAG, "中途缓冲 pos=${player?.currentPosition}")
                        }
                        val delay = when {
                            !firstFrameSeen -> 0L
                            seekLoading -> SEEK_PANEL_MS
                            else -> REBUFFER_PANEL_MS
                        }
                        if (!gestureSeeking()) showLoading(getString(R.string.player_buffering), delay)
                    }
                    Player.STATE_ENDED -> finishPlayed()
                    else -> Unit
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    hideLoading()
                    if (lastReportPaused == true) reportProgress(paused = false)
                }
            }

            override fun onRenderedFirstFrame() {
                renderedThisSource = true
                firstFrameSeen = true
                seekPending = false
                hideLoading()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                syncProbe?.positionMs = newPosition.positionMs
            }

            override fun onTracksChanged(tracks: Tracks) {
                val hasAudio = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO }
                if (!trackInfoApplied && hasAudio) {
                    trackInfoApplied = true
                    onTracksReady()
                } else {
                    refreshTrackInfo()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (engine !== newEngine) return
                onPlaybackFailure(error)
            }
        })
        return newEngine
    }

    private fun sourceUrl(src: MediaSource): String =
        App.repo.server.sourceUrl(
            src = src,
            itemId = itemId,
            playSessionId = playSessionId,
            token = App.session.token,
        )

    private fun buildMediaItem(src: MediaSource, url: String): MediaItem {
        val builder = MediaItem.Builder().setUri(App.repo.server.absolute(url))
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
        stopHold()
        stopSync()
        ui.removeCallbacks(uiTicker)
        ui.removeCallbacks(seekReporter)
        App.markPlaying(null, null)
        playerView.player = null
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

    private fun applySubtitleStyle() {
        val view = playerView.subtitleView ?: return
        view.setStyle(SubtitleStyle.caption(App.subtitleFont, App.subtitleColor))
        view.setApplyEmbeddedStyles(false)
        view.setApplyEmbeddedFontSizes(false)
        view.setFractionalTextSize(App.subtitleSize.fraction)
    }

    private fun applyInitialTrackPrefs(p: Player) {
        runCatching {
            val audioCodes = LangPrefs.codesFor(App.audioLang)
            val textCodes = LangPrefs.codesFor(App.subtitleLang)
            val b = p.trackSelectionParameters.buildUpon()
            if (audioCodes.isNotEmpty()) b.setPreferredAudioLanguages(*audioCodes)
            if (textCodes.isNotEmpty()) b.setPreferredTextLanguages(*textCodes)
            b.setSelectUndeterminedTextLanguage(false)
            b.setIgnoredTextSelectionFlags(C.SELECTION_FLAG_FORCED or C.SELECTION_FLAG_DEFAULT)
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            p.trackSelectionParameters = b.build()
        }
    }

    private fun onTracksReady() {
        val p = engine?.player ?: return
        val currentAudio = engine?.selectedAudioFormat

        if (wantAudio >= 0) {
            applyTrackPick(p, C.TRACK_TYPE_AUDIO, wantAudio)
        } else {
            applyPreferredAudio(p, currentAudio, App.audioLang)
        }

        when {
            wantSub == SUB_OFF -> disableSubtitles(p)
            wantSub >= 0 -> applyTrackPick(p, C.TRACK_TYPE_TEXT, wantSub)
            else -> applySubtitleDecision(p)
        }
        refreshTrackInfo()
    }

    private fun applyTrackPick(p: Player, type: Int, ordinal: Int) {
        val groups = groupsOf(p, type)
        if (groups.isEmpty()) return
        if (type == C.TRACK_TYPE_TEXT) {
            val src = currentSource()
            val want = SourcePicker.subtitleStreams(src).getOrNull(ordinal)
            if (want != null && want.isExternal) {
                val ref = findTextTrackById(p, trackId(want)) ?: return
                if (!ref.group.isTrackSelected(ref.index)) overrideTrack(p, ref.group, ref.index)
                return
            }
            if (want != null) {
                val pos = SourcePicker.embeddedSubtitleStreams(src).indexOf(want)
                if (pos >= 0) {
                    applyTrackPickAt(p, groups, pos)
                    return
                }
            }
        }
        applyTrackPickAt(p, groups, ordinal)
    }

    private fun applyTrackPickAt(p: Player, groups: List<Tracks.Group>, ordinal: Int) {
        val g = groups.firstOrNull { ordinal < it.length && it.isTrackSupported(ordinal) }
            ?: groups.firstOrNull { ordinal < it.length }
            ?: return
        if (!g.isTrackSelected(ordinal)) overrideTrack(p, g, ordinal)
    }

    private fun findTextTrackById(p: Player, id: String): TrackRef? {
        for (g in groupsOf(p, C.TRACK_TYPE_TEXT)) {
            for (i in 0 until g.length) {
                if (g.getTrackFormat(i).id == id) return TrackRef(g, i)
            }
        }
        return null
    }

    private fun trackId(s: MediaStream): String = SUBTITLE_ID_PREFIX + s.index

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
                .setTrackTypeDisabled(g.type, false)
                .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, index))
                .build()
        }
    }

    private fun applyPreferredAudio(p: Player, current: Format?, lang: String): Boolean {
        if (LangPrefs.matches(current?.language, lang)) return true
        if (lang.isEmpty() || lang == LangPrefs.NONE) return false

        val refs = ArrayList<TrackRef>(2)
        for (g in groupsOf(p, C.TRACK_TYPE_AUDIO)) {
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                if (LangPrefs.matches(f.language, lang) || LangPrefs.matchesText(f.label, lang)) {
                    refs.add(TrackRef(g, i))
                }
            }
        }

        if (refs.isNotEmpty()) {
            val supported = refs.filter { it.group.isTrackSupported(it.index) }
            val pool = supported.ifEmpty { refs }
            val best = pool.minByOrNull { audioCost(it.group.getTrackFormat(it.index)) } ?: pool.first()
            if (!best.group.isTrackSelected(best.index)) {
                overrideTrack(p, best.group, best.index)
            }
            return true
        }

        if (!anyTrackHasLanguage(p, C.TRACK_TYPE_AUDIO)) {
            val pos = SourcePicker.audioPosition(currentSource(), lang)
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

    private fun audioCost(f: Format): Int {
        val mime = f.sampleMimeType ?: return 1
        return when {
            mime.contains("truehd") || mime.contains("true-hd") -> 3
            mime.contains("dts") -> 2
            else -> 0
        }
    }

    private fun applySubtitleDecision(p: Player) {
        val mode = App.session.subtitleMode
        if (mode == 2) return
        if (mode == 0 && !SubtitlePolicy.autoOpens(engine?.selectedAudioFormat?.language, App.subtitleLang)) {
            return
        }

        val lang = App.subtitleLang
        var ref = findTextTrack(p, lang)
        if (ref == null && SubtitlePolicy.wantsAnyTrack(mode, lang)) {
            ref = firstSupportedTextTrack(p)
        }
        val picked = ref ?: return
        runCatching {
            val b = p.trackSelectionParameters.buildUpon()
            val codes = LangPrefs.codesFor(lang)
            if (codes.isNotEmpty()) b.setPreferredTextLanguages(*codes)
            b.setSelectUndeterminedTextLanguage(false)
            b.setIgnoredTextSelectionFlags(C.SELECTION_FLAG_FORCED or C.SELECTION_FLAG_DEFAULT)
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            b.setOverrideForType(TrackSelectionOverride(picked.group.mediaTrackGroup, picked.index))
            p.trackSelectionParameters = b.build()
        }
    }

    private fun firstSupportedTextTrack(p: Player): TrackRef? {
        for (g in groupsOf(p, C.TRACK_TYPE_TEXT)) {
            for (i in 0 until g.length) {
                if (g.isTrackSupported(i)) return TrackRef(g, i)
            }
        }
        return null
    }

    private fun findTextTrack(p: Player, lang: String): TrackRef? {
        if (lang.isEmpty() || lang == LangPrefs.NONE) return null

        for (g in groupsOf(p, C.TRACK_TYPE_TEXT)) {
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                if (LangPrefs.matches(f.language, lang) || LangPrefs.matchesText(f.label, lang)) {
                    return TrackRef(g, i)
                }
            }
        }

        if (!anyTrackHasLanguage(p, C.TRACK_TYPE_TEXT)) {
            val pos = SourcePicker.embeddedSubtitleStreams(currentSource())
                .indexOfFirst { LangPrefs.matchesStream(it, lang) }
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
                    LangPrefs.matches(f.language, App.audioLang) -> App.audioLangLabel
                    !f.label.isNullOrEmpty() -> f.label!!
                    f.language.isNullOrEmpty() -> getString(R.string.player_audio_original)
                    else -> f.language!!.uppercase()
                }
            )
        }

        selectedTextFormat(p)?.let { f ->
            parts.add(
                when {
                    LangPrefs.matches(f.language, App.subtitleLang) -> App.subtitleLangLabel
                    !f.label.isNullOrEmpty() -> f.label!!
                    else -> getString(R.string.detail_subtitle)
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

    private fun onPlaybackFailure(error: PlaybackException) {
        Log.w(TAG, "onPlaybackFailure ${error.errorCodeName}: ${error.message}", error)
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
                showError(getString(R.string.player_device_denied, App.session.deviceId))
                return
            }
            httpCode == 404 -> {
                Diagnostics.record("http 404", FailureKind.SOURCE, sourceIndex, softLevel)
                showError(getString(R.string.player_source_missing))
                return
            }
            httpCode != null && httpCode in 500..599 -> {
                if (sources.size > 1) {
                    escalate(getString(R.string.player_server_error), FailureKind.NETWORK)
                } else {
                    Diagnostics.record("http $httpCode", FailureKind.NETWORK, sourceIndex, softLevel)
                    showError(getString(R.string.player_server_busy))
                }
                return
            }
        }
        escalate(error.errorCodeName, kind)
    }

    private fun PlaybackException.isTeardownTimeout(): Boolean {
        val cause = cause as? ExoTimeoutException ?: return false
        return cause.timeoutOperation == ExoTimeoutException.TIMEOUT_OPERATION_RELEASE ||
            cause.timeoutOperation == ExoTimeoutException.TIMEOUT_OPERATION_DETACH_SURFACE
    }

    private fun escalate(reason: String, kind: FailureKind = FailureKind.UNKNOWN) {
        Diagnostics.record(reason, kind, sourceIndex, softLevel)

        if (kind == FailureKind.NETWORK && networkRetries < MAX_NETWORK_RETRIES) {
            networkRetries++
            ui.post {
                if (destroyed) return@post
                startSource()
            }
            return
        }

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
        networkRetries = 0
        val next = attempts[attemptIndex]
        ui.post {
            if (destroyed) return@post
            sourceIndex = next.sourceIndex
            softLevel = next.softLevel
            startSource()
        }
    }

    private val watchdog: Runnable = Runnable {
        if (renderedThisSource || destroyed) return@Runnable
        val p = player ?: return@Runnable

        if (p.playbackState == Player.STATE_BUFFERING && p.isLoading) {
            updateLoadingText(getString(R.string.home_slow_network))
            ui.postDelayed(watchdog, WATCHDOG_MS)
            return@Runnable
        }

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
                updateLoadingText(getString(R.string.home_slow_network))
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

    private fun currentSource(): MediaSource? = sources.getOrNull(sourceIndex)

    private fun loadEpisodes() {
        val sid = seriesId
        if (sid.isEmpty()) {
            rvEpisodes.hide()
            return
        }
        App.repo.cachedEpisodes(sid)?.let { list ->
            applyEpisodes(list)
            return
        }
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { App.repo.episodes(sid) }.getOrDefault(emptyList())
            }
            if (list.isEmpty() || destroyed) return@launch
            applyEpisodes(list)
        }
    }

    private fun applyEpisodes(list: List<BaseItem>) {
        episodes = list
        episodeAdapter.submit(list, itemId)
        if (list.size > 1) rvEpisodes.show() else rvEpisodes.hide()
    }

    private fun focusEpisodes(): Boolean {
        if (episodeAdapter.itemCount == 0) return false
        val idx = episodeAdapter.indexOfId(itemId).coerceAtLeast(0)
        (rvEpisodes.layoutManager as? LinearLayoutManager)
            ?.scrollToPositionWithOffset((idx - 1).coerceAtLeast(0), 0)
        focusEpisodeAt(idx, 2)
        return true
    }

    private fun focusEpisodeAt(idx: Int, retries: Int) {
        rvEpisodes.post {
            val holder = rvEpisodes.findViewHolderForAdapterPosition(idx)
            val target = holder?.itemView ?: rvEpisodes.getChildAt(0)
            if (target?.requestFocus() == true) return@post
            if (retries > 0) focusEpisodeAt(idx, retries - 1)
        }
    }

    private fun switchEpisode(ep: BaseItem) {
        if (ep.id == itemId) {
            hideControls()
            return
        }
        reportStopped()
        startEpisode(ep)
    }

    private fun startEpisode(ep: BaseItem, fromStart: Boolean = false) {
        hideControls()
        val pos = if (fromStart) 0L else resumePositionMs(
            serverTicks = ep.userData?.playbackPositionTicks ?: 0L,
            localTicks = App.repo.localPosition(ep.id),
            totalTicks = ep.runTimeTicks ?: 0L,
        )
        App.repo.setDetailEpisode(ep.seriesId ?: ep.id, ep.id)
        startActivity(
            intentFor(
                this,
                ep.id,
                episodeTitle(ep),
                pos,
                seriesId = ep.seriesId,
                seriesTitle = ep.seriesName,
            )
        )
    }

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
        lastReportPaused = paused
        val pos = p.currentPosition.coerceAtLeast(0L).msToTicks()
        App.bgScope.launch {
            runCatching { App.repo.server.reportProgress(itemId, src.id, playSessionId, pos, paused) }
        }
    }

    private fun durationTicks(p: Player?): Long {
        val ms = p?.duration ?: 0L
        return if (ms > 0L) ms.msToTicks() else 0L
    }

    private fun reportStopped() {
        val p = player
        val pos = if (p != null && p.playbackState != Player.STATE_IDLE) {
            p.currentPosition.coerceAtLeast(0L)
        } else {
            resumeMs
        }
        App.repo.applyLocalProgress(itemId, pos.msToTicks())
        App.repo.rememberPosition(itemId, pos.msToTicks(), durationTicks(p))
        App.repo.invalidateItem(itemId)

        val src = currentSource() ?: return
        App.bgScope.launch {
            runCatching { App.repo.server.reportStopped(itemId, src.id, playSessionId, pos.msToTicks()) }
        }
    }

    private val seekReporter = object : Runnable {
        override fun run() {
            if (destroyed) return
            val p = player ?: return
            if (p.isPlaying) reportProgress(paused = false)
        }
    }

    private fun scheduleSeekReport() {
        ui.removeCallbacks(seekReporter)
        ui.postDelayed(seekReporter, SEEK_REPORT_DELAY_MS)
    }

    private val uiTicker = object : Runnable {
        override fun run() {
            if (destroyed) return
            val p = player ?: return
            rememberPosition(p)
            maybeSkipOutro(p)
            if (!controlsVisible) {
                ui.postDelayed(this, UI_TICK_MS)
                return
            }
            val dur = p.duration
            if (dur > 0) tvDuration.text = formatDuration(dur)

            if (!scrubActive || !scrubMoved) {
                val pos = livePositionMs(p)
                tvPosition.text = formatDuration(pos)
                if (dur > 0) {
                    slideAnim?.cancel()
                    seekBar.progress = progressFor(pos)
                    seekBar.secondaryProgress = progressFor(p.bufferedPosition)
                }
                if (scrubActive) scrubTargetMs = pos
            }
            ui.postDelayed(this, UI_TICK_MS)
        }
    }

    private fun rememberPosition(p: Player) {
        if (p.playbackState != Player.STATE_READY) return
        val pos = p.currentPosition
        if (pos > 0) resumeMs = pos
    }

    private fun maybeSkipOutro(p: Player) {
        if (outroSkipped || !p.isPlaying || scrubActive || holdDir != 0) return
        val dur = p.duration
        val at = OutroSkip.thresholdMs(dur, outroMetaMs, App.session.skipOutroSec)
        if (at <= 0L || p.currentPosition < at) return
        outroSkipped = true
        val end = (dur - OUTRO_END_GAP_MS).coerceAtLeast(0L)
        lastSeekTargetMs = end
        lastSeekIssuedAt = SystemClock.uptimeMillis()
        seekPending = true
        p.seekTo(end)
    }

    private fun startUiTicker() {
        ui.removeCallbacks(uiTicker)
        ui.post(uiTicker)
    }

    private val autoHide = Runnable {
        if (!controlsVisible) return@Runnable
        if (holdDir != 0 || scrubMoved || rvEpisodes.hasFocus() || headerFocused()) {
            resetAutoHide()
            return@Runnable
        }
        hideControls()
    }

    private fun showControls() {
        controlsVisible = true
        refreshHeaderChips()
        header.show()
        controls.show()
        resetAutoHide()
        ui.removeCallbacks(uiTicker)
        ui.post(uiTicker)
        seekBar.doOnceAfterLayout {
            val focused = if ((player?.duration ?: 0L) > 0L) seekBar.requestFocus() else false
            if (!focused) focusEpisodes()
        }
    }

    private fun hideControls() {
        stopHold()
        controlsVisible = false
        scrubActive = false
        scrubMoved = false
        tvScrubHint.hide()
        tvPosition.setTextColor(getColor(R.color.text_primary))
        header.hide()
        controls.hide()
    }

    private fun headerFocused(): Boolean =
        btnRestart.hasFocus() || btnAutoPlay.hasFocus() || btnSkipOutro.hasFocus()

    private fun refreshHeaderChips() {
        btnAutoPlay.text = if (App.session.autoPlayNext) getString(R.string.player_autoplay_on) else getString(R.string.player_autoplay_off)
        btnSkipOutro.text = getString(R.string.home_skip_item, SkipOutro.label(App.session.skipOutroSec))
    }

    private fun toggleAutoPlay() {
        App.session.autoPlayNext = !App.session.autoPlayNext
        refreshHeaderChips()
        resetAutoHide()
    }

    private fun cycleSkipOutro() {
        App.session.skipOutroSec = SkipOutro.next(App.session.skipOutroSec)
        refreshHeaderChips()
        resetAutoHide()
    }

    private fun restartFromStart() {
        val p = player ?: return
        p.seekTo(0L)
        p.play()
        lastSeekTargetMs = 0L
        lastSeekIssuedAt = SystemClock.uptimeMillis()
        seekPending = true
        scheduleSeekReport()
        hideControls()
    }

    private fun resetAutoHide() {
        ui.removeCallbacks(autoHide)
        ui.postDelayed(autoHide, AUTO_HIDE_MS)
    }

    private fun beginScrub() {
        val p = player ?: return
        val now = SystemClock.uptimeMillis()
        scrubTargetMs = if (lastSeekTargetMs >= 0 && now - lastSeekIssuedAt < 2_000L) {
            lastSeekTargetMs
        } else {
            p.currentPosition.coerceAtLeast(0L)
        }
        scrubActive = true
        scrubMoved = false
        updateScrubUi()
    }

    private fun stepScrub(dir: Int, step: Long) {
        val p = player ?: return
        if (!scrubMoved) {
            scrubMoved = true
            scrubTargetMs = livePositionMs(p)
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

        if (dur > 0L) slideProgressTo(progressFor(scrubTargetMs))

        val delta = scrubDelta()
        tvScrubHint.text = if (!scrubMoved || kotlin.math.abs(delta) < 1_000L) {
            if (episodeAdapter.itemCount > 0) getString(R.string.player_scrub_hint_eps)
            else getString(R.string.player_scrub_hint)
        } else {
            val sign = if (delta > 0) "+" else "-"
            getString(
                R.string.player_scrub_hint_move,
                sign,
                formatDuration(kotlin.math.abs(delta)),
            )
        }
        tvScrubHint.show()
    }

    private fun scrubDelta(): Long {
        val p = player ?: return 0L
        return scrubTargetMs - livePositionMs(p)
    }

    private fun commitScrub() {
        val p = player ?: return
        val target = scrubTargetMs
        scrubActive = false

        p.seekTo(target)
        lastSeekTargetMs = target
        lastSeekIssuedAt = SystemClock.uptimeMillis()
        seekPending = true
        scheduleSeekReport()

        hideControls()
    }

    private fun cancelScrub() {
        stopHold()
        scrubActive = false
        scrubMoved = false
        tvScrubHint.hide()
        restoreLivePosition()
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
            seekBar.secondaryProgress = progressFor(p.bufferedPosition)
        }
    }

    private fun progressFor(posMs: Long): Int {
        val dur = player?.duration ?: 0L
        if (dur <= 0L) return 0
        return ((posMs.toDouble() / dur) * SEEK_MAX).toInt().coerceIn(0, SEEK_MAX)
    }

    private fun livePositionMs(p: Player): Long {
        val now = SystemClock.uptimeMillis()
        if (lastSeekTargetMs >= 0L && now - lastSeekIssuedAt < SEEK_SETTLE_MS) return lastSeekTargetMs
        return p.currentPosition.coerceAtLeast(0L)
    }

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

    private fun gestureSeeking(): Boolean =
        holdDir != 0 || (tapAt > 0L && SystemClock.uptimeMillis() - tapAt < TAP_SETTLE_MS)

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

    private fun updateLoadingText(text: String) {
        if (loadingVisible) tvLoading.text = text
    }

    private fun hideLoading() {
        ui.removeCallbacks(loadingDelay)
        if (!loadingVisible) return
        loadingVisible = false
        loadingPanel.hide()
    }

    private fun showError(msg: String) {
        hideLoading()
        hideControls()
        runCatching { player?.pause() }
        tvError.text = msg
        tvError.show()
        cancelWatchdog()
    }

    private fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) {
            p.pause()
            reportProgress(paused = true)
        } else {
            p.play()
        }
        if (controlsVisible) resetAutoHide()
    }

    private fun accumulate(p: Player, dir: Int, step: Long): Long {
        var target = if (holdTargetMs >= 0L) holdTargetMs else livePositionMs(p)
        target += dir * step
        if (target < 0L) target = 0L
        val dur = p.duration
        if (dur > 0L && target > dur) target = dur
        holdTargetMs = target
        return target
    }

    private val tapCommit = Runnable { commitHoldSeek() }

    private fun tapStep(count: Int): Long = when {
        count >= 8 -> TAP_STEP_8
        count >= 7 -> TAP_STEP_7
        count >= 6 -> TAP_STEP_6
        count >= 5 -> TAP_STEP_5
        count >= 4 -> TAP_STEP_4
        count >= 3 -> TAP_STEP_3
        count >= 2 -> TAP_STEP_2
        else -> TAP_STEP_1
    }

    private fun holdStep(heldMs: Long): Long = when {
        heldMs >= HOLD_TIER_4_MS -> HOLD_STEP_4
        heldMs >= HOLD_TIER_3_MS -> HOLD_STEP_3
        heldMs >= HOLD_TIER_2_MS -> HOLD_STEP_2
        else -> HOLD_STEP_1
    }

    private fun commitHoldSeek() {
        val p = player ?: return
        val target = holdTargetMs
        if (target < 0L || target == lastSeekTargetMs) return
        lastSeekTargetMs = target
        lastSeekIssuedAt = SystemClock.uptimeMillis()
        seekPending = true
        p.seekTo(target)
        scheduleSeekReport()
        tvPosition.text = formatDuration(target)
    }

    private val holdTicker = object : Runnable {
        override fun run() {
            val dir = holdDir
            if (dir == 0) return
            val now = SystemClock.uptimeMillis()
            val step = holdStep(now - holdStartAt)
            if (controlsVisible) {
                if (!scrubActive) beginScrub()
                stepScrub(dir, step)
            } else {
                val p = player
                if (p != null) {
                    accumulate(p, dir, step)
                    showHoldPanel()
                }
            }
            ui.postDelayed(this, HOLD_TICK_MS)
        }
    }

    private fun showHoldPanel() {
        val holding = SystemClock.uptimeMillis() - holdStartAt >= HOLD_DELAY_MS
        tvHoldTitle.text = if (holdDir < 0) getString(R.string.player_rewind) else getString(R.string.player_forward)
        tvHoldHint.text = if (holding) getString(R.string.player_release_confirm) else getString(R.string.player_keep_tapping)
        val p = player ?: return
        val pos = if (holdTargetMs >= 0L) holdTargetMs else livePositionMs(p)
        val dur = p.duration
        tvHoldPosition.text = formatDuration(pos)
        tvHoldDuration.text = if (dur > 0L) formatDuration(dur) else "--:--"
        holdBar.progress = progressFor(pos)
        if (holdPanel.visibility != View.VISIBLE) holdPanel.show()
    }

    private fun hideHoldPanel() {
        if (holdPanel.visibility == View.VISIBLE) holdPanel.hide()
    }

    private fun beginHold(dir: Int, from: Long) {
        holdDir = dir
        holdStartAt = from
        ui.removeCallbacks(panelHide)
        ui.removeCallbacks(holdTicker)
        ui.postDelayed(holdTicker, HOLD_DELAY_MS)
    }

    private fun stopHold(hidePanel: Boolean = true) {
        if (hidePanel) {
            ui.removeCallbacks(panelHide)
            hideHoldPanel()
        }
        if (holdDir == 0) return
        holdDir = 0
        ui.removeCallbacks(holdTicker)
    }

    private val panelHide = Runnable {
        hideHoldPanel()
        val p = player
        if (firstFrameSeen && p != null && p.playbackState == Player.STATE_BUFFERING) {
            showLoading(getString(R.string.player_buffering), REBUFFER_PANEL_MS)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (tvError.visibility == View.VISIBLE) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_DOWN) finish()
                return true
            }
            return true
        }

        val down = event.action == KeyEvent.ACTION_DOWN
        val horizontal = event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
            event.keyCode == KeyEvent.KEYCODE_MEDIA_REWIND ||
            event.keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        if (!horizontal) stopHold()

        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            -> {
                if (!down) return true
                if (btnRestart.hasFocus()) {
                    btnRestart.performClick()
                    return true
                }
                if (btnAutoPlay.hasFocus()) {
                    btnAutoPlay.performClick()
                    return true
                }
                if (btnSkipOutro.hasFocus()) {
                    btnSkipOutro.performClick()
                    return true
                }
                if (rvEpisodes.hasFocus()) {
                    rvEpisodes.findFocus()?.performClick()
                    return true
                }
                if (!controlsVisible) {
                    togglePlay()
                    return true
                }
                if (scrubActive) {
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
                if (rvEpisodes.hasFocus()) return super.dispatchKeyEvent(event)
                if (headerFocused()) {
                    if (down) resetAutoHide()
                    return super.dispatchKeyEvent(event)
                }
                if (down) onHorizontal(-1, event.repeatCount) else endHorizontal(-1)
                return true
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (rvEpisodes.hasFocus()) return super.dispatchKeyEvent(event)
                if (headerFocused()) {
                    if (down) resetAutoHide()
                    return super.dispatchKeyEvent(event)
                }
                if (down) onHorizontal(1, event.repeatCount) else endHorizontal(1)
                return true
            }

            KeyEvent.KEYCODE_DPAD_UP -> {
                if (!down) return true
                if (!controlsVisible) {
                    showControls()
                    return true
                }
                when {
                    rvEpisodes.hasFocus() -> seekBar.requestFocus()
                    headerFocused() -> Unit
                    else -> btnRestart.requestFocus()
                }
                resetAutoHide()
                return true
            }

            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!down) return true
                if (!controlsVisible) {
                    showControls()
                    return true
                }
                if (headerFocused()) {
                    seekBar.requestFocus()
                    resetAutoHide()
                    return true
                }
                if (!focusEpisodes()) seekBar.requestFocus()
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
                if (down) onHorizontal(1, event.repeatCount) else endHorizontal(1)
                return true
            }

            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (down) onHorizontal(-1, event.repeatCount) else endHorizontal(-1)
                return true
            }

            KeyEvent.KEYCODE_BACK -> {
                if (!down) return true
                if (scrubActive) {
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

    private fun onHorizontal(dir: Int, repeatCount: Int) {
        if (repeatCount > 0) {
            tapCount = 0
            tapAt = 0L
            ui.removeCallbacks(tapCommit)
            return
        }

        val now = SystemClock.uptimeMillis()
        val fresh = tapDir != dir || now - tapAt > TAP_SETTLE_MS
        tapDir = dir
        if (fresh) {
            tapCount = 1
            holdTargetMs = -1L
        } else {
            tapCount += 1
        }
        val step = tapStep(tapCount)
        ui.removeCallbacks(tapCommit)

        if (controlsVisible) {
            if (!scrubActive) {
                seekBar.requestFocus()
                if (!scrubActive) beginScrub()
            }
            resetAutoHide()
            beginHold(dir, now)
            stepScrub(dir, step)
            return
        }

        val p = player ?: return
        accumulate(p, dir, step)
        beginHold(dir, now)
        if (firstFrameSeen) hideLoading()
        if (tapCount > 1) showHoldPanel()
    }

    private fun endHorizontal(dir: Int) {
        if (holdDir != dir) return
        val now = SystemClock.uptimeMillis()
        val held = now - holdStartAt
        val landed = holdTargetMs
        val panelWasUp = controlsVisible
        tapAt = now
        stopHold(hidePanel = false)
        if (panelWasUp || landed < 0L) return
        ui.removeCallbacks(tapCommit)
        if (held < HOLD_DELAY_MS) {
            ui.postDelayed(tapCommit, TAP_SETTLE_MS)
        } else {
            commitHoldSeek()
            tvHoldHint.text = ""
        }
        ui.removeCallbacks(panelHide)
        ui.postDelayed(panelHide, PANEL_LINGER_MS)
    }

    private fun finishPlayed() {
        hideLoading()
        reportStopped()
        val next = EpisodeQueue.next(episodes, itemId)
        if (next != null && App.session.autoPlayNext) {
            startEpisode(next, fromStart = true)
            return
        }
        toast(getString(R.string.player_finished))
        finish()
    }

    private fun friendly(e: Throwable): String = when {
        e is EmbyException && e.isDeviceRejected -> getString(R.string.player_device_denied, App.session.deviceId)
        e is EmbyException -> e.message
        e is java.net.SocketTimeoutException -> getString(R.string.player_no_network)
        e is java.net.UnknownHostException -> getString(R.string.home_host_not_found)
        else -> getString(R.string.player_open_failed, e.message ?: e.javaClass.simpleName)
    }
}
