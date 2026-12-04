package com.remby.tv.data

import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.MediaStream
import kotlin.test.Test
import kotlin.test.assertTrue

class SourcePickerLinkTest {

    private val source = MediaSource(
        id = "s",
        size = 1_000_000_000L,
        runTimeTicks = 100_000_000L,
        mediaStreams = listOf(
            MediaStream(type = "Video", codec = "h264", width = 1920, height = 1080),
        ),
    )

    @Test
    fun `link probe cap lowers high bitrate score`() {
        val normal = SourcePicker.score(source, 100_000_000L)
        val limited = SourcePicker.score(source, 100_000_000L, linkMbps = 10.0)
        assertTrue(limited < normal)
    }

    @Test
    fun `null link keeps legacy threshold`() {
        val legacy = SourcePicker.score(source, 100_000_000L)
        val explicit = SourcePicker.score(source, 100_000_000L, linkMbps = 12.0)
        assertTrue(legacy == explicit)
    }
}
