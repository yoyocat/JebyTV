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

    private val HEIGHT_IN_NAME = Regex("(?i)(?<![0-9])(2160|1440|1080|720|576|480)p(?![0-9])")
    private val DIMENSION_IN_NAME = Regex("(?i)(?<![0-9])([1-9][0-9]{2,3})x([1-9][0-9]{2,3})(?![0-9])")
    private val HEVC_IN_NAME = Regex("(?i)(?<![a-z0-9])(?:h\\.?265|x265|hevc)(?![a-z0-9])")
    private val H264_IN_NAME = Regex("(?i)(?<![a-z0-9])(?:h\\.?264|x264|avc)(?![a-z0-9])")

    fun nameHeight(name: String?): Int {
        val text = name ?: return 0
        HEIGHT_IN_NAME.find(text)?.let { return it.groupValues[1].toInt() }
        DIMENSION_IN_NAME.find(text)?.let { return it.groupValues[2].toInt() }
        return 0
    }

    fun nameCodec(name: String?): String? {
        val text = name ?: return null
        return when {
            HEVC_IN_NAME.containsMatchIn(text) -> "hevc"
            H264_IN_NAME.containsMatchIn(text) -> "h264"
            else -> null
        }
    }

    fun effectiveHeight(src: MediaSource): Int =
        src.videoStream?.effectiveHeight?.takeIf { it > 0 } ?: nameHeight(src.name)

    fun effectiveCodec(src: MediaSource): String =
        src.videoStream?.codecLower?.takeIf { it.isNotEmpty() } ?: nameCodec(src.name).orEmpty()

    fun score(
        src: MediaSource,
        runtimeTicks: Long,
        linkMbps: Double? = null,
        policy: SourcePolicy = SourcePolicy.BALANCED,
    ): Int {
        val v = src.videoStream
        val a = src.audioStream
        val codec = effectiveCodec(src)

        var s = 100

        s -= when {
            codec.isEmpty() -> 30
            codec == "h264" || codec == "mpeg2video" -> 0
            codec == "hevc" || codec == "h265" -> 4
            else -> 150
        }

        val h = effectiveHeight(src)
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
        src?.mediaStreams?.filter { it.isSubtitle && (!it.isExternal || it.isTextSubtitle) }.orEmpty()

    fun embeddedSubtitleStreams(src: MediaSource?): List<MediaStream> =
        subtitleStreams(src).filterNot { it.isExternal }

    fun subtitleKind(s: MediaStream): SubtitleKind? = when (s.codecLower) {
        "subrip", "srt" -> SubtitleKind.SRT
        "ass" -> SubtitleKind.ASS
        "ssa" -> SubtitleKind.SSA
        "webvtt", "vtt" -> SubtitleKind.VTT
        else -> null
    }

    fun looksLikeSubtitle(kind: SubtitleKind, text: String): Boolean = when (kind) {
        SubtitleKind.SRT, SubtitleKind.VTT -> text.contains("-->")
        SubtitleKind.ASS, SubtitleKind.SSA -> text.contains("[Events]") || text.contains("Dialogue:")
    }

    enum class SubtitleKind(val ext: String, val mime: String) {
        SRT("srt", "application/x-subrip"),
        ASS("ass", "text/x-ssa"),
        SSA("ssa", "text/x-ssa"),
        VTT("vtt", "text/vtt"),
    }

    fun audioPosition(src: MediaSource?, lang: String): Int =
        audioStreams(src).indexOfFirst { LangPrefs.matchesStream(it, lang) }

    fun audioStream(src: MediaSource?, lang: String): MediaStream? =
        audioStreams(src).firstOrNull { LangPrefs.matchesStream(it, lang) }

    fun subtitleStream(src: MediaSource?, lang: String): MediaStream? =
        subtitleStreams(src).firstOrNull { LangPrefs.matchesStream(it, lang) }

    fun preferredAudioStream(src: MediaSource?, lang: String): MediaStream? =
        audioStream(src, lang) ?: src?.audioStream
}
