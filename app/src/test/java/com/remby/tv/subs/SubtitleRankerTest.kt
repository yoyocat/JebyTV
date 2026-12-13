package com.remby.tv.subs

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SubtitleRankerTest {

    private val local = "Inception.2010.1080p.BluRay.x264-SPARKS.mkv"

    @Test
    fun `same release wins`() {
        val ranked = SubtitleRanker.rank(
            local,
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
        val ranked = SubtitleRanker.rank(local, listOf(hi, clean))
        assertEquals(false, ranked.first().hearingImpaired)
        assertTrue(ranked[0].score > ranked[1].score)
    }

    @Test
    fun `missing local name is neutral`() {
        val s = SubtitleRanker.score(null, c("anything"))
        assertEquals(0.5, s)
    }

    @Test
    fun `unrelated release scores low`() {
        val s = SubtitleRanker.score(local, c("Some.Other.Movie.1999.DVDRip.XviD-GRP"))
        assertTrue(s < 0.45)
    }

    @Test
    fun `srt preferred over ass on a tie`() {
        val a = c("Inception.2010.1080p.BluRay.x264-SPARKS", url = "/x/a.ass")
        val b = c("Inception.2010.1080p.BluRay.x264-SPARKS", url = "/x/b.srt")
        val ranked = SubtitleRanker.rank(local, listOf(a, b))
        assertEquals("srt", SubtitleRanker.extOf(ranked.first()))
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
