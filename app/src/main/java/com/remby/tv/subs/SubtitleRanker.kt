package com.remby.tv.subs

object SubtitleRanker {

    private val SPLIT = Regex("[^a-z0-9]+")
    private val CJK = Regex("[\\u4e00-\\u9fff]{2,}")
    private val YEAR = Regex("(?<![0-9])(?:19|20)\\d{2}(?![0-9])")
    private val RESOLUTION = Regex("(?i)(?<![0-9])(2160p|1080p|720p|576p|480p)(?![0-9])")
    private val SOURCE = Regex(
        "(?i)(?<![a-z])(bluray|blu-ray|bdrip|brrip|webrip|web-dl|webdl|web|hdtv|dvdrip|remux|hdrip)(?![a-z])",
    )
    private val GROUP = Regex("-([a-z0-9]+)$")

    private val NOISE = setOf(
        "the", "a", "an", "of", "and", "to", "in", "on", "for", "with",
        "x264", "x265", "h264", "h265", "hevc", "avc", "10bit", "8bit", "10", "8",
        "aac", "ac3", "eac3", "dts", "truehd", "atmos", "ddp", "dd", "flac", "opus",
        "proper", "repack", "extended", "unrated", "imax", "internal", "limited", "remastered",
        "chs", "cht", "eng", "chi", "zho", "zh", "cn", "gb", "big5", "hdr", "sdr",
        "mkv", "mp4", "avi", "srt", "ass", "ssa", "vtt",
    )

    private val VIDEO_EXT = setOf("mkv", "mp4", "avi", "ts", "m2ts", "mov", "wmv", "rmvb")

    fun rank(
        localName: String?,
        title: String?,
        candidates: List<SubtitleCandidate>,
    ): List<SubtitleCandidate> =
        candidates
            .map { it.copy(score = score(localName, title, it)) }
            .sortedWith(
                compareByDescending<SubtitleCandidate> { it.score }
                    .thenBy { if (it.releaseComparable) 0 else 1 }
                    .thenBy { if (it.hearingImpaired) 1 else 0 }
                    .thenBy { formatRank(it) },
            )

    fun score(localName: String?, title: String?, candidate: SubtitleCandidate): Double {
        if (!candidate.releaseComparable) return titleScore(title, candidate)
        val local = localName?.takeIf { it.isNotBlank() } ?: return titleScore(title, candidate)
        val a = tokens(local)
        val b = tokens(candidate.releaseName)
        if (a.isEmpty() || b.isEmpty()) return titleScore(title, candidate)

        val inter = a.count { it in b }
        val union = a.size + b.size - inter
        var s = 0.55 * inter / union

        val resA = RESOLUTION.find(local)?.groupValues?.get(1)?.lowercase()
        val resB = RESOLUTION.find(candidate.releaseName)?.groupValues?.get(1)?.lowercase()
        if (resA != null && resA == resB) s += 0.20

        val srcA = SOURCE.find(local)?.groupValues?.get(1)?.lowercase()?.normalizeSource()
        val srcB = SOURCE.find(candidate.releaseName)?.groupValues?.get(1)?.lowercase()?.normalizeSource()
        if (srcA != null && srcA == srcB) s += 0.12

        val grpA = GROUP.find(local.substringBeforeLast('.').lowercase())?.groupValues?.getOrNull(1)
        val grpB = GROUP.find(candidate.releaseName.substringBeforeLast('.').lowercase())?.groupValues?.getOrNull(1)
        if (!grpA.isNullOrEmpty() && grpA == grpB) s += 0.13

        if (candidate.hearingImpaired) s -= 0.08
        return s.coerceIn(0.0, 1.0)
    }

    private fun titleScore(title: String?, candidate: SubtitleCandidate): Double {
        val want = title?.takeIf { it.isNotBlank() } ?: return NEUTRAL
        val have = candidate.title + " " + candidate.releaseName
        var s = 0.0

        if (cjkHit(want, have)) s += 0.50

        val a = tokens(want)
        val b = tokens(have)
        if (a.isNotEmpty() && b.isNotEmpty()) {
            s += 0.45 * a.count { it in b }.toDouble() / a.size
        }

        val y1 = YEAR.find(want)?.value
        val y2 = YEAR.find(have)?.value
        if (y1 != null && y1 == y2) s += 0.10

        if (candidate.hearingImpaired) s -= 0.08
        return s.coerceIn(0.0, 1.0)
    }

    fun extOf(candidate: SubtitleCandidate): String? {
        val fromUrl = candidate.url.substringBefore('?').substringAfterLast('.', "").lowercase()
        if (fromUrl in setOf("srt", "ass", "ssa", "vtt")) return fromUrl
        return null
    }

    private fun formatRank(c: SubtitleCandidate): Int = when (extOf(c)) {
        "srt" -> 0
        "vtt" -> 1
        "ass" -> 2
        "ssa" -> 3
        else -> 4
    }

    private fun cjkHit(want: String, have: String): Boolean {
        val runs = CJK.findAll(want).map { it.value }.toList()
        return runs.any { have.contains(it) }
    }

    private fun tokens(raw: String): Set<String> {
        val name = raw.substringAfterLast('/').substringAfterLast('\\')
        val base = if (name.substringAfterLast('.', "").lowercase() in VIDEO_EXT) {
            name.substringBeforeLast('.')
        } else {
            name
        }
        return base.lowercase()
            .split(SPLIT)
            .filter { it.length > 1 && it !in NOISE }
            .toSet()
    }

    private fun String.normalizeSource(): String = when (this) {
        "blu-ray", "bdrip", "brrip" -> "bluray"
        "web-dl", "webdl" -> "webrip"
        "web" -> "webrip"
        else -> this
    }

    private const val NEUTRAL = 0.5
}
