package com.remby.tv.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SyncCurveTest {

    @Test
    fun `identity curve returns zero everywhere`() {
        val curve = SyncCurve()
        assertEquals(0L, curve.offsetAt(0))
        assertEquals(0L, curve.offsetAt(3_600_000))
        assertTrue(curve.isIdentity)
    }

    @Test
    fun `first commit applies to the whole film`() {
        val curve = SyncCurve()
        curve.commit(40_000, 7_200)
        assertEquals(7_200L, curve.offsetAt(0))
        assertEquals(7_200L, curve.offsetAt(40_000))
        assertEquals(7_200L, curve.offsetAt(7_000_000))
    }

    @Test
    fun `later commit starts a new segment`() {
        val curve = SyncCurve()
        curve.commit(40_000, 7_200)
        curve.commit(120_000, 0)
        assertEquals(7_200L, curve.offsetAt(100_000))
        assertEquals(0L, curve.offsetAt(130_000))
    }

    @Test
    fun `tiny change is ignored`() {
        val curve = SyncCurve()
        curve.commit(40_000, 7_200)
        curve.commit(200_000, 7_280)
        assertEquals(1, curve.segments().size)
        assertEquals(7_200L, curve.offsetAt(300_000))
    }

    @Test
    fun `nearby commit replaces instead of stacking`() {
        val curve = SyncCurve()
        curve.commit(40_000, 7_200)
        curve.commit(120_000, 5_000)
        assertEquals(2, curve.segments().size)
        curve.commit(122_000, 3_000)
        assertEquals(2, curve.segments().size)
        assertEquals(3_000L, curve.offsetAt(130_000))
    }
}
