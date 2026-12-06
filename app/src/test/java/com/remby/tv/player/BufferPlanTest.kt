package com.remby.tv.player

import com.remby.tv.capability.RuntimeProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferPlanTest {

    private val budget = 64 * 1024 * 1024

    @Test
    fun `普通码率下由时间上限决定`() {
        val (min, max) = BufferPlan.durations(7_095_108, RuntimeProfile.LITE, budget, grown = false)
        assertEquals(15_000, min)
        assertEquals(60_000, max)
    }

    @Test
    fun `高码率按字节预算压回，不按秒数`() {
        val bitrate = 45_000_000L
        val (min, max) = BufferPlan.durations(bitrate, RuntimeProfile.LITE, budget, grown = false)
        assertTrue(max < 15_000)
        assertEquals(min, max)
        val bytes = bitrate / 8 * max / 1000
        assertTrue(bytes <= budget)
    }

    @Test
    fun `预算越大高码率缓冲越深`() {
        val bitrate = 25_000_000L
        val small = BufferPlan.durations(bitrate, RuntimeProfile.LITE, budget, grown = false)
        val large = BufferPlan.durations(
            bitrate,
            RuntimeProfile.LITE,
            budget * 4,
            grown = false,
        )
        assertTrue(large.second > small.second)
    }

    @Test
    fun `低码率不会超过时间上限`() {
        val (min, max) = BufferPlan.durations(2_000_000, RuntimeProfile.LITE, budget, grown = false)
        assertEquals(15_000, min)
        assertEquals(60_000, max)
    }

    @Test
    fun `卡过一次之后加预算但仍受字节约束`() {
        val (min, max) = BufferPlan.durations(7_095_108, RuntimeProfile.LITE, budget, grown = true)
        assertEquals(25_000, min)
        assertTrue(max in min..120_000)
    }

    @Test
    fun `STANDARD 档位给更大的预算`() {
        val (min, max) = BufferPlan.durations(
            7_095_108,
            RuntimeProfile.STANDARD,
            budget * 2,
            grown = false,
        )
        assertEquals(20_000, min)
        assertEquals(90_000, max)
    }

    @Test
    fun `码率未知时退回时间上限`() {
        val (min, max) = BufferPlan.durations(0L, RuntimeProfile.LITE, budget, grown = false)
        assertEquals(15_000, min)
        assertEquals(60_000, max)
    }
}
