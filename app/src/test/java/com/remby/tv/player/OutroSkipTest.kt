package com.remby.tv.player

import kotlin.test.Test
import kotlin.test.assertEquals

class OutroSkipTest {

    private val hour = 60 * 60_000L

    @Test
    fun `disabled skip never fires`() {
        assertEquals(0L, OutroSkip.thresholdMs(hour, 0L, 0))
    }

    @Test
    fun `unknown duration never fires`() {
        assertEquals(0L, OutroSkip.thresholdMs(0L, 0L, 30))
        assertEquals(0L, OutroSkip.thresholdMs(-1L, 0L, 30))
    }

    @Test
    fun `without metadata the configured tail is used`() {
        assertEquals(hour - 30_000L, OutroSkip.thresholdMs(hour, 0L, 30))
    }

    @Test
    fun `metadata wins when it looks sane`() {
        assertEquals(hour - 90_000L, OutroSkip.thresholdMs(hour, hour - 90_000L, 30))
    }

    @Test
    fun `metadata at the very end falls back to the configured tail`() {
        assertEquals(hour - 30_000L, OutroSkip.thresholdMs(hour, hour - 1_000L, 30))
        assertEquals(hour - 30_000L, OutroSkip.thresholdMs(hour, hour + 10_000L, 30))
    }

    @Test
    fun `a clip shorter than the tail is left alone`() {
        assertEquals(0L, OutroSkip.thresholdMs(40_000L, 0L, 30))
    }

    @Test
    fun `metadata before the halfway mark is ignored`() {
        assertEquals(hour - 60_000L, OutroSkip.thresholdMs(hour, 20_000L, 60))
    }
}
