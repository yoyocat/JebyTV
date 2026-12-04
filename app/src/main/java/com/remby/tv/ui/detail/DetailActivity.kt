package com.remby.tv.ui.detail

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.widget.ImageView
import android.widget.TextView
import coil.load
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.UserData
import com.remby.tv.data.CodecLabel
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.tvFocusScale
import com.remby.tv.ui.player.PlayerActivity
import com.remby.tv.util.playButtonText
import com.remby.tv.util.ticksToMs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 详情页。只有一个按钮 —— 老人不需要做第二个决定。
 * 没有"选版本"、没有"选音轨"、没有"选字幕"。
 */
class DetailActivity : Activity() {

    companion object {
        private const val E_ID = "id"
        private const val E_NAME = "name"
        private const val E_OVERVIEW = "overview"
        private const val E_YEAR = "year"
        private const val E_RUNTIME = "runtime"
        private const val E_POSITION = "position"
        private const val E_POSTER = "poster"

        fun intentFor(context: Context, item: BaseItem): Intent =
            Intent(context, DetailActivity::class.java).apply {
                putExtra(E_ID, item.id)
                putExtra(E_NAME, item.displayName)
                putExtra(E_OVERVIEW, item.overview)
                putExtra(E_YEAR, item.productionYear ?: 0)
                putExtra(E_RUNTIME, item.runTimeTicks ?: 0L)
                putExtra(E_POSITION, item.userData?.playbackPositionTicks ?: 0L)
                putExtra(E_POSTER, App.repo.client.posterUrl(item))
            }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var ivPoster: ImageView
    private lateinit var tvTitle: TextView
    private lateinit var tvMeta: TextView
    private lateinit var tvOverview: TextView
    private lateinit var btnPlay: TextView
    private lateinit var tvStatus: TextView

    private var item: BaseItem? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detail)

        ivPoster = findViewById(R.id.ivPoster)
        tvTitle = findViewById(R.id.tvTitle)
        tvMeta = findViewById(R.id.tvMeta)
        tvOverview = findViewById(R.id.tvOverview)
        btnPlay = findViewById(R.id.btnPlay)
        tvStatus = findViewById(R.id.tvStatus)

        btnPlay.tvFocusScale(1.05f)
        btnPlay.setOnClickListener { play() }

        val fromIntent = itemFromIntent()
        if (fromIntent == null) {
            tvStatus.text = "内容不存在"
            tvStatus.show()
            return
        }
        bind(fromIntent)
        btnPlay.requestFocus()
        refresh(fromIntent.id)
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

    // ------------------------------------------------------------ 数据

    private fun itemFromIntent(): BaseItem? {
        val id = intent?.getStringExtra(E_ID) ?: return null
        return BaseItem(
            id = id,
            name = intent.getStringExtra(E_NAME).orEmpty(),
            type = "Movie",
            overview = intent.getStringExtra(E_OVERVIEW),
            productionYear = intent.getIntExtra(E_YEAR, 0).takeIf { it > 1900 },
            runTimeTicks = intent.getLongExtra(E_RUNTIME, 0L),
            userData = UserData(
                playbackPositionTicks = intent.getLongExtra(E_POSITION, 0L),
            ),
        )
    }

    /** 补全简介、真实进度、真实画质。失败就用 intent 里的数据继续，不打断用户 */
    private fun refresh(itemId: String) {
        scope.launch {
            try {
                val fresh = withContext(Dispatchers.IO) { App.repo.loadItem(itemId) }
                bind(fresh)
            } catch (_: Throwable) {
                // 静默：海报和标题已经在了
            }
        }
    }

    private fun bind(it: BaseItem) {
        item = it

        val poster = App.repo.client.posterUrl(it, 720)
        if (poster != null) {
            ivPoster.load(poster) { crossfade(false) }
        }

        tvTitle.text = it.displayName
        val runtimeMs = it.runTimeTicks?.ticksToMs() ?: 0L
        tvMeta.text = CodecLabel.metaLine(it, runtimeMs)
        tvOverview.text = it.overview?.trim()?.takeIf { s -> s.isNotEmpty() } ?: "暂无简介"

        btnPlay.text = playButtonText(positionMs(it))
    }

    private fun positionMs(it: BaseItem): Long =
        (it.userData?.playbackPositionTicks ?: 0L).ticksToMs()

    // ------------------------------------------------------------ 播放

    private fun play() {
        val it = item ?: return
        val pos = positionMs(it)
        val total = it.runTimeTicks?.ticksToMs() ?: 0L

        // 已经看到最后 1 分钟，就当看完了，从头开始
        val start = if (total > 0L && pos >= total - 60_000L) 0L else pos

        startActivity(PlayerActivity.intentFor(this, it.id, it.displayName, start))
    }
}
