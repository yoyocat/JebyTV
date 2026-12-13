package com.remby.tv.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SyncGateTest {

    @Test
    fun `small offset stays inside the deadband`() {
        val gate = SyncGate()
        assertEquals(SyncGate.Action.Idle, gate.onResult(r(180)))
        assertEquals(0L, gate.committedMs)
        assertEquals(SyncGate.State.ALIGNED, gate.state)
    }

    @Test
    fun `one measurement is not enough to jump`() {
        val gate = SyncGate()
        assertEquals(SyncGate.Action.Idle, gate.onResult(r(3_200)))
        assertEquals(0L, gate.committedMs)
    }

    @Test
    fun `two agreeing measurements commit`() {
        val gate = SyncGate()
        gate.onResult(r(3_200))
        val action = gate.onResult(r(3_350))
        assertEquals(SyncGate.Action.Commit(3_350), action)
        assertEquals(3_350L, gate.committedMs)
        assertEquals(SyncGate.State.CORRECTING, gate.state)
    }

    @Test
    fun `two disagreeing measurements keep waiting`() {
        val gate = SyncGate()
        gate.onResult(r(3_200))
        assertEquals(SyncGate.Action.Idle, gate.onResult(r(9_000)))
        assertEquals(0L, gate.committedMs)
    }

    @Test
    fun `weak scores never commit`() {
        val gate = SyncGate()
        repeat(5) { assertEquals(SyncGate.Action.Idle, gate.onResult(r(3_000, 0.35))) }
        assertEquals(0L, gate.committedMs)
    }

    @Test
    fun `repeated weak measurements give up`() {
        val gate = SyncGate()
        var last: SyncGate.Action = SyncGate.Action.Idle
        repeat(6) { last = gate.onResult(r(3_000, 0.1)) }
        assertEquals(SyncGate.Action.Stop, last)
    }

    @Test
    fun `returning to zero releases a previous correction`() {
        val gate = SyncGate()
        gate.onResult(r(3_200))
        gate.onResult(r(3_200))
        assertEquals(3_200L, gate.committedMs)
        val action = gate.onResult(r(60))
        assertEquals(SyncGate.Action.Commit(0L), action)
        assertEquals(0L, gate.committedMs)
    }

    @Test
    fun `probe interval slows down once aligned`() {
        val gate = SyncGate()
        assertEquals(15_000L, gate.nextProbeMs())
        gate.onResult(r(80))
        assertEquals(60_000L, gate.nextProbeMs())
        gate.onResult(r(90))
        gate.onResult(r(70))
        assertTrue(gate.nextProbeMs() >= 300_000L)
    }

    private fun r(offsetMs: Long, score: Double = 0.7): OffsetEstimator.Result =
        OffsetEstimator.Result(offsetMs, score, 0, 60_000)
}
