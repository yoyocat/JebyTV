package com.remby.tv.data

import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.MediaStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SourcePickerSubtitleTest {

    private fun subtitle(
        index: Int,
        language: String,
        external: Boolean = false,
        codec: String? = null,
    ) = MediaStream(
        type = "Subtitle",
        index = index,
        language = language,
        isExternal = external,
        codec = codec,
    )

    @Test
    fun `sidecar text subtitle joins the pick list`() {
        val src = MediaSource(
            id = "src",
            mediaStreams = listOf(
                subtitle(index = 0, language = "chi", external = true, codec = "subrip"),
                subtitle(index = 1, language = "eng"),
                MediaStream(type = "Audio", index = 2, language = "jpn"),
                subtitle(index = 3, language = "chi"),
            ),
        )

        assertEquals(listOf(0, 1, 3), SourcePicker.subtitleStreams(src).map { it.index })
    }

    @Test
    fun `sidecar image subtitle stays out`() {
        val src = MediaSource(
            id = "src",
            mediaStreams = listOf(
                subtitle(index = 0, language = "chi", external = true, codec = "pgssub"),
                subtitle(index = 1, language = "eng"),
            ),
        )

        assertEquals(listOf(1), SourcePicker.subtitleStreams(src).map { it.index })
    }

    @Test
    fun `embedded list drops every sidecar`() {
        val src = MediaSource(
            id = "src",
            mediaStreams = listOf(
                subtitle(index = 0, language = "chi", external = true, codec = "subrip"),
                subtitle(index = 1, language = "eng"),
                subtitle(index = 2, language = "jpn"),
            ),
        )

        assertEquals(listOf(1, 2), SourcePicker.embeddedSubtitleStreams(src).map { it.index })
    }

    @Test
    fun `sidecar only source still resolves a subtitle`() {
        val src = MediaSource(
            id = "src",
            mediaStreams = listOf(
                subtitle(index = 0, language = "chi", external = true, codec = "subrip"),
            ),
        )

        assertEquals(1, SourcePicker.subtitleStreams(src).size)
        assertEquals(0, SourcePicker.embeddedSubtitleStreams(src).size)
        assertEquals(0, SourcePicker.subtitleStream(src, "zh")?.index)
    }

    @Test
    fun `embedded subtitle keeps its own position`() {
        val src = MediaSource(
            id = "src",
            mediaStreams = listOf(
                subtitle(index = 0, language = "eng"),
                subtitle(index = 1, language = "chi", external = true, codec = "subrip"),
                subtitle(index = 2, language = "jpn"),
            ),
        )

        assertEquals(2, SourcePicker.subtitleStreams(src).indexOfFirst { it.language == "jpn" })
        assertEquals(1, SourcePicker.embeddedSubtitleStreams(src).indexOfFirst { it.language == "jpn" })
    }

    @Test
    fun `subtitle kind maps codec to extension and mime`() {
        assertEquals(SourcePicker.SubtitleKind.SRT, SourcePicker.subtitleKind(subtitle(0, "chi", codec = "subrip")))
        assertEquals(SourcePicker.SubtitleKind.ASS, SourcePicker.subtitleKind(subtitle(0, "chi", codec = "ass")))
        assertEquals(SourcePicker.SubtitleKind.SSA, SourcePicker.subtitleKind(subtitle(0, "chi", codec = "ssa")))
        assertEquals(SourcePicker.SubtitleKind.VTT, SourcePicker.subtitleKind(subtitle(0, "chi", codec = "webvtt")))
        assertNull(SourcePicker.subtitleKind(subtitle(0, "chi", codec = "pgssub")))
        assertNull(SourcePicker.subtitleKind(subtitle(0, "chi")))
    }

    @Test
    fun `subtitle kind extension matches what the server serves`() {
        assertEquals("srt", SourcePicker.SubtitleKind.SRT.ext)
        assertEquals("application/x-subrip", SourcePicker.SubtitleKind.SRT.mime)
        assertEquals("ass", SourcePicker.SubtitleKind.ASS.ext)
        assertEquals("text/x-ssa", SourcePicker.SubtitleKind.ASS.mime)
        assertEquals("vtt", SourcePicker.SubtitleKind.VTT.ext)
        assertEquals("text/vtt", SourcePicker.SubtitleKind.VTT.mime)
    }

    @Test
    fun `payload check rejects html and keeps real subtitles`() {
        val srt = "1\n00:00:01,000 --> 00:00:03,000\n你好\n"
        val vtt = "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nhi\n"
        val ass = "[Script Info]\nTitle: x\n\n[Events]\nDialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,你好\n"
        val html = "<!DOCTYPE html><html><body>404</body></html>"

        assertTrue(SourcePicker.looksLikeSubtitle(SourcePicker.SubtitleKind.SRT, srt))
        assertTrue(SourcePicker.looksLikeSubtitle(SourcePicker.SubtitleKind.VTT, vtt))
        assertTrue(SourcePicker.looksLikeSubtitle(SourcePicker.SubtitleKind.ASS, ass))
        assertFalse(SourcePicker.looksLikeSubtitle(SourcePicker.SubtitleKind.SRT, html))
        assertFalse(SourcePicker.looksLikeSubtitle(SourcePicker.SubtitleKind.ASS, srt))
    }
}
