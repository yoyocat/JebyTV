package com.remby.tv.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SubtitleCuesTest {

    @Test
    fun `parses srt with comma timestamps`() {
        val text = """
            1
            00:00:01,500 --> 00:00:03,000
            第一行

            2
            00:00:04,000 --> 00:00:05,250
            第二行
            换行
        """.trimIndent()
        val cues = SubtitleCues.parse(text, "srt")
        assertEquals(2, cues.size)
        assertEquals(1_500L, cues[0].startMs)
        assertEquals(3_000L, cues[0].endMs)
        assertEquals("第一行", cues[0].text)
        assertTrue(cues[1].text.contains("\n"))
    }

    @Test
    fun `parses vtt with dot timestamps`() {
        val text = """
            WEBVTT

            00:00:02.000 --> 00:00:04.000
            hello
        """.trimIndent()
        val cues = SubtitleCues.parse(text, "vtt")
        assertEquals(1, cues.size)
        assertEquals(2_000L, cues[0].startMs)
    }

    @Test
    fun `parses ass dialogue lines`() {
        val text = """
            [Script Info]
            Title: demo

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.50,0:00:03.20,Default,,0,0,0,,{\pos(1,2)}你好\N世界
        """.trimIndent()
        val cues = SubtitleCues.parse(text, "ass")
        assertEquals(1, cues.size)
        assertEquals(1_500L, cues[0].startMs)
        assertEquals(3_200L, cues[0].endMs)
        assertEquals("你好\n世界", cues[0].text)
    }

    @Test
    fun `skips blocks without a time line`() {
        val text = "not a subtitle at all"
        assertTrue(SubtitleCues.parse(text, "srt").isEmpty())
    }

    @Test
    fun `active cues follow the offset`() {
        val renderer = CueRenderer(
            listOf(
                TimedCue(10_000, 12_000, "a"),
                TimedCue(20_000, 21_000, "b"),
            ),
        )
        assertEquals(1, renderer.activeAt(11_000, 0).size)
        assertEquals(0, renderer.activeAt(11_000, 5_000).size)
        assertEquals("b", renderer.activeAt(16_000, -4_000).first().text)
    }
}
