package com.remby.tv.util

import kotlin.test.Test
import kotlin.test.assertEquals

class ResumePositionTest {

    private fun ticks(minutes: Int): Long = minutes * 60L * 1_000L * 10_000L

    private fun ms(minutes: Int): Long = minutes * 60_000L

    @Test
    fun `local position wins while the stop report is still in flight`() {
        assertEquals(
            ms(40),
            resumePositionMs(serverTicks = ticks(12), localTicks = ticks(40), totalTicks = ticks(120)),
        )
    }

    @Test
    fun `server position is used when there is no local record`() {
        assertEquals(
            ms(50),
            resumePositionMs(serverTicks = ticks(50), localTicks = null, totalTicks = ticks(120)),
        )
    }

    @Test
    fun `rewinding to the start locally beats a stale server position`() {
        assertEquals(
            0L,
            resumePositionMs(serverTicks = ticks(40), localTicks = 0L, totalTicks = ticks(120)),
        )
    }

    @Test
    fun `near the end counts as finished and restarts from zero`() {
        assertEquals(
            0L,
            resumePositionMs(serverTicks = 0L, localTicks = ticks(118), totalTicks = ticks(120)),
        )
        assertEquals(
            0L,
            resumePositionMs(serverTicks = ticks(115), localTicks = null, totalTicks = ticks(120)),
        )
    }

    @Test
    fun `just below the threshold still resumes`() {
        assertEquals(
            ms(113),
            resumePositionMs(serverTicks = ticks(113), localTicks = null, totalTicks = ticks(120)),
        )
    }

    @Test
    fun `unknown runtime never clamps`() {
        assertEquals(
            ms(200),
            resumePositionMs(serverTicks = 0L, localTicks = ticks(200), totalTicks = 0L),
        )
    }
}
