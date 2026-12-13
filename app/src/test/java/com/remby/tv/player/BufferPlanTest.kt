package com.remby.tv.player

import com.remby.tv.capability.RuntimeProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BufferPlanTest {

    private val budget = 170 * 1024 * 1024

    private fun plan(
        bitrate: Long,
        profile: RuntimeProfile = RuntimeProfile.LITE,
        grown: Boolean = false,
    ) = BufferPlan.plan(bitrate, profile, budget, grown)

    private fun bytes(bitrate: Long, ms: Int): Long = bitrate / 8 * ms / 1000

    @Test
    fun `日常码率前向走满三分钟，回看约四十秒`() {
        val p = plan(4_689_045)
        assertEquals(15_000, p.minMs)
        assertEquals(180_000, p.maxMs)
        assertTrue("back=${p.backMs}", p.backMs in 36_000..40_000)
    }

    @Test
    fun `低码率不再被时间闸门截在预算的三成`() {
        val bitrate = 2_150_000L
        val p = plan(bitrate)
        val used = bytes(bitrate, p.maxMs) + bytes(bitrate, p.backMs)
        assertTrue("只用了 $used 字节，预算 $budget", used > budget / 3)
        assertEquals(180_000, p.maxMs)
    }

    @Test
    fun `前向加回看不超过预算`() {
        val rates = listOf(2_000_000L, 4_689_045L, 9_010_000L, 20_000_000L, 40_700_000L, 76_700_000L)
        for (bitrate in rates) {
            val p = plan(bitrate)
            val used = bytes(bitrate, p.maxMs) + bytes(bitrate, p.backMs)
            assertTrue("$bitrate bps 用了 $used 字节，超出 $budget", used <= budget)
        }
    }

    @Test
    fun `回看只占八分之一预算`() {
        val bitrate = 2_000_000L
        val p = plan(bitrate)
        val share = budget / 8
        val used = bytes(bitrate, p.backMs)
        assertTrue("回看 $used 字节，期望约 $share", abs(used - share) < 1000)
    }

    @Test
    fun `极低码率回看走满三分钟`() {
        assertEquals(180_000, plan(100_000).backMs)
    }

    @Test
    fun `回看不足十秒就整个让给前向`() {
        assertEquals(0, plan(20_000_000).backMs)
        assertTrue("16Mbps 下回看应保留", plan(16_000_000).backMs >= 10_000)
    }

    @Test
    fun `高码率放弃回看后前向更深`() {
        val bitrate = 76_700_000L
        val p = plan(bitrate)
        assertEquals(0, p.backMs)
        assertTrue("前向 ${p.maxMs}ms 太浅", p.maxMs >= 17_000)
        assertTrue(bytes(bitrate, p.maxMs) <= budget)
    }

    @Test
    fun `高码率前向仍不低于十秒`() {
        val p = plan(40_700_000)
        assertTrue(p.maxMs >= 10_000)
        assertTrue(p.minMs <= p.maxMs)
    }

    @Test
    fun `极端码率按下限保底而不是抛异常`() {
        val p = plan(200_000_000)
        assertEquals(10_000, p.maxMs)
        assertEquals(10_000, p.minMs)
        assertEquals(0, p.backMs)
    }

    @Test
    fun `码率未知时退回时间上限`() {
        val p = plan(0L)
        assertEquals(15_000, p.minMs)
        assertEquals(60_000, p.maxMs)
        assertEquals(180_000, p.backMs)
    }

    @Test
    fun `卡过一次之后起播门槛抬高`() {
        val p = plan(4_689_045, grown = true)
        assertEquals(25_000, p.minMs)
        assertEquals(180_000, p.maxMs)
    }

    @Test
    fun `STANDARD 档位起播门槛更高`() {
        val p = plan(7_095_108, profile = RuntimeProfile.STANDARD)
        assertEquals(20_000, p.minMs)
        assertTrue("前向 ${p.maxMs}ms", p.maxMs in 170_000..180_000)
    }

    @Test
    fun `一次九十秒跳转落在缓冲内`() {
        val p = plan(3_000_000)
        assertTrue("前向 ${p.maxMs}ms 容不下一次 90s 跳转", p.maxMs > 90_000)
    }

    @Test
    fun `预算翻倍后高码率前向更深`() {
        val bitrate = 40_700_000L
        val small = BufferPlan.plan(bitrate, RuntimeProfile.LITE, budget, false)
        val large = BufferPlan.plan(bitrate, RuntimeProfile.LITE, budget * 2, false)
        assertTrue(large.maxMs > small.maxMs)
    }
}
