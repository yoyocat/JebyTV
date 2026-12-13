package com.remby.tv.subs

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SubtitleRankerTest {

    private val local = "Inception.2010.1080p.BluRay.x264-SPARKS.mkv"
    private val title = "Inception"

    @Test
    fun `same release wins`() {
        val ranked = SubtitleRanker.rank(
            local,
            title,
            listOf(
                c("Inception.2010.2160p.WEB-DL.x265-FGT"),
                c("Inception.2010.1080p.BluRay.x264-SPARKS"),
                c("Inception.2010.720p.HDTV.x264-LOL"),
            ),
        )
        assertEquals("Inception.2010.1080p.BluRay.x264-SPARKS", ranked.first().releaseName)
        assertTrue(ranked.first().score > ranked[1].score)
    }

    @Test
    fun `hearing impaired loses to clean candidate`() {
        val clean = c("Inception.2010.1080p.BluRay.x264-SPARKS")
        val hi = c("Inception.2010.1080p.BluRay.x264-SPARKS", hi = true)
        val ranked = SubtitleRanker.rank(local, title, listOf(hi, clean))
        assertEquals(false, ranked.first().hearingImpaired)
        assertTrue(ranked[0].score > ranked[1].score)
    }

    @Test
    fun `missing local name falls back to title`() {
        assertEquals(0.5, SubtitleRanker.score(null, null, c("anything")))
        assertTrue(SubtitleRanker.score(null, title, c("Inception.2010.1080p.BluRay")) >= 0.45)
    }

    @Test
    fun `unrelated release scores low`() {
        val s = SubtitleRanker.score(local, title, c("Some.Other.Movie.1999.DVDRip.XviD-GRP"))
        assertTrue(s < 0.45)
    }

    @Test
    fun `srt preferred over ass on a tie`() {
        val a = c("Inception.2010.1080p.BluRay.x264-SPARKS", url = "/x/a.ass")
        val b = c("Inception.2010.1080p.BluRay.x264-SPARKS", url = "/x/b.srt")
        val ranked = SubtitleRanker.rank(local, title, listOf(a, b))
        assertEquals("srt", SubtitleRanker.extOf(ranked.first()))
    }

    @Test
    fun `chinese title matches chinese native name`() {
        val cand = SubtitleCandidate(
            provider = "assrt",
            title = "盗梦空间 Inception (2010)",
            releaseName = "盗梦空间国配特效字幕(匹配02.28.08)",
            language = "zh",
            url = "assrt:714169",
            releaseComparable = false,
        )
        val s = SubtitleRanker.score(local, "盗梦空间", cand)
        assertTrue(s >= 0.45, "expected >= 0.45 but was $s")
    }

    @Test
    fun `comparable release beats netdisk entry`() {
        val netdisk = SubtitleCandidate(
            provider = "assrt",
            title = "盗梦空间",
            releaseName = "盗梦空间国配特效字幕(匹配02.28.08)",
            language = "zh",
            url = "assrt:714169",
            releaseComparable = false,
        )
        val scene = SubtitleCandidate(
            provider = "assrt",
            title = "盗梦空间",
            releaseName = "Inception.2010.1080p.BluRay.x264-REFiNED",
            language = "zh",
            url = "assrt:679247",
        )
        val ranked = SubtitleRanker.rank(local, "盗梦空间", listOf(netdisk, scene))
        assertEquals("assrt:679247", ranked.first().url)
    }

    @Test
    fun `group tag match adds score regardless of case`() {
        val upper = c("Inception.2010.1080p.BluRay.x264-SPARKS")
        val lower = c("Inception.2010.1080p.BluRay.x264-sparks")
        assertEquals(
            SubtitleRanker.score(local, title, upper),
            SubtitleRanker.score(local, title, lower),
            1e-9,
        )
    }

    private fun c(release: String, hi: Boolean = false, url: String = "/x/a.zip"): SubtitleCandidate =
        SubtitleCandidate(
            provider = "subdl",
            title = release,
            releaseName = release,
            language = "zh",
            url = url,
            hearingImpaired = hi,
        )
}
