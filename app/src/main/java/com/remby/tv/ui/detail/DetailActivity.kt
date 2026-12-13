package com.remby.tv.ui.detail

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.CheckedTextView
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.ChapterInfo
import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.MediaStream
import com.remby.tv.api.model.UserData
import com.remby.tv.api.model.videoStream
import com.remby.tv.data.CodecLabel
import com.remby.tv.data.LangPrefs
import com.remby.tv.data.SourcePicker
import com.remby.tv.subs.SubtitleFetcher
import com.remby.tv.data.SubtitlePolicy
import com.remby.tv.ui.common.EpisodeAdapter
import com.remby.tv.ui.common.displayProfile
import com.remby.tv.ui.common.dp
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.setCardSize
import com.remby.tv.ui.common.setScaledTextSize
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.tvFocusScale
import com.remby.tv.ui.player.PlayerActivity
import com.remby.tv.util.episodeTitle
import com.remby.tv.util.formatDuration
import com.remby.tv.util.playButtonText
import com.remby.tv.util.resumePositionMs
import com.remby.tv.util.runtimeLabel
import com.remby.tv.util.ticksToMs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class DetailActivity : Activity() {

    companion object {
        private const val E_ID = "id"
        private const val E_SERIES = "series"
        private const val E_NAME = "name"
        private const val E_OVERVIEW = "overview"
        private const val E_YEAR = "year"
        private const val E_RUNTIME = "runtime"
        private const val E_POSITION = "position"
        private const val PROBE_BITRATE = 20_000_000
        private const val RESTART_MIN_MS = 30_000L

        fun intentFor(context: Context, item: BaseItem): Intent =
            Intent(context, DetailActivity::class.java).apply {
                App.repo.setDetailEpisode(item.seriesId ?: item.id, item.id)
                putExtra(E_ID, item.id)
                putExtra(E_SERIES, item.seriesId)
                putExtra(E_NAME, item.displayName)
                putExtra(E_OVERVIEW, item.overview)
                putExtra(E_YEAR, item.productionYear ?: 0)
                putExtra(E_RUNTIME, item.runTimeTicks ?: 0L)
                putExtra(E_POSITION, item.userData?.playbackPositionTicks ?: 0L)
            }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var ivPoster: ImageView
    private lateinit var tvTitle: TextView
    private lateinit var tvMeta: TextView
    private lateinit var tvOverview: TextView
    private lateinit var btnPlay: TextView
    private lateinit var btnNext: TextView
    private lateinit var btnRestart: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvPickVideo: TextView
    private lateinit var tvPickAudio: TextView
    private lateinit var tvPickSubtitle: TextView
    private lateinit var episodeBlock: View
    private lateinit var tvEpisodeLabel: TextView
    private lateinit var rvEpisodes: RecyclerView
    private lateinit var episodeAdapter: EpisodeAdapter

    private var item: BaseItem? = null

    private var sources: List<MediaSource> = emptyList()

    private var sourceIdx = 0

    private var audioOrdinal = -1

    private var subOrdinal = -1

    private var userPickedSource = false
    private var userPickedAudio = false
    private var userPickedSub = false

    private val probedSourceIds = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detail)

        ivPoster = findViewById(R.id.ivPoster)
        tvTitle = findViewById(R.id.tvTitle)
        tvMeta = findViewById(R.id.tvMeta)
        tvOverview = findViewById(R.id.tvOverview)
        btnPlay = findViewById(R.id.btnPlay)
        btnNext = findViewById(R.id.btnNext)
        btnRestart = findViewById(R.id.btnRestart)
        tvStatus = findViewById(R.id.tvStatus)
        tvPickVideo = findViewById(R.id.tvPickVideo)
        tvPickAudio = findViewById(R.id.tvPickAudio)
        tvPickSubtitle = findViewById(R.id.tvPickSubtitle)
        episodeBlock = findViewById(R.id.episodeBlock)
        tvEpisodeLabel = findViewById(R.id.tvEpisodeLabel)
        rvEpisodes = findViewById(R.id.rvEpisodes)

        val scale = displayProfile().scale
        ivPoster.setCardSize(270, 405, scale)
        tvTitle.setScaledTextSize(30f, scale)

        episodeAdapter = EpisodeAdapter(onClick = { ep -> onEpisodePicked(ep) })
        rvEpisodes.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvEpisodes.adapter = episodeAdapter
        rvEpisodes.itemAnimator = null

        btnPlay.tvFocusScale(1.05f)
        btnPlay.setOnClickListener { play() }
        btnNext.tvFocusScale(1.05f)
        btnNext.setOnClickListener { playNext() }
        btnRestart.tvFocusScale(1.05f)
        btnRestart.setOnClickListener { play(fromStart = true) }
        tvPickVideo.setOnClickListener { pickSource() }
        tvPickAudio.setOnClickListener { pickAudio() }
        tvPickSubtitle.setOnClickListener { pickSubtitle() }

        val fromIntent = itemFromIntent()
        if (fromIntent == null) {
            tvStatus.text = getString(R.string.detail_not_found)
            tvStatus.show()
            return
        }
        bind(startItem(fromIntent))
        btnPlay.requestFocus()
        refresh(item?.id ?: fromIntent.id)
    }

    private fun startItem(fromIntent: BaseItem): BaseItem {
        val want = App.repo.detailEpisode(fromIntent.seriesId ?: fromIntent.id) ?: return fromIntent
        if (want == fromIntent.id) return App.repo.cachedItem(want) ?: fromIntent
        App.repo.cachedItem(want)?.let { return it }
        App.repo.cachedEpisodes(fromIntent.seriesId)?.firstOrNull { it.id == want }?.let { return it }
        return fromIntent
    }

    override fun onResume() {
        super.onResume()
        resolveCurrent()
    }

    private fun resolveCurrent(): Boolean {
        val cur = item ?: return false
        if (episodeAdapter.itemCount == 0) return false
        val want = App.repo.detailEpisode(cur.seriesId ?: cur.id) ?: return false
        if (want == cur.id) return false
        val ep = episodeAdapter.itemAt(episodeAdapter.indexOfId(want)) ?: return false
        adopt(ep)
        refresh(ep.id)
        return true
    }

    private fun applyLocalProgressToRow() {
        for (i in 0 until episodeAdapter.itemCount) {
            val ep = episodeAdapter.itemAt(i) ?: continue
            val (ticks, durationTicks) = App.repo.localPlayback(ep.id) ?: continue
            episodeAdapter.applyPosition(ep.id, ticks, durationTicks)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun itemFromIntent(): BaseItem? {
        val id = intent?.getStringExtra(E_ID) ?: return null
        val series = intent?.getStringExtra(E_SERIES)
        return BaseItem(
            id = id,
            name = intent.getStringExtra(E_NAME).orEmpty(),
            type = if (series.isNullOrEmpty()) "Movie" else "Episode",
            seriesId = series,
            overview = intent.getStringExtra(E_OVERVIEW),
            productionYear = intent.getIntExtra(E_YEAR, 0).takeIf { it > 1900 },
            runTimeTicks = intent.getLongExtra(E_RUNTIME, 0L),
            userData = UserData(
                playbackPositionTicks = intent.getLongExtra(E_POSITION, 0L),
            ),
        )
    }

    private fun refresh(itemId: String) {
        scope.launch {
            try {
                val fresh = withContext(Dispatchers.IO) { App.repo.loadItem(itemId) }
                bind(fresh)
            } catch (_: Throwable) {
            }
        }
    }

    private fun bind(it: BaseItem) {
        if (item?.id != it.id) resetMediaState()
        item = it

        bindHeader(it)
        loadEpisodes(it)
        resolveCurrent()
        if (item?.id != it.id) return

        val srcs = it.mediaSources.orEmpty()
        if (srcs.isNotEmpty()) {
            sources = srcs
            if (!userPickedSource) {
                val best = SourcePicker.pick(
                    sources = srcs,
                    runtimeTicks = it.runTimeTicks ?: 0L,
                    linkMbps = App.linkMbps,
                    policy = App.sourcePreset.policy,
                    exclude = App.badSources(it.id),
                )
                sourceIdx = srcs.indexOf(best).coerceAtLeast(0)
            }
        }
        refreshPickers()
        if (it.isPlayableType) SubtitleFetcher.prefetch(it, scope)
    }

    private fun resetMediaState() {
        sources = emptyList()
        sourceIdx = 0
        audioOrdinal = -1
        subOrdinal = -1
        userPickedSource = false
        userPickedAudio = false
        userPickedSub = false
        probedSourceIds.clear()
    }

    private fun bindHeader(it: BaseItem) {
        val poster = App.repo.server.posterUrl(it, App.detailPosterHeightPx)
        if (poster != null) {
            ivPoster.load(poster) { crossfade(false) }
        }

        tvTitle.text = episodeTitle(it)
        val runtimeMs = it.runTimeTicks?.ticksToMs() ?: 0L
        tvMeta.text = CodecLabel.metaLine(it, runtimeMs, App.sourcePreset.policy, App.linkMbps)
        tvOverview.text = it.overview?.trim()?.takeIf { s -> s.isNotEmpty() } ?: getString(R.string.detail_no_overview)

        refreshPlayButtons(it)
    }

    private fun adopt(ep: BaseItem) {
        if (item?.id == ep.id) return
        resetMediaState()
        item = ep
        bindHeader(ep)
        episodeAdapter.setCurrent(ep.id)
        scrollRowTo(ep.id)
    }

    private fun scrollRowTo(id: String) {
        val idx = episodeAdapter.indexOfId(id)
        if (idx < 0) return
        rvEpisodes.post {
            (rvEpisodes.layoutManager as? LinearLayoutManager)
                ?.scrollToPositionWithOffset((idx - 1).coerceAtLeast(0), 0)
        }
    }

    private fun probeMissingSources(entry: BaseItem, onMerged: () -> Unit) {
        val missing = sources.filter {
            it.size <= 0L && it.mediaStreams.isNullOrEmpty() && it.id !in probedSourceIds
        }
        if (missing.isEmpty()) return
        val uid = App.session.userId ?: return
        scope.launch {
            var merged = false
            for (src in missing) {
                val info = runCatching {
                    withContext(Dispatchers.IO) {
                        App.repo.server.playbackInfo(
                            itemId = entry.id,
                            userId = uid,
                            startTicks = 0L,
                            maxBitrate = PROBE_BITRATE,
                            mediaSourceId = src.id,
                        )
                    }
                }.getOrNull() ?: continue
                val probed = info.mediaSources?.firstOrNull { p -> p.id == src.id } ?: continue
                if (probed.size <= 0L && probed.mediaStreams.isNullOrEmpty()) continue
                sources = sources.map { old -> if (old.id == src.id) probed else old }
                probedSourceIds.add(src.id)
                merged = true
            }
            if (!merged) return@launch
            App.repo.patchSources(entry.id, sources)
            if (!userPickedSource) {
                val best = SourcePicker.pick(
                    sources = sources,
                    runtimeTicks = entry.runTimeTicks ?: 0L,
                    linkMbps = App.linkMbps,
                    policy = App.sourcePreset.policy,
                    exclude = App.badSources(entry.id),
                )
                sourceIdx = sources.indexOf(best).coerceAtLeast(0)
            }
            refreshPickers()
            onMerged()
        }
    }

    private fun positionMs(it: BaseItem): Long = resumePositionMs(
        serverTicks = it.userData?.playbackPositionTicks ?: 0L,
        localTicks = App.repo.localPosition(it.id),
        totalTicks = it.runTimeTicks ?: 0L,
    )

    private fun currentSource(): MediaSource? = sources.getOrNull(sourceIdx)

    private fun refreshPickers() {
        val src = currentSource()
        val audios = SourcePicker.audioStreams(src)
        val subs = SourcePicker.subtitleStreams(src)

        tvPickVideo.text = getString(R.string.detail_video_item, sourceLabel(src))
        val multiSource = sources.size > 1
        tvPickVideo.isFocusable = multiSource
        tvPickVideo.alpha = if (multiSource) 1f else 0.55f

        if (!userPickedAudio) {
            audioOrdinal = when {
                audios.isEmpty() -> -1
                else -> audios.indexOfFirst {
                    LangPrefs.matchesStream(it, App.audioLang)
                }.coerceAtLeast(0)
            }
        }
        val audio = audios.getOrNull(audioOrdinal)
        tvPickAudio.text = getString(R.string.detail_audio_item, audioChipLabel(audio))
        val multiAudio = audios.size > 1
        tvPickAudio.isFocusable = multiAudio
        tvPickAudio.alpha = if (multiAudio) 1f else 0.55f

        if (!userPickedSub) {
            subOrdinal = autoSubtitleOrdinal(audios.getOrNull(audioOrdinal)?.language, subs)
        }
        val sub = subs.getOrNull(subOrdinal)
        tvPickSubtitle.text = getString(R.string.detail_subtitle_item, subChipLabel(sub))
        val hasSubs = subs.isNotEmpty()
        tvPickSubtitle.isFocusable = hasSubs
        tvPickSubtitle.alpha = if (hasSubs) 1f else 0.55f
    }

    private fun autoSubtitleOrdinal(audioLang: String?, subs: List<MediaStream>): Int {
        if (subs.isEmpty()) return -1
        val mode = App.session.subtitleMode
        if (mode == 2) return -1
        if (mode == 0 && !SubtitlePolicy.autoOpens(audioLang, App.subtitleLang)) return -1
        val idx = subs.indexOfFirst { LangPrefs.matchesStream(it, App.subtitleLang) }
        return if (idx >= 0) idx else if (mode == 1) 0 else -1
    }

    private fun pickSource() {
        if (sources.size <= 1) return
        val current = item ?: return
        val bad = App.badSources(current.id)
        val runtime = current.runTimeTicks ?: 0L
        val labels = ArrayList<String>(sources.size)

        fun rebuildLabels() {
            labels.clear()
            sources.forEachIndexed { i, s ->
                val size = sizeLabel(s, runtime)
                val mark = if (s.id in bad) getString(R.string.detail_crash_mark) else ""
                labels.add("${i + 1}. ${sourceLabel(s)}" + if (size.isEmpty()) mark else " · $size$mark")
            }
        }
        rebuildLabels()

        val adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_list_item_single_choice,
            labels,
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent) as CheckedTextView
                view.isChecked = position == sourceIdx
                return view
            }
        }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(R.string.detail_pick_source))
            .setAdapter(adapter) { d, which ->
                d.dismiss()
                sourceIdx = which
                userPickedSource = true
                userPickedAudio = false
                userPickedSub = false
                refreshPickers()
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .create()
        dialog.setOnShowListener {
            dialog.listView.choiceMode = ListView.CHOICE_MODE_SINGLE
            dialog.listView.setItemChecked(sourceIdx, true)
        }
        dialog.show()

        probeMissingSources(current) {
            rebuildLabels()
            adapter.notifyDataSetChanged()
            dialog.listView.setItemChecked(sourceIdx, true)
        }
    }

    private fun pickAudio() {
        val audios = SourcePicker.audioStreams(currentSource())
        if (audios.size <= 1) return
        val labels = audios.mapIndexed { i, s -> audioLabel(s, i) }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(R.string.detail_pick_audio))
            .setSingleChoiceItems(labels, audioOrdinal) { d, which ->
                d.dismiss()
                audioOrdinal = which
                userPickedAudio = true
                userPickedSub = false
                refreshPickers()
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show()
    }

    private fun pickSubtitle() {
        val subs = SourcePicker.subtitleStreams(currentSource())
        if (subs.isEmpty()) return
        val labels = ArrayList<String>(subs.size + 1)
        labels.add(getString(R.string.common_close))
        subs.forEach { labels.add(subLabel(it)) }
        val checked = if (subOrdinal < 0) 0 else subOrdinal + 1
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(R.string.detail_pick_sub))
            .setSingleChoiceItems(labels.toTypedArray(), checked) { d, which ->
                d.dismiss()
                subOrdinal = which - 1
                userPickedSub = true
                refreshPickers()
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show()
    }

    private fun sourceLabel(src: MediaSource?): String {
        if (src == null) return getString(R.string.common_auto)
        val v = src.videoStream
        val parts = ArrayList<String>(4)
        val h = SourcePicker.effectiveHeight(src)
        when {
            h >= 2000 -> parts.add("4K")
            h >= 1000 -> parts.add("1080p")
            h >= 700 -> parts.add("720p")
            h > 0 -> parts.add("${h}p")
        }
        when (SourcePicker.effectiveCodec(src)) {
            "hevc", "h265" -> parts.add("HEVC")
            "h264" -> parts.add("H.264")
            "mpeg2video" -> parts.add("MPEG-2")
            "vc1" -> parts.add("VC-1")
            "" -> Unit
            else -> v?.codec?.uppercase()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
        }
        if ((v?.bitDepth ?: 0) > 8) parts.add("${v?.bitDepth}bit")
        if (parts.isEmpty()) parts.add(src.name?.takeIf { it.isNotBlank() } ?: getString(R.string.detail_source_default))
        return parts.joinToString(" ")
    }

    private fun audioLabel(s: MediaStream, ordinal: Int = -1): String {
        val parts = ArrayList<String>(3)
        langLabel(s.language)?.let { parts.add(it) }
        s.codec?.uppercase()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
        when {
            s.channels >= 8 -> parts.add("7.1")
            s.channels >= 6 -> parts.add("5.1")
            s.channels >= 2 -> parts.add("2.0")
        }
        val text = parts.joinToString(" ")
        if (text.isNotEmpty()) {
            return if (ordinal >= 0) "${ordinal + 1}. $text" else text
        }
        return s.displayTitle?.takeIf { it.isNotBlank() } ?: getString(R.string.detail_audio_ordinal, ordinal + 1)
    }

    private fun subLabel(s: MediaStream): String {
        val parts = ArrayList<String>(3)
        langLabel(s.language)?.let { parts.add(it) }
        if (s.isExternal) {
            parts.add(getString(R.string.detail_external))
        } else {
            s.codec?.uppercase()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
        }
        val text = parts.joinToString(" ")
        return text.ifEmpty { s.displayTitle?.takeIf { it.isNotBlank() } ?: getString(R.string.detail_subtitle) }
    }

    private fun audioChipLabel(s: MediaStream?): String {
        if (s == null) return getString(R.string.common_auto)
        val parts = ArrayList<String>(2)
        langLabel(s.language)?.let { parts.add(it) }
        when {
            s.channels >= 8 -> parts.add("7.1")
            s.channels >= 6 -> parts.add("5.1")
            s.channels >= 2 -> parts.add("2.0")
        }
        return parts.joinToString(" ").ifEmpty { audioLabel(s) }
    }

    private fun subChipLabel(s: MediaStream?): String {
        if (s == null) return getString(R.string.common_close)
        val parts = listOfNotNull(
            langLabel(s.language),
            if (s.isExternal) getString(R.string.detail_external) else null,
        )
        return parts.joinToString(" ").ifEmpty { getString(R.string.detail_subtitle) }
    }

    private fun sizeLabel(src: MediaSource, runtimeTicks: Long): String {
        if (src.size > 0) return formatSize(src.size)
        val bitrate = src.bitrate.takeIf { it > 0 } ?: return ""
        val ticks = src.runTimeTicks.takeIf { it > 0 } ?: runtimeTicks
        if (ticks <= 0L) return ""
        val estimated = bitrate * (ticks / 10_000_000.0) / 8.0
        val text = formatSize(estimated.toLong())
        return if (text.isEmpty()) "" else "≈$text"
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1_073_741_824L -> String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576L -> String.format(Locale.US, "%.0f MB", bytes / 1_048_576.0)
        else -> ""
    }

    private fun langLabel(lang: String?): String? {
        val code = lang?.lowercase()?.substringBefore('-')?.take(3) ?: return null
        if (code.isEmpty()) return null
        return when (code) {
            "chi", "zho", "zh" -> getString(R.string.lang_zh)
            "eng" -> getString(R.string.lang_en)
            "jpn" -> getString(R.string.lang_ja)
            "kor" -> getString(R.string.lang_ko)
            "tha" -> getString(R.string.lang_th)
            "fra", "fre" -> getString(R.string.lang_fr)
            "deu", "ger" -> getString(R.string.lang_de)
            "spa" -> getString(R.string.lang_es_short)
            "rus" -> getString(R.string.lang_ru)
            "por" -> getString(R.string.lang_pt_short)
            "ita" -> getString(R.string.lang_it_short)
            "und" -> null
            else -> lang
        }
    }

    private fun refreshPlayButtons(it: BaseItem) {
        val pos = positionMs(it)
        btnPlay.text = playButtonText(pos)
        if (pos > RESTART_MIN_MS) btnRestart.show() else btnRestart.hide()
        if (isFinished(it) && nextEpisodeOf(it) != null) btnNext.show() else btnNext.hide()
    }

    private fun isFinished(it: BaseItem): Boolean {
        if (it.userData?.played == true) return true
        val local = App.repo.localPlayback(it.id)
        val total = (it.runTimeTicks ?: 0L).takeIf { it > 0L } ?: local?.second ?: 0L
        if (total <= 0L) return false
        val ticks = local?.first ?: it.userData?.playbackPositionTicks ?: 0L
        return ticks >= total * 95 / 100
    }

    private fun nextEpisodeOf(it: BaseItem): BaseItem? {
        if (!it.isEpisode) return null
        val index = episodeAdapter.indexOfId(it.id)
        if (index < 0) return null
        return episodeAdapter.itemAt(index + 1)
    }

    private fun playNext() {
        val cur = item ?: return
        val next = nextEpisodeOf(cur) ?: return
        openEpisode(next)
    }

    private fun loadEpisodes(it: BaseItem) {
        val seriesId = it.seriesId
        if (!it.isEpisode || seriesId.isNullOrEmpty()) {
            episodeBlock.hide()
            return
        }
        episodeBlock.show()

        App.repo.cachedEpisodes(seriesId)?.let { list ->
            applyEpisodes(list, it.id)
            return
        }

        tvEpisodeLabel.text = getString(R.string.detail_episodes)
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { App.repo.episodes(seriesId) }.getOrDefault(emptyList())
            }
            if (list.isEmpty()) {
                episodeBlock.hide()
                return@launch
            }
            applyEpisodes(list, it.id)
        }
    }

    private fun applyEpisodes(list: List<BaseItem>, currentId: String) {
        tvEpisodeLabel.text = getString(R.string.detail_episode_count, list.size)
        episodeAdapter.submit(list, currentId)
        applyLocalProgressToRow()
        item?.let { refreshPlayButtons(it) }
        if (!resolveCurrent()) scrollRowTo(currentId)
    }

    private fun openEpisode(ep: BaseItem, fromStart: Boolean = false) {
        val pos = if (fromStart) {
            0L
        } else {
            resumePositionMs(
                serverTicks = ep.userData?.playbackPositionTicks ?: 0L,
                localTicks = App.repo.localPosition(ep.id),
                totalTicks = ep.runTimeTicks ?: 0L,
            )
        }
        App.repo.setDetailEpisode(ep.seriesId ?: ep.id, ep.id)
        startActivity(
            PlayerActivity.intentFor(
                context = this,
                itemId = ep.id,
                title = episodeTitle(ep),
                startMs = pos,
                seriesId = ep.seriesId,
                seriesTitle = ep.seriesName,
                outroMs = outroFor(ep),
            )
        )
    }

    private fun onEpisodePicked(ep: BaseItem) {
        val pos = resumePositionMs(
            serverTicks = ep.userData?.playbackPositionTicks ?: 0L,
            localTicks = App.repo.localPosition(ep.id),
            totalTicks = ep.runTimeTicks ?: 0L,
        )
        if (pos > RESTART_MIN_MS) askResumeOrRestart(ep, pos) else openEpisode(ep)
    }

    private fun askResumeOrRestart(ep: BaseItem, pos: Long) {
        val view = layoutInflater.inflate(R.layout.dialog_episode_action, null)
        view.findViewById<TextView>(R.id.tvActionTitle).text = episodeTitle(ep)

        val total = ep.runTimeTicks?.ticksToMs() ?: 0L
        view.findViewById<TextView>(R.id.tvActionMeta).text = if (total > 0L) {
            getString(R.string.detail_watched_progress, formatDuration(pos), formatDuration(total))
        } else {
            getString(R.string.detail_watched, formatDuration(pos))
        }

        val dialog = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        dialog.setContentView(view)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.65f)
            setLayout(dp(560), ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val resume = view.findViewById<TextView>(R.id.btnResume)
        val restart = view.findViewById<TextView>(R.id.btnRestartAction)
        resume.tvFocusScale(1.04f)
        restart.tvFocusScale(1.04f)
        resume.setOnClickListener {
            dialog.dismiss()
            openEpisode(ep)
        }
        restart.setOnClickListener {
            dialog.dismiss()
            openEpisode(ep, fromStart = true)
        }

        dialog.show()
        resume.requestFocus()
    }

    private fun play(fromStart: Boolean = false) {
        val it = item ?: return
        val pos = positionMs(it)
        val total = it.runTimeTicks?.ticksToMs() ?: 0L

        val start = when {
            fromStart -> 0L
            total > 0L && pos >= total - 60_000L -> 0L
            else -> pos
        }

        App.repo.setDetailEpisode(it.seriesId ?: it.id, it.id)
        startActivity(
            PlayerActivity.intentFor(
                context = this,
                itemId = it.id,
                title = episodeTitle(it),
                startMs = start,
                mediaSourceId = currentSource()?.id,
                audioOrdinal = if (userPickedAudio) audioOrdinal else PlayerActivity.TRACK_AUTO,
                subtitleOrdinal = when {
                    !userPickedSub -> PlayerActivity.TRACK_AUTO
                    subOrdinal < 0 -> PlayerActivity.SUB_OFF
                    else -> subOrdinal
                },
                seriesId = it.seriesId,
                seriesTitle = it.seriesName,
                meta = metaLine(it),
                outroMs = outroStartMs(it),
            )
        )
    }

    private fun outroFor(ep: BaseItem): Long {
        val cur = item
        return if (cur != null && cur.id == ep.id) outroStartMs(cur) else outroStartMs(ep)
    }

    private fun outroStartMs(it: BaseItem): Long {
        val total = it.runTimeTicks?.ticksToMs() ?: 0L
        val chapter = it.chapters.orEmpty().firstOrNull { c -> isCreditsChapter(c, total) }
            ?: return 0L
        return chapter.startPositionTicks.ticksToMs().coerceAtLeast(0L)
    }

    private fun isCreditsChapter(chapter: ChapterInfo, totalMs: Long): Boolean {
        val start = chapter.startPositionTicks.ticksToMs()
        if (start <= 0L) return false
        if (totalMs > 0L && start < totalMs / 2) return false
        if (chapter.markerType.equals("CreditsStart", true)) return true
        val name = chapter.name.orEmpty().lowercase(Locale.US)
        if (name.isEmpty() || name.contains("opening")) return false
        return name.contains("片尾") || name.contains("结尾") ||
            name.contains("credits") || name.contains("outro")
    }

    private fun metaLine(item: BaseItem): String {
        val parts = mutableListOf<String>()
        item.productionYear?.takeIf { it > 0 }?.let { parts.add(it.toString()) }
        runtimeLabel(item.runTimeTicks?.ticksToMs() ?: 0L)
            .takeIf { it.isNotEmpty() }
            ?.let { parts.add(it) }
        return parts.joinToString(" · ")
    }
}
