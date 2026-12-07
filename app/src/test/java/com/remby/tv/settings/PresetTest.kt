package com.remby.tv.settings

import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.MediaStream
import com.remby.tv.capability.RuntimeProfile
import com.remby.tv.data.SourcePicker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PresetTest {

    @Test
    fun `auto keeps unchanged 1080p layout at any density`() {
        listOf(1f, 1.5f, 2f).forEach { density ->
            val p = DisplayProfile.resolve(1920, density, LayoutPreset.AUTO)
            assertEquals(1f, p.scale)
            assertEquals(DisplayProfile.BASE_SPAN, p.gridSpan)
            assertFalse(p.lowDensityLarge)
        }
    }

    @Test
    fun `auto uses more columns on normal density 4k without enlarging cards`() {
        val p = DisplayProfile.resolve(3840, 2f, LayoutPreset.AUTO)
        assertEquals(1f, p.scale)
        assertTrue(p.gridSpan > DisplayProfile.BASE_SPAN)
        assertFalse(p.lowDensityLarge)
    }

    @Test
    fun `auto enlarges layout on low density 4k`() {
        val p = DisplayProfile.resolve(3840, 1f, LayoutPreset.AUTO)
        assertTrue(p.lowDensityLarge)
        assertEquals(1.5f, p.scale)
        assertTrue(p.gridSpan > DisplayProfile.BASE_SPAN)
    }

    @Test
    fun `auto uses medium scale at 4k density 1_5`() {
        val p = DisplayProfile.resolve(3840, 1.5f, LayoutPreset.AUTO)
        assertEquals(1.25f, p.scale)
        assertFalse(p.lowDensityLarge)
        assertTrue(p.gridSpan > DisplayProfile.BASE_SPAN)
    }

    @Test
    fun `medium preset can be forced`() {
        val p = DisplayProfile.resolve(3840, 1f, LayoutPreset.MEDIUM)
        assertEquals(1.25f, p.scale)
        assertTrue(p.gridSpan > DisplayProfile.BASE_SPAN)
    }

    @Test
    fun `compact preset disables automatic enlargement`() {
        val p = DisplayProfile.resolve(3840, 1f, LayoutPreset.COMPACT)
        assertEquals(1f, p.scale)
        assertEquals(DisplayProfile.BASE_SPAN, p.gridSpan)
    }

    @Test
    fun `8k panel at high density matches 4k layout`() {
        val p = DisplayProfile.resolve(7680, 4f, LayoutPreset.AUTO)
        val k4 = DisplayProfile.resolve(3840, 2f, LayoutPreset.AUTO)
        assertEquals(k4.scale, p.scale)
        assertEquals(k4.gridSpan, p.gridSpan)
    }

    @Test
    fun `8k panel reporting 4k density enlarges cards instead of doubling columns`() {
        val p = DisplayProfile.resolve(7680, 2f, LayoutPreset.AUTO)
        val k4 = DisplayProfile.resolve(3840, 1f, LayoutPreset.AUTO)
        assertEquals(1.5f, p.scale)
        assertEquals(k4.gridSpan, p.gridSpan)
    }

    @Test
    fun `span never exceeds the cap on absurdly wide dp`() {
        listOf(1f, 1.5f, 2f, 4f).forEach { density ->
            val p = DisplayProfile.resolve(7680, density, LayoutPreset.AUTO)
            assertTrue(p.gridSpan in DisplayProfile.BASE_SPAN..DisplayProfile.MAX_SPAN)
        }
    }

    @Test
    fun `poster height grows with density but not on the lite tier`() {
        assertEquals(720, RuntimeProfile.STANDARD.posterMaxHeight(2f))
        assertEquals(1080, RuntimeProfile.STANDARD.posterMaxHeight(3f))
        assertEquals(1440, RuntimeProfile.STANDARD.posterMaxHeight(4f))
        assertEquals(1440, RuntimeProfile.STANDARD.posterMaxHeight(8f))
        assertEquals(480, RuntimeProfile.LITE.posterMaxHeight(4f))
    }

    @Test
    fun `poster preset auto keeps runtime default`() {
        assertEquals(720, PosterPreset.AUTO.detailHeight(720))
        assertEquals(320, PosterPreset.AUTO.gridHeight())
        assertEquals(1080, PosterPreset.SHARP.detailHeight(720))
    }

    @Test
    fun `quality preset prefers 4k while balanced prefers lighter source`() {
        val fhd = source(id = "fhd", height = 1080, codec = "h264", mbps = 8.0)
        val uhd = source(id = "uhd", height = 2160, codec = "hevc", mbps = 20.0)
        val sources = listOf(fhd, uhd)

        assertEquals("fhd", SourcePicker.pick(sources, 10_000_000L)?.id)
        assertEquals("fhd", SourcePicker.pick(sources, 10_000_000L, policy = SourcePreset.SPEED.policy)?.id)
        assertEquals("uhd", SourcePicker.pick(sources, 10_000_000L, policy = SourcePreset.QUALITY.policy)?.id)
    }

    @Test
    fun `speed preset caps bitrate even when link probe is fast`() {
        val fhd = source(id = "fhd", height = 1080, codec = "h264", mbps = 8.0)
        val uhd = source(id = "uhd", height = 2160, codec = "h264", mbps = 20.0)

        assertEquals(
            "fhd",
            SourcePicker.pick(
                sources = listOf(uhd, fhd),
                runtimeTicks = 10_000_000L,
                linkMbps = 100.0,
                policy = SourcePreset.SPEED.policy,
            )?.id,
        )
    }

    @Test
    fun `picker skips the source that crashed last time`() {
        val fhd = source(id = "fhd", height = 1080, codec = "h264", mbps = 8.0)
        val uhd = source(id = "uhd", height = 2160, codec = "hevc", mbps = 20.0)
        val sources = listOf(fhd, uhd)

        assertEquals("uhd", SourcePicker.pick(sources, 10_000_000L, policy = SourcePreset.QUALITY.policy)?.id)
        assertEquals(
            "fhd",
            SourcePicker.pick(
                sources = sources,
                runtimeTicks = 10_000_000L,
                policy = SourcePreset.QUALITY.policy,
                exclude = setOf("uhd"),
            )?.id,
        )
    }

    @Test
    fun `picker falls back to the full list when every source is excluded`() {
        val only = source(id = "only", height = 1080, codec = "h264", mbps = 8.0)
        assertEquals(
            "only",
            SourcePicker.pick(listOf(only), 10_000_000L, exclude = setOf("only"))?.id,
        )
    }

    private fun source(id: String, height: Int, codec: String, mbps: Double): MediaSource {
        val video = MediaStream(
            type = "Video",
            codec = codec,
            width = height * 16 / 9,
            height = height,
        )
        return MediaSource(
            id = id,
            size = (mbps * 1_000_000.0 / 8.0).toLong(),
            runTimeTicks = 10_000_000L,
            mediaStreams = listOf(video),
            supportsDirectPlay = true,
        )
    }
}
