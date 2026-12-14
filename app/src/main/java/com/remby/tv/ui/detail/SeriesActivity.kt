package com.remby.tv.ui.detail

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.ChapterInfo
import com.remby.tv.ui.common.displayProfile
import com.remby.tv.ui.common.dp
import com.remby.tv.ui.common.doOnceAfterLayout
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.setScaledTextSize
import com.remby.tv.ui.common.setWidthDp
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.tvFocusScale
import com.remby.tv.ui.player.PlayerActivity
import com.remby.tv.util.episodeNumberLabel
import com.remby.tv.util.episodeTitle
import com.remby.tv.util.resumePositionMs
import com.remby.tv.util.ticksToMs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class SeriesActivity : Activity() {

    companion object {
        private const val E_ID = "seriesId"
        private const val E_NAME = "name"
        private const val E_TAG = "tag"
        private const val E_EPISODE = "episodeId"
        private const val S_FOCUS = "focusedEpisode"

        private const val RESTART_MIN_MS = 30_000L

        fun intentFor(
            context: Context,
            seriesId: String,
            name: String?,
            tag: String?,
            episodeId: String?,
        ): Intent = Intent(context, SeriesActivity::class.java).apply {
            putExtra(E_ID, seriesId)
            putExtra(E_NAME, name)
            putExtra(E_TAG, tag)
            putExtra(E_EPISODE, episodeId)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var ivPoster: ImageView
    private lateinit var posterColumn: ViewGroup
    private lateinit var tvTitle: TextView
    private lateinit var tvMeta: TextView
    private lateinit var tvOverview: TextView
    private lateinit var btnPlay: TextView
    private lateinit var btnRestart: TextView
    private lateinit var tvEpisodeLabel: TextView
    private lateinit var rvEpisodes: RecyclerView
    private lateinit var tvStatus: TextView

    private lateinit var episodeAdapter: SeriesEpisodeAdapter

    private var seriesId: String = ""
    private var seriesTitle: String = ""
    private var seriesTag: String? = null
    private var startEpisodeId: String? = null

    private var series: BaseItem? = null
    private var episodes: List<BaseItem> = emptyList()
    private var focusedEpisodeId: String? = null
    private var returnFocusId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_series)

        seriesId = intent?.getStringExtra(E_ID).orEmpty()
        seriesTitle = intent?.getStringExtra(E_NAME).orEmpty()
        seriesTag = intent?.getStringExtra(E_TAG)
        startEpisodeId = intent?.getStringExtra(E_EPISODE)
        returnFocusId = savedInstanceState?.getString(S_FOCUS)
        if (seriesId.isEmpty()) {
            finish()
            return
        }

        ivPoster = findViewById(R.id.ivPoster)
        posterColumn = findViewById(R.id.llPosterColumn)
        tvTitle = findViewById(R.id.tvTitle)
        tvMeta = findViewById(R.id.tvMeta)
        tvOverview = findViewById(R.id.tvOverview)
        btnPlay = findViewById(R.id.btnPlay)
        btnRestart = findViewById(R.id.btnRestart)
        tvEpisodeLabel = findViewById(R.id.tvEpisodeLabel)
        rvEpisodes = findViewById(R.id.rvEpisodes)
        tvStatus = findViewById(R.id.tvStatus)

        val scale = displayProfile().scale
        ivPoster.setWidthDp(270, scale)
        tvTitle.setScaledTextSize(30f, scale)
        tvMeta.setScaledTextSize(19f, scale)
        tvOverview.setScaledTextSize(18f, scale)
        tvEpisodeLabel.setScaledTextSize(17f, scale)

        episodeAdapter = SeriesEpisodeAdapter(
            onClick = { playEpisode(it, fromStart = false) },
            onFocus = { focusedEpisodeId = it },
        )
        rvEpisodes.layoutManager = GridLayoutManager(this, gridSpan(scale))
        rvEpisodes.adapter = episodeAdapter
        rvEpisodes.itemAnimator = null

        btnPlay.tvFocusScale(1.05f)
        btnPlay.setOnClickListener { targetEpisode()?.let { playEpisode(it, fromStart = false) } }
        btnRestart.tvFocusScale(1.05f)
        btnRestart.setOnClickListener { targetEpisode()?.let { playEpisode(it, fromStart = true) } }
        downToEpisode(btnPlay)
        downToEpisode(btnRestart)

        bindStub()
        btnPlay.doOnceAfterLayout { if (!btnPlay.isFocused) btnPlay.requestFocus() }
        rvEpisodes.doOnceAfterLayout { alignGridRows() }
        load()
    }

    override fun onResume() {
        super.onResume()
        if (episodes.isEmpty()) return
        applyLocalProgress()
        refreshPlayButton()
        restoreEpisodeFocus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        focusedEpisodeId?.let { outState.putString(S_FOCUS, it) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun gridSpan(scale: Float): Int {
        val cell = dp((96 * scale).toInt()).coerceAtLeast(1)
        val used = dp(72) + dp((270 * scale).toInt()) + dp((40 * scale).toInt())
        val available = resources.displayMetrics.widthPixels - used
        return (available / cell).coerceIn(3, 16)
    }

    private fun alignGridRows() {
        val wrapper = rvEpisodes.parent as? ViewGroup ?: return
        if (wrapper.height <= 0) return
        val wrapperLp = wrapper.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val first = rvEpisodes.getChildAt(0)
        val pitch = if (first != null) {
            val lp = first.layoutParams as? ViewGroup.MarginLayoutParams
            first.height + (lp?.topMargin ?: 0) + (lp?.bottomMargin ?: 0)
        } else {
            dp(72)
        }
        if (pitch <= 0) return
        val content = wrapper.height - rvEpisodes.paddingTop - rvEpisodes.paddingBottom
        if (content < pitch) return
        val slack = content % pitch
        if (slack > 0) {
            wrapperLp.bottomMargin += slack
            wrapper.layoutParams = wrapperLp
        }
        val columnLp = posterColumn.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val target = wrapperLp.bottomMargin + rvEpisodes.paddingBottom
        if (columnLp.bottomMargin != target) {
            columnLp.bottomMargin = target
            posterColumn.layoutParams = columnLp
        }
    }

    private fun bindStub() {
        tvTitle.text = seriesTitle
        val stub = BaseItem(
            id = seriesId,
            name = seriesTitle,
            type = "Series",
            imageTags = seriesTag?.takeIf { it.isNotEmpty() }?.let { mapOf("Primary" to it) },
        )
        bindPoster(stub)
    }

    private fun bindPoster(item: BaseItem) {
        val url = App.repo.server.posterUrl(item, App.detailPosterHeightPx)
        if (url != null) {
            ivPoster.load(url) { crossfade(false) }
        } else {
            ivPoster.setImageDrawable(null)
        }
    }

    private fun bindHeader(item: BaseItem) {
        series = item
        if (item.name.isNotBlank()) tvTitle.text = item.name
        bindPoster(item)
        tvOverview.text = item.overview?.trim()?.takeIf { it.isNotEmpty() }
            ?: getString(R.string.detail_no_overview)
    }

    private fun bindMeta() {
        val parts = ArrayList<String>(2)
        series?.productionYear?.takeIf { it > 1900 }?.let { parts.add(it.toString()) }
        val seasons = episodes.mapNotNull { it.parentIndexNumber }.distinct().size
        if (seasons > 1) parts.add(getString(R.string.series_season_count, seasons))
        tvMeta.text = parts.joinToString(" · ")
    }

    private fun load() {
        val sid = seriesId
        tvStatus.text = getString(R.string.common_loading)
        tvStatus.show()

        scope.launch {
            val detail = withContext(Dispatchers.IO) {
                runCatching { App.repo.loadItem(sid) }.getOrNull()
            }
            detail?.let { bindHeader(it) }

            val fetched = withContext(Dispatchers.IO) {
                runCatching { App.repo.episodes(sid) }
            }
            val list = fetched.getOrNull().orEmpty()
            if (list.isEmpty()) {
                tvStatus.text = getString(
                    if (fetched.isFailure) R.string.home_network_slow else R.string.series_no_episodes,
                )
                tvStatus.show()
                tvEpisodeLabel.hide()
                return@launch
            }

            tvStatus.hide()
            episodes = list
            episodeAdapter.submit(list)
            applyLocalProgress()
            bindMeta()
            tvEpisodeLabel.text = getString(R.string.detail_episode_count, list.size)
            tvEpisodeLabel.show()
            refreshPlayButton()
            rvEpisodes.doOnceAfterLayout {
                alignGridRows()
                scrollToStart()
            }
            if (returnFocusId != null) rvEpisodes.doOnceAfterLayout { restoreEpisodeFocus() }
        }
    }

    private fun applyLocalProgress() {
        for (ep in episodes) {
            val (ticks, duration) = App.repo.localPlayback(ep.id) ?: continue
            episodeAdapter.applyPosition(ep.id, ticks, duration)
        }
    }

    private fun progressMs(ep: BaseItem): Long = resumePositionMs(
        serverTicks = ep.userData?.playbackPositionTicks ?: 0L,
        localTicks = App.repo.localPosition(ep.id),
        totalTicks = ep.runTimeTicks ?: 0L,
    )

    private fun isFinished(ep: BaseItem): Boolean {
        if (ep.userData?.played == true) return true
        val local = App.repo.localPlayback(ep.id)
        val total = (ep.runTimeTicks ?: 0L).takeIf { it > 0L } ?: local?.second ?: 0L
        if (total <= 0L) return false
        val ticks = local?.first ?: ep.userData?.playbackPositionTicks ?: 0L
        return ticks >= total * 95 / 100
    }

    private fun targetEpisode(): BaseItem? {
        if (episodes.isEmpty()) return null
        episodes.firstOrNull { it.id == startEpisodeId }?.let { if (!isFinished(it)) return it }
        episodes.firstOrNull { progressMs(it) > RESTART_MIN_MS }?.let { return it }
        return episodes.firstOrNull { it.userData?.played != true } ?: episodes.firstOrNull()
    }

    private fun episodeLabel(ep: BaseItem): String =
        episodeNumberLabel(ep).ifEmpty { ep.name }

    private fun refreshPlayButton() {
        val ep = targetEpisode()
        if (ep == null) {
            btnPlay.hide()
            btnRestart.hide()
            return
        }
        val label = episodeLabel(ep)
        val pos = progressMs(ep)
        btnPlay.text = if (pos > RESTART_MIN_MS) {
            getString(R.string.play_continue, label)
        } else {
            getString(R.string.series_play_ep, label)
        }
        btnPlay.show()
        if (pos > RESTART_MIN_MS) btnRestart.show() else btnRestart.hide()
    }

    private fun scrollToStart() {
        val target = episodes.firstOrNull { it.id == startEpisodeId } ?: targetEpisode() ?: return
        val index = episodes.indexOf(target)
        if (index < 0) return
        rvEpisodes.doOnceAfterLayout { scrollRowIntoView(index) }
    }

    private fun downToEpisode(v: View) {
        v.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            if (keyCode != KeyEvent.KEYCODE_DPAD_DOWN) return@setOnKeyListener false
            focusTargetEpisode()
        }
    }

    private fun focusTargetEpisode(): Boolean {
        val pos = episodeAdapter.indexOfId(targetEpisode()?.id)
        if (pos < 0) return false
        focusEpisodeAt(pos)
        return true
    }

    private fun restoreEpisodeFocus() {
        val id = returnFocusId ?: return
        returnFocusId = null
        val pos = episodeAdapter.indexOfId(id)
        if (pos >= 0) focusEpisodeAt(pos)
    }

    private fun focusEpisodeAt(pos: Int) {
        scrollRowIntoView(pos)
        rvEpisodes.post {
            val lm = rvEpisodes.layoutManager as? GridLayoutManager ?: return@post
            lm.findViewByPosition(pos)?.requestFocus()
        }
    }

    private fun scrollRowIntoView(index: Int) {
        val lm = rvEpisodes.layoutManager as? GridLayoutManager ?: return
        val first = rvEpisodes.getChildAt(0) ?: return
        val lp = first.layoutParams as? ViewGroup.MarginLayoutParams
        val pitch = first.height + (lp?.topMargin ?: 0) + (lp?.bottomMargin ?: 0)
        if (pitch <= 0) return
        val viewport = rvEpisodes.height - rvEpisodes.paddingTop - rvEpisodes.paddingBottom
        val top = (index / lm.spanCount) * pitch
        val scrolled = rvEpisodes.computeVerticalScrollOffset()
        val delta = when {
            top < scrolled -> top - scrolled
            top + pitch > scrolled + viewport -> top + pitch - scrolled - viewport
            else -> 0
        }
        if (delta != 0) rvEpisodes.scrollBy(0, delta)
    }

    private fun playEpisode(ep: BaseItem, fromStart: Boolean) {
        val start = if (fromStart) 0L else progressMs(ep)
        returnFocusId = ep.id
        App.repo.setDetailEpisode(seriesId, ep.id)
        startActivity(
            PlayerActivity.intentFor(
                context = this,
                itemId = ep.id,
                title = episodeTitle(ep),
                startMs = start,
                seriesId = seriesId,
                seriesTitle = series?.name ?: seriesTitle,
                outroMs = outroStartMs(ep),
            ),
        )
    }

    private fun outroStartMs(ep: BaseItem): Long {
        val total = ep.runTimeTicks?.ticksToMs() ?: 0L
        val chapter = ep.chapters.orEmpty().firstOrNull { c -> isCreditsChapter(c, total) }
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
}
