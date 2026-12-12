package com.remby.tv.data

import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.MediaStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SourcePickerSubtitleTest {

    private fun subtitle(index: Int, language: String, external: Boolean = false) =
        MediaStream(type = "Subtitle", index = index, language = language, isExternal = external)

    @Test
    fun `sidecar subtitles stay out of the pick list`() {
        val src = MediaSource(
            id = "src",
            mediaStreams = listOf(
                subtitle(index = 0, language = "chi", external = true),
                subtitle(index = 1, language = "eng"),
                MediaStream(type = "Audio", index = 2, language = "jpn"),
                subtitle(index = 3, language = "chi"),
            ),
        )

        assertEquals(listOf(1, 3), SourcePicker.subtitleStreams(src).map { it.index })
    }

    @Test
    fun `sidecar only source reports no subtitle`() {
        val src = MediaSource(
            id = "src",
            mediaStreams = listOf(subtitle(index = 0, language = "chi", external = true)),
        )

        assertEquals(emptyList(), SourcePicker.subtitleStreams(src))
        assertNull(SourcePicker.subtitleStream(src, "zh"))
    }

    @Test
    fun `embedded subtitle keeps its own position`() {
        val src = MediaSource(
            id = "src",
            mediaStreams = listOf(
                subtitle(index = 0, language = "eng"),
                subtitle(index = 1, language = "chi", external = true),
                subtitle(index = 2, language = "jpn"),
            ),
        )

        assertEquals(1, SourcePicker.subtitleStreams(src).indexOfFirst { it.language == "jpn" })
    }
}
