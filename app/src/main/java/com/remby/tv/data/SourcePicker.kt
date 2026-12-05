package com.remby.tv.data

import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.MediaStream
import com.remby.tv.api.model.audioStream
import com.remby.tv.api.model.videoStream
import com.remby.tv.settings.SourcePolicy

/**
 * 自动选源 + 可播性判断。
 *
 * 设计原则 #5：**用户永远不做选择**。
 * 老人不需要知道什么是 HEVC、什么是 DTS，他只需要按一个键就能看。
 * 所以"选哪个版本"这件事必须在本地静默算完。
 */
object SourcePicker {

    /** FFmpeg 软解能兜住的视频编码 */
    private val FFMPEG_VIDEO = setOf(
        "h264", "hevc", "h265", "mpeg2video", "mpeg4", "mpeg1video",
        "vc1", "av1", "vp9", "vp8", "wmv3", "msmpeg4v3", "theora", "rv40", "flv1",
    )

    /**
     * 打分：分越高越适合这台电视。
     *
     * 顺序是有讲究的（方案第 5 节）：
     *   1. 编码（能不能解）
     *   2. 分辨率（20Mbps 带宽 + S905 硬解上限）
     *   3. 位深
     *   4. 音轨（21% 是 DTS，必须软解，软解有 CPU 代价）
     *   5. 码率（超过 12Mbps 开始扣分，20Mbps 是实测天花板）
     */
    fun score(
        src: MediaSource,
        runtimeTicks: Long,
        linkMbps: Double? = null,
        policy: SourcePolicy = SourcePolicy.BALANCED,
    ): Int {
        val streams = src.mediaStreams
        if (streams.isNullOrEmpty()) return -200          // 没探测到流信息，最后再考虑

        val v = src.videoStream
        val a = preferredAudioStream(src)

        var s = 100

        // 视频编码
        s -= when (v?.codecLower) {
            "h264", "mpeg2video" -> 0
            "hevc", "h265" -> 4
            null -> 30                                     // 没有视频流信息，谨慎
            else -> 150                                    // av1/vp9/wmv3 → 只能软解
        }

        // 分辨率。按**等效高度**算：宽银幕片源上下裁过边，3840×1776 直接拿
        // height 去比 1600 只差一点，再宽一点（3840×1600）就完全不算 4K 了，
        // 而这台电视的瓶颈是解码和带宽，跟画幅比例无关。
        val h = v?.effectiveHeight ?: 0
        s -= when {
            h > policy.largeHeightThreshold -> policy.largePenalty
            h > policy.fhdHeightThreshold -> policy.fhdPenalty
            else -> 0
        }
        if (h > policy.largeHeightThreshold) s += policy.largeBonus

        // 位深
        if ((v?.bitDepth ?: 0) > 8) s -= 8

        // 音轨：DTS/TrueHD 电视没有解码器，必须软解
        s -= when (a?.codecLower) {
            "dts", "mlp" -> 14
            "truehd" -> if ((a?.channels ?: 0) > 6) 22 else 14
            else -> 0
        }

        // 码率上限。正常情况下走预设里的固定上限（12Mbps / SPEED 的 8Mbps）；
        // 只有真拿到了**链路容量**读数时才会用读数收紧（见 SourcePolicy.useLinkProbe）。
        // 注意别把播放器的下载速率塞进来 —— 那个数被当前片源码率卡住，
        // 当上限用会形成"越选越低"的自我强化。
        val mbps = mbps(src, runtimeTicks)
        val cap = if (policy.useLinkProbe && linkMbps != null) {
            minOf(linkMbps, policy.maxCapMbps)
        } else {
            policy.bitrateCapMbps
        }
        if (mbps > cap) s -= ((mbps - cap) * policy.bitratePenaltyPerMbps).toInt()

        // 容器：mp4 起播更快（moov 前置的情况多）
        if (src.container?.lowercase() == "mp4") s += 2

        // 面板明确支持直连的加分
        if (src.supportsDirectPlay) s += policy.directPlayBonus

        return s
    }

    fun mbps(src: MediaSource, runtimeTicks: Long): Double {
        val ticks = if (src.runTimeTicks > 0) src.runTimeTicks else runtimeTicks
        if (ticks <= 0L || src.size <= 0L) return 0.0
        val seconds = ticks / 10_000_000.0
        return src.size * 8.0 / seconds / 1_000_000.0
    }

    /** 从多个版本里挑一个最稳的 */
    fun pick(
        sources: List<MediaSource>?,
        runtimeTicks: Long,
        linkMbps: Double? = null,
        policy: SourcePolicy = SourcePolicy.BALANCED,
    ): MediaSource? {
        if (sources.isNullOrEmpty()) return null
        val usable = sources.filter { !it.directStreamUrl.isNullOrEmpty() || it.supportsDirectPlay }
        val pool = if (usable.isNotEmpty()) usable else sources
        return pool.maxByOrNull { score(it, runtimeTicks, linkMbps, policy) }
    }

    /**
     * 这一条能不能播。
     * 只有"明显放不出来"才隐藏 —— 误杀比漏放更让老人困惑。
     * 判断依据全部来自实测：S905 硬解上限、20.3Mbps 带宽。
     */
    fun likelyPlayable(item: BaseItem): Boolean {
        val srcs = item.mediaSources
        if (srcs.isNullOrEmpty()) return true              // 没信息就别拦
        return srcs.any { src ->
            val v = src.videoStream ?: return@any true     // 没有视频流信息 → 放行
            val codecOk = v.codecLower.isEmpty() || v.codecLower in FFMPEG_VIDEO
            val depthOk = v.bitDepth <= 10
            val sizeOk = v.height <= 2200
            val bw = mbps(src, item.runTimeTicks ?: 0L)
            val bwOk = bw <= 0.0 || bw <= 26.0
            codecOk && depthOk && sizeOk && bwOk
        }
    }

    /** 这条音轨必须走 FFmpeg 软解吗 */
    fun audioNeedsFfmpeg(codec: String?): Boolean = when (codec?.lowercase()) {
        "aac", "mp3", "flac", "opus", "vorbis", "ac3", "eac3", "pcm_s16le", "pcm_s24le" -> false
        "dts", "truehd", "mlp" -> true
        null -> false
        else -> true
    }

    /** 这条视频必须走 FFmpeg 软解吗（S905 硬解：h264 / hevc 8~10bit / mpeg2） */
    fun videoNeedsFfmpeg(v: MediaStream?): Boolean {
        if (v == null) return false
        return when (v.codecLower) {
            "h264", "mpeg2video" -> false
            "hevc", "h265" -> v.bitDepth > 10 || v.height > 2200
            else -> true
        }
    }

    // ---------------------------------------------------------- 音轨 / 字幕

    fun audioStreams(src: MediaSource?): List<MediaStream> =
        src?.mediaStreams?.filter { it.isAudio }.orEmpty()

    fun subtitleStreams(src: MediaSource?): List<MediaStream> =
        src?.mediaStreams?.filter { it.isSubtitle }.orEmpty()

    /** 中文音轨在这条源的音频列表里排第几（-1 = 没有） */
    fun chineseAudioPosition(src: MediaSource?): Int =
        audioStreams(src).indexOfFirst { LangPrefs.isChineseStream(it) }

    fun chineseAudioStream(src: MediaSource?): MediaStream? =
        audioStreams(src).firstOrNull { LangPrefs.isChineseStream(it) }

    fun chineseSubtitleStream(src: MediaSource?): MediaStream? =
        subtitleStreams(src).firstOrNull { LangPrefs.isChineseStream(it) }

    /**
     * 真正会被播放的那条音轨。
     *
     * 选源打分必须按它算，不能按"第一条音频"算 ——
     * 007 那批片子是 English DTS-HD 打头、Chinese AC3 在后，
     * 按第一条算会把一部能硬解 AC3 的片子误判成"要软解 DTS-HD"。
     */
    fun preferredAudioStream(src: MediaSource?): MediaStream? =
        chineseAudioStream(src) ?: src?.audioStream
}
