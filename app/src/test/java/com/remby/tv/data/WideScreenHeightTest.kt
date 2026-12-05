package com.remby.tv.data

import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.MediaStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 宽银幕片源（上下裁黑边）的分辨率判定。
 *
 * 实测片子：4K 版 3840×1776、1080p 版 1920×888。直接拿 height 去比 1080/2160，
 * 两条都会掉一档 —— 详情页把 4K 写成「1080p」、把 1080p 写成「720p」，
 * 用户选「1080p」实际拿到的是 4K 那个，于是 4K 硬解 + 4K 带宽全落在 1080p 电视上。
 */
class WideScreenHeightTest {

    private fun video(w: Int, h: Int) =
        MediaStream(type = "Video", codec = "hevc", width = w, height = h, bitDepth = 10)

    @Test
    fun `cropped 4k counts as 2160`() {
        assertEquals(2160, video(3840, 1776).effectiveHeight)
    }

    @Test
    fun `cropped 1080p counts as 1080`() {
        assertEquals(1080, video(1920, 888).effectiveHeight)
    }

    @Test
    fun `square-ish 4k keeps its own height`() {
        // 4:3 或竖屏素材不该被宽度放大，退回用 height
        assertEquals(2160, video(2880, 2160).effectiveHeight)
    }

    @Test
    fun `4k scores worse than 1080p on a lite box`() {
        val uhd = MediaSource(
            id = "uhd", size = 630_000_000L, runTimeTicks = 135_488_400_000L,
            mediaStreams = listOf(video(3840, 1776)),
        )
        val hd = MediaSource(
            id = "hd", size = 264_000_000L, runTimeTicks = 135_488_400_000L,
            mediaStreams = listOf(
                MediaStream(type = "Video", codec = "h264", width = 1920, height = 888),
            ),
        )
        val ticks = 135_488_400_000L
        assertTrue(
            SourcePicker.score(hd, ticks) > SourcePicker.score(uhd, ticks),
            "1080p H.264 应该胜过 2160p HEVC 10bit",
        )
    }
}
