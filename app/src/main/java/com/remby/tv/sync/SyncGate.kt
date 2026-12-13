package com.remby.tv.sync

import kotlin.math.abs

class SyncGate(
    private val deadbandMs: Long = 250,
    private val minScore: Double = 0.45,
    private val weakScore: Double = 0.30,
    private val agreeMs: Long = 500,
    private val giveUpAfter: Int = 6,
) {

    enum class State { PROBING, ALIGNED, CORRECTING }

    sealed interface Action {
        object Idle : Action
        data class Commit(val offsetMs: Long) : Action
        object Stop : Action
    }

    var state: State = State.PROBING
        private set

    var committedMs: Long = 0L
        private set

    var probes: Int = 0
        private set

    private var weakRuns = 0
    private var alignedRuns = 0
    private var pending: Long? = null
    private var stopped = false

    fun onResult(result: OffsetEstimator.Result?): Action {
        if (stopped) return Action.Stop
        probes++

        if (result == null || result.score < weakScore) {
            weakRuns++
            if (weakRuns >= giveUpAfter) {
                stopped = true
                return Action.Stop
            }
            return Action.Idle
        }
        weakRuns = 0
        if (result.score < minScore) return Action.Idle

        if (abs(result.offsetMs) <= deadbandMs) {
            pending = null
            alignedRuns++
            state = State.ALIGNED
            if (committedMs != 0L) {
                committedMs = 0L
                return Action.Commit(0L)
            }
            return Action.Idle
        }

        val previous = pending
        if (previous != null && abs(previous - result.offsetMs) <= agreeMs) {
            pending = null
            alignedRuns = 0
            committedMs = result.offsetMs
            state = State.CORRECTING
            return Action.Commit(result.offsetMs)
        }
        pending = result.offsetMs
        return Action.Idle
    }

    fun nextProbeMs(): Long = when (state) {
        State.PROBING -> 15_000L
        State.CORRECTING -> 30_000L
        State.ALIGNED -> when {
            alignedRuns <= 1 -> 60_000L
            alignedRuns <= 3 -> 300_000L
            else -> 1_800_000L
        }
    }

    fun reset() {
        state = State.PROBING
        committedMs = 0L
        probes = 0
        weakRuns = 0
        alignedRuns = 0
        pending = null
        stopped = false
    }
}
