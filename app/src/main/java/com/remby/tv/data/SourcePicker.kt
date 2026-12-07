package com.remby.tv.data

import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.MediaStream
import com.remby.tv.api.model.audioStream
import com.remby.tv.api.model.videoStream
import com.remby.tv.settings.SourcePolicy

object SourcePicker {

    private val FFMPEG_VIDEO = setOf(
        "h264", "hevc", "h265", "mpeg2video", "mpeg4", "mpeg1video",
        "vc1", "av1", "vp9", "vp8", "wmv3", "msmpeg4v3", "theora", "rv40", "flv1",
    )

    fun score(
        src: MediaSource,
        runtimeTicks: Long,
        linkMbps: Double? = null,
        policy: SourcePolicy = SourcePolicy.BALANCED,
    ): Int {
        val streams = src.mediaStreams
        if (streams.isNullOrEmpty()) return -200

        val v = src.videoStream
        val a = src.audioStream

        var s = 100

        s -= when (v?.codecLower) {
            "h264", "mpeg2video" -> 0
            "hevc", "h265" -> 4
            null -> 30
            else -> 150
        }

        val h = v?.effectiveHeight ?: 0
        s -= when {
            h > policy.largeHeightThreshold -> policy.largePenalty
            h > policy.fhdHeightThreshold -> policy.fhdPenalty
            else -> 0
        }
        if (h > policy.largeHeightThreshold) s += policy.largeBonus

        if ((v?.bitDepth ?: 0) > 8) s -= 8

        s -= when (a?.codecLower) {
            "dts", "mlp" -> 14
            "truehd" -> if ((a?.channels ?: 0) > 6) 22 else 14
            else -> 0
        }

        val mbps = mbps(src, runtimeTicks)
        val cap = if (policy.useLinkProbe && linkMbps != null) {
            minOf(linkMbps, policy.maxCapMbps)
        } else {
            policy.bitrateCapMbps
        }
        if (mbps > cap) s -= ((mbps - cap) * policy.bitratePenaltyPerMbps).toInt()

        if (src.container?.lowercase() == "mp4") s += 2

        if (src.supportsDirectPlay) s += policy.directPlayBonus

        return s
    }

    fun mbps(src: MediaSource, runtimeTicks: Long): Double {
        val ticks = if (src.runTimeTicks > 0) src.runTimeTicks else runtimeTicks
        if (ticks <= 0L || src.size <= 0L) return 0.0
        val seconds = ticks / 10_000_000.0
        return src.size * 8.0 / seconds / 1_000_000.0
    }

    fun pick(
        sources: List<MediaSource>?,
        runtimeTicks: Long,
        linkMbps: Double? = null,
        policy: SourcePolicy = SourcePolicy.BALANCED,
        exclude: Set<String> = emptySet(),
    ): MediaSource? {
        if (sources.isNullOrEmpty()) return null
        val remaining = if (exclude.isEmpty()) sources else sources.filterNot { it.id in exclude }
        val base = if (remaining.isNotEmpty()) remaining else sources
        val usable = base.filter { !it.directStreamUrl.isNullOrEmpty() || it.supportsDirectPlay }
        val pool = if (usable.isNotEmpty()) usable else base
        return pool.maxByOrNull { score(it, runtimeTicks, linkMbps, policy) }
    }

    fun likelyPlayable(item: BaseItem): Boolean {
        val srcs = item.mediaSources
        if (srcs.isNullOrEmpty()) return true
        return srcs.any { src ->
            val v = src.videoStream ?: return@any true
            val codecOk = v.codecLower.isEmpty() || v.codecLower in FFMPEG_VIDEO
            val depthOk = v.bitDepth <= 10
            val sizeOk = v.height <= 2200
            val bw = mbps(src, item.runTimeTicks ?: 0L)
            val bwOk = bw <= 0.0 || bw <= 26.0
            codecOk && depthOk && sizeOk && bwOk
        }
    }

    fun audioNeedsFfmpeg(codec: String?): Boolean = when (codec?.lowercase()) {
        "aac", "mp3", "flac", "opus", "vorbis", "ac3", "eac3", "pcm_s16le", "pcm_s24le" -> false
        "dts", "truehd", "mlp" -> true
        null -> false
        else -> true
    }

    fun videoNeedsFfmpeg(v: MediaStream?): Boolean {
        if (v == null) return false
        return when (v.codecLower) {
            "h264", "mpeg2video" -> false
            "hevc", "h265" -> v.bitDepth > 10 || v.height > 2200
            else -> true
        }
    }

    fun audioStreams(src: MediaSource?): List<MediaStream> =
        src?.mediaStreams?.filter { it.isAudio }.orEmpty()

    fun subtitleStreams(src: MediaSource?): List<MediaStream> =
        src?.mediaStreams?.filter { it.isSubtitle }.orEmpty()

    fun audioPosition(src: MediaSource?, lang: String): Int =
        audioStreams(src).indexOfFirst { LangPrefs.matchesStream(it, lang) }

    fun audioStream(src: MediaSource?, lang: String): MediaStream? =
        audioStreams(src).firstOrNull { LangPrefs.matchesStream(it, lang) }

    fun subtitleStream(src: MediaSource?, lang: String): MediaStream? =
        subtitleStreams(src).firstOrNull { LangPrefs.matchesStream(it, lang) }

    fun preferredAudioStream(src: MediaSource?, lang: String): MediaStream? =
        audioStream(src, lang) ?: src?.audioStream
}
