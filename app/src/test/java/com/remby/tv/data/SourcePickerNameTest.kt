package com.remby.tv.data

import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.MediaStream
import com.remby.tv.settings.SourcePolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SourcePickerNameTest {

    private val runtimeTicks = 25_290_400_000L

    private fun bare(id: String, name: String) = MediaSource(
        id = id,
        name = name,
        supportsDirectPlay = true,
    )

    private val fourK = bare("a", "疾风劲草.S01E01.2026.2160p.YK.WEB-DL.H265.AAC-ADWeb")
    private val hd = bare("b", "疾风劲草.S01E01.2026.1080p.YK.WEB-DL.H264.AAC-ADWeb")

    @Test
    fun `height comes from the release name when the server has no streams`() {
        assertEquals(2160, SourcePicker.nameHeight(fourK.name))
        assertEquals(1080, SourcePicker.nameHeight(hd.name))
        assertEquals(2160, SourcePicker.nameHeight("Movie.2026.3840x2160.WEB-DL"))
        assertEquals(0, SourcePicker.nameHeight("Movie.2026.WEB-DL"))
        assertEquals(0, SourcePicker.nameHeight(null))
    }

    @Test
    fun `codec comes from the release name when the server has no streams`() {
        assertEquals("hevc", SourcePicker.nameCodec(fourK.name))
        assertEquals("h264", SourcePicker.nameCodec(hd.name))
        assertEquals("hevc", SourcePicker.nameCodec("Movie.2026.1080p.x265-GRP"))
        assertEquals("h264", SourcePicker.nameCodec("Movie.2026.1080p.H.264-GRP"))
        assertEquals(null, SourcePicker.nameCodec("Movie.2026.1080p.WEB-DL"))
    }

    @Test
    fun `a source without metadata no longer scores below every probed one`() {
        assertTrue(SourcePicker.score(hd, runtimeTicks) > 0)
    }

    @Test
    fun `pick takes 1080p over 2160p when neither source has metadata`() {
        val picked = SourcePicker.pick(listOf(fourK, hd), runtimeTicks)
        assertEquals("b", picked?.id)
    }

    @Test
    fun `pick takes 1080p even when only the 2160p version has been probed`() {
        val probed = fourK.copy(
            size = 536_468_773L,
            runTimeTicks = runtimeTicks,
            mediaStreams = listOf(
                MediaStream(type = "Video", codec = "hevc", width = 3840, height = 1616),
                MediaStream(type = "Audio", codec = "aac", channels = 2),
            ),
        )
        val picked = SourcePicker.pick(listOf(probed, hd), runtimeTicks)
        assertEquals("b", picked?.id)
    }

    @Test
    fun `quality policy still prefers the 2160p version`() {
        val picked = SourcePicker.pick(listOf(fourK, hd), runtimeTicks, policy = SourcePolicy.QUALITY)
        assertEquals("a", picked?.id)
    }

    @Test
    fun `a source with real streams beats the name-only guess`() {
        val probed = hd.copy(
            mediaStreams = listOf(
                MediaStream(type = "Video", codec = "hevc", width = 1920, height = 1080),
            ),
        )
        assertEquals("hevc", SourcePicker.effectiveCodec(probed))
        assertEquals(1080, SourcePicker.effectiveHeight(probed))
    }
}
