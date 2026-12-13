package com.remby.tv.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OffsetEstimatorTest {

    private val cell = SpeechEnvelope.CELL_MS

    @Test
    fun `recovers a known positive shift`() {
        val r = assertNotNull(estimate(shiftMs = 7_200))
        assertTrue(kotlin.math.abs(r.offsetMs - 7_200) <= 100, "offset=${r.offsetMs}")
        assertTrue(r.score > 0.5)
    }

    @Test
    fun `recovers a known negative shift`() {
        val r = assertNotNull(estimate(shiftMs = -3_400))
        assertTrue(kotlin.math.abs(r.offsetMs + 3_400) <= 100, "offset=${r.offsetMs}")
        assertTrue(r.score > 0.5)
    }

    @Test
    fun `aligned subtitle reports zero`() {
        val r = assertNotNull(estimate(shiftMs = 0))
        assertTrue(kotlin.math.abs(r.offsetMs) <= 100, "offset=${r.offsetMs}")
    }

    @Test
    fun `subtitle with almost no coverage is rejected`() {
        val audio = speech(60_000)
        val cues = listOf(TimedCue(1_000, 1_400, "a"))
        assertNull(OffsetEstimator.estimate(SpeechEnvelope.Window(0, audio), cues))
    }

    @Test
    fun `silent audio is rejected`() {
        val audio = FloatArray(6_000)
        val cues = speechCues(60_000, 0)
        assertNull(OffsetEstimator.estimate(SpeechEnvelope.Window(0, audio), cues))
    }

    private fun estimate(shiftMs: Long): OffsetEstimator.Result? {
        val audio = speech(60_000)
        val cues = speechCues(60_000, shiftMs)
        return OffsetEstimator.estimate(SpeechEnvelope.Window(0, audio), cues)
    }

    private fun speech(durationMs: Long): FloatArray {
        val cells = (durationMs / cell).toInt()
        val out = FloatArray(cells)
        var t = 800
        var seed = 12345
        while (t < cells - 400) {
            seed = seed * 1103515245 + 12345
            val len = 120 + (seed ushr 16) % 180
            for (i in t until minOf(t + len, cells)) out[i] = 1f
            seed = seed * 1103515245 + 12345
            t += len + 60 + (seed ushr 16) % 220
        }
        return out
    }

    private fun speechCues(durationMs: Long, shiftMs: Long): List<TimedCue> {
        val audio = speech(durationMs)
        val cues = ArrayList<TimedCue>(64)
        var i = 0
        while (i < audio.size) {
            if (audio[i] <= 0f) {
                i++
                continue
            }
            var j = i
            while (j < audio.size && audio[j] > 0f) j++
            cues.add(
                TimedCue(
                    startMs = i * cell + shiftMs,
                    endMs = j * cell + shiftMs,
                    text = "line",
                ),
            )
            i = j
        }
        return cues
    }
}
