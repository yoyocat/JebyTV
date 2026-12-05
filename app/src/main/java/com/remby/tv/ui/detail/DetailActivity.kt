package com.remby.tv.ui.detail

import android.app.Activity
import android.app.AlertDialog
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
import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.MediaStream
import com.remby.tv.api.model.UserData
import com.remby.tv.api.model.videoStream
import com.remby.tv.data.CodecLabel
import com.remby.tv.data.LangPrefs
import com.remby.tv.data.SourcePicker
import com.remby.tv.ui.common.displayProfile
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.setCardSize
import com.remby.tv.ui.common.setScaledTextSize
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
import java.util.Locale

/**
 * 详情页。
 *
 * 主角只有一个按钮：**开始播放**，进页面就聚焦在它身上。
 * 老人什么都不用选，按 OK 就走 —— 片源、音轨、字幕全部已经自动挑好了。
 *
 * 下面那三个小格子是给"想换一条"的人准备的，默认显示的就是自动选择的结果，
 * 不动它就还是按自动来（把选择权交回播放器的运行时判断，它比这里更准）。
 */
class DetailActivity : Activity() {

    companion object {
        private const val E_ID = "id"
        private const val E_NAME = "name"
        private const val E_OVERVIEW = "overview"
        private const val E_YEAR = "year"
        private const val E_RUNTIME = "runtime"
        private const val E_POSITION = "position"

        fun intentFor(context: Context, item: BaseItem): Intent =
            Intent(context, DetailActivity::class.java).apply {
                putExtra(E_ID, item.id)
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
    private lateinit var tvStatus: TextView
    private lateinit var tvPickVideo: TextView
    private lateinit var tvPickAudio: TextView
    private lateinit var tvPickSubtitle: TextView

    private var item: BaseItem? = null

    /** 服务器给的所有版本（同一个片子可能有好几个片源） */
    private var sources: List<MediaSource> = emptyList()

    /** 当前选中的版本下标 */
    private var sourceIdx = 0

    /** 当前选中的音轨序号（在 audioStreams 里的位置）；-1 = 没有 */
    private var audioOrdinal = -1

    /** 当前选中的字幕序号；-1 = 关闭 */
    private var subOrdinal = -1

    /**
     * 用户动过没有。
     *
     * 没动过就把选择权交回播放器（传 -1 让它按运行时轨道自己挑），
     * 因为服务器给的流顺序和播放器实际拿到的轨道顺序不一定完全对得上；
     * 动过了就必须按用户的来，哪怕对位有点偏差也得尊重他。
     */
    private var userPickedSource = false
    private var userPickedAudio = false
    private var userPickedSub = false

    /** 这次 onResume 之后有没有进过播放器，见 onResume() */
    private var playedSinceResume = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detail)

        ivPoster = findViewById(R.id.ivPoster)
        tvTitle = findViewById(R.id.tvTitle)
        tvMeta = findViewById(R.id.tvMeta)
        tvOverview = findViewById(R.id.tvOverview)
        btnPlay = findViewById(R.id.btnPlay)
        tvStatus = findViewById(R.id.tvStatus)
        tvPickVideo = findViewById(R.id.tvPickVideo)
        tvPickAudio = findViewById(R.id.tvPickAudio)
        tvPickSubtitle = findViewById(R.id.tvPickSubtitle)

        val scale = displayProfile().scale
        ivPoster.setCardSize(270, 405, scale)
        tvTitle.setScaledTextSize(38f, scale)

        btnPlay.tvFocusScale(1.05f)
        btnPlay.setOnClickListener { play() }
        tvPickVideo.setOnClickListener { pickSource() }
        tvPickAudio.setOnClickListener { pickAudio() }
        tvPickSubtitle.setOnClickListener { pickSubtitle() }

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

    override fun onResume() {
        super.onResume()
        // 从播放器回来：服务端进度已经变了。不重拉的话按钮还显示旧位置，
        // 再按一次"继续播放"会从旧位置起播 —— 刚看的十几分钟就白看了
        if (playedSinceResume) {
            playedSinceResume = false
            item?.let { refresh(it.id) }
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

        val poster = App.repo.server.posterUrl(it, App.detailPosterHeightPx)
        if (poster != null) {
            ivPoster.load(poster) { crossfade(false) }
        }

        tvTitle.text = it.displayName
        val runtimeMs = it.runTimeTicks?.ticksToMs() ?: 0L
        tvMeta.text = CodecLabel.metaLine(it, runtimeMs, App.sourcePreset.policy, App.linkMbps)
        tvOverview.text = it.overview?.trim()?.takeIf { s -> s.isNotEmpty() } ?: "暂无简介"

        btnPlay.text = playButtonText(positionMs(it))

        // 详情接口才带 MediaSources；列表里给的那条没有，所以这里补上之后再算选择器
        val srcs = it.mediaSources.orEmpty()
        if (srcs.isNotEmpty()) {
            sources = srcs
            if (!userPickedSource) {
                val best = SourcePicker.pick(
                    sources = srcs,
                    runtimeTicks = it.runTimeTicks ?: 0L,
                    linkMbps = App.linkMbps,
                    policy = App.sourcePreset.policy,
                )
                sourceIdx = srcs.indexOf(best).coerceAtLeast(0)
            }
        }
        // 拿不到片源信息也要刷一次：格子会显示"自动"并变成不可聚焦，
        // 不然它还是 XML 里那句干巴巴的"视频"，能聚焦却点不出东西
        refreshPickers()
    }

    private fun positionMs(it: BaseItem): Long =
        (it.userData?.playbackPositionTicks ?: 0L).ticksToMs()

    // ------------------------------------------------------------ 选择器

    private fun currentSource(): MediaSource? = sources.getOrNull(sourceIdx)

    /**
     * 按当前版本重算三个格子的显示。
     * 用户动过的那个保持不动 —— 重新加载详情不该把他刚选的音轨冲掉。
     */
    private fun refreshPickers() {
        val src = currentSource()
        val audios = SourcePicker.audioStreams(src)
        val subs = SourcePicker.subtitleStreams(src)

        // ---- 视频（版本）
        tvPickVideo.text = "视频：" + sourceLabel(src)
        val multiSource = sources.size > 1
        tvPickVideo.isFocusable = multiSource
        tvPickVideo.alpha = if (multiSource) 1f else 0.55f

        // ---- 音频
        if (!userPickedAudio) {
            audioOrdinal = when {
                audios.isEmpty() -> -1
                else -> audios.indexOfFirst { LangPrefs.isChineseStream(it) }.coerceAtLeast(0)
            }
        }
        val audio = audios.getOrNull(audioOrdinal)
        tvPickAudio.text = "音频：" + audioChipLabel(audio)
        val multiAudio = audios.size > 1
        tvPickAudio.isFocusable = multiAudio
        tvPickAudio.alpha = if (multiAudio) 1f else 0.55f

        // ---- 字幕
        if (!userPickedSub) {
            subOrdinal = autoSubtitleOrdinal(audios, subs)
        }
        val sub = subs.getOrNull(subOrdinal)
        tvPickSubtitle.text = "字幕：" + subChipLabel(sub)
        // 有字幕就能点（哪怕只有一条，也还有"关掉"这个选项）；
        // 一条都没有就别让它能聚焦 —— 点开一个只有"关闭"的列表纯属添堵
        val hasSubs = subs.isNotEmpty()
        tvPickSubtitle.isFocusable = hasSubs
        tvPickSubtitle.alpha = if (hasSubs) 1f else 0.55f
    }

    /**
     * 自动选字幕，规则和播放器里保持一致：
     *   音轨已经是中文 → 不开（中文片再叠中文字幕纯属碍事）
     *   音轨不是中文 → 有中文字幕就开
     *   设置里强制"一直开/一直关"时听设置的
     */
    private fun autoSubtitleOrdinal(audios: List<MediaStream>, subs: List<MediaStream>): Int {
        if (subs.isEmpty()) return -1
        val mode = App.session.subtitleMode
        if (mode == 2) return -1
        val audioCn = audios.getOrNull(audioOrdinal)?.let { LangPrefs.isChineseStream(it) } == true
        if (mode == 0 && audioCn) return -1
        val cn = subs.indexOfFirst { LangPrefs.isChineseStream(it) }
        return if (cn >= 0) cn else if (mode == 1) 0 else -1
    }

    private fun pickSource() {
        if (sources.size <= 1) return
        val labels = sources.mapIndexed { i, s ->
            val size = sizeLabel(s.size)
            "${i + 1}. ${sourceLabel(s)}" + if (size.isEmpty()) "" else " · $size"
        }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("选择片源")
            .setSingleChoiceItems(labels, sourceIdx) { d, which ->
                d.dismiss()
                sourceIdx = which
                userPickedSource = true
                // 换了版本，音轨和字幕是另一套，得重新自动挑
                userPickedAudio = false
                userPickedSub = false
                refreshPickers()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun pickAudio() {
        val audios = SourcePicker.audioStreams(currentSource())
        if (audios.size <= 1) return
        val labels = audios.mapIndexed { i, s -> audioLabel(s, i) }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("选择音轨")
            .setSingleChoiceItems(labels, audioOrdinal) { d, which ->
                d.dismiss()
                audioOrdinal = which
                userPickedAudio = true
                // 音轨变了，字幕该不该自动开也跟着变
                userPickedSub = false
                refreshPickers()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun pickSubtitle() {
        val subs = SourcePicker.subtitleStreams(currentSource())
        if (subs.isEmpty()) return
        val labels = ArrayList<String>(subs.size + 1)
        labels.add("关闭")
        subs.forEach { labels.add(subLabel(it)) }
        // 列表第 0 项是"关闭"，往后依次对应 subOrdinal
        val checked = if (subOrdinal < 0) 0 else subOrdinal + 1
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("选择字幕")
            .setSingleChoiceItems(labels.toTypedArray(), checked) { d, which ->
                d.dismiss()
                subOrdinal = which - 1
                userPickedSub = true
                refreshPickers()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ------------------------------------------------------------ 文案

    private fun sourceLabel(src: MediaSource?): String {
        if (src == null) return "自动"
        val v = src.videoStream
        val parts = ArrayList<String>(4)
        if (v != null) {
            // 分档看**等效高度**，不能直接看 height：宽银幕片源上下裁过黑边，
            // 3840×1776 会被判成 1080p、1920×888 被判成 720p，
            // 用户看到的版本名整整错一档 —— 选"1080p"其实拿到的是 4K 那个。
            val h = v.effectiveHeight
            when {
                h >= 2000 -> parts.add("4K")
                h >= 1000 -> parts.add("1080p")
                h >= 700 -> parts.add("720p")
                v.height > 0 -> parts.add("${v.height}p")
            }
            when (v.codecLower) {
                "hevc", "h265" -> parts.add("HEVC")
                "h264" -> parts.add("H.264")
                "mpeg2video" -> parts.add("MPEG-2")
                "vc1" -> parts.add("VC-1")
                else -> v.codec?.uppercase()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
            }
            if (v.bitDepth > 8) parts.add("${v.bitDepth}bit")
        }
        if (parts.isEmpty()) parts.add(src.name?.takeIf { it.isNotBlank() } ?: "默认片源")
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
        return s.displayTitle?.takeIf { it.isNotBlank() } ?: "音轨 ${ordinal + 1}"
    }

    private fun subLabel(s: MediaStream): String {
        val parts = ArrayList<String>(3)
        langLabel(s.language)?.let { parts.add(it) }
        if (s.isExternal) parts.add("外挂")
        s.codec?.uppercase()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
        val text = parts.joinToString(" ")
        return text.ifEmpty { s.displayTitle?.takeIf { it.isNotBlank() } ?: "字幕" }
    }

    /*
     * 胶囊上的字必须比弹窗里短。
     *
     * 三颗胶囊挤在同一行，一行只有 550dp 左右："中文 EAC3 5.1" + "中文 SUBRIP"
     * 这种长度加起来就顶出去了，最后那颗会被 LinearLayout 压成"字幕：中文 SU…"。
     * 胶囊只要让人一眼看出"是中文的、是 5.1 的"就够了，编码格式（EAC3/SUBRIP）
     * 是弹窗里才需要的信息。
     */

    private fun audioChipLabel(s: MediaStream?): String {
        if (s == null) return "自动"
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
        if (s == null) return "关闭"
        val parts = listOfNotNull(langLabel(s.language), if (s.isExternal) "外挂" else null)
        return parts.joinToString(" ").ifEmpty { "字幕" }
    }

    /**
     * 文件大小。跟 remby（PC 端）的写法保持一致：
     * 上 G 的留一位小数，上 M 的取整，更小的就不显示 —— 几 KB 的"0 MB"只会碍眼。
     */
    private fun sizeLabel(bytes: Long): String = when {
        bytes >= 1_073_741_824L -> String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576L -> String.format(Locale.US, "%.0f MB", bytes / 1_048_576.0)
        else -> ""
    }

    /** Emby 给的是 ISO 639-1/2 代码，老人看不懂，翻成中文 */
    private fun langLabel(lang: String?): String? {
        val code = lang?.lowercase()?.substringBefore('-')?.take(3) ?: return null
        if (code.isEmpty()) return null
        return when (code) {
            "chi", "zho", "zh" -> "中文"
            "eng" -> "英语"
            "jpn" -> "日语"
            "kor" -> "韩语"
            "tha" -> "泰语"
            "fra", "fre" -> "法语"
            "deu", "ger" -> "德语"
            "spa" -> "西语"
            "rus" -> "俄语"
            "por" -> "葡语"
            "ita" -> "意语"
            "und" -> null
            else -> lang
        }
    }

    // ------------------------------------------------------------ 播放

    private fun play() {
        val it = item ?: return
        val pos = positionMs(it)
        val total = it.runTimeTicks?.ticksToMs() ?: 0L

        // 已经看到最后 1 分钟，就当看完了，从头开始
        val start = if (total > 0L && pos >= total - 60_000L) 0L else pos

        playedSinceResume = true
        startActivity(
            PlayerActivity.intentFor(
                context = this,
                itemId = it.id,
                title = it.displayName,
                startMs = start,
                // 用户没手动选过时，currentSource() 就是上面 SourcePicker 挑出来的
                // 那条 —— 必须传下去。传 null 会让播放器退回 PlaybackInfo 的
                // 第一条（通常是 4K 版），等于把自动选源的结果丢掉。
                mediaSourceId = currentSource()?.id,
                audioOrdinal = if (userPickedAudio) audioOrdinal else PlayerActivity.TRACK_AUTO,
                subtitleOrdinal = when {
                    !userPickedSub -> PlayerActivity.TRACK_AUTO
                    subOrdinal < 0 -> PlayerActivity.SUB_OFF
                    else -> subOrdinal
                },
            )
        )
    }
}
