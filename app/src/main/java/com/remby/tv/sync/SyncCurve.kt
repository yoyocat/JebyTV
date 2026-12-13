package com.remby.tv.sync

class SyncCurve {

    data class Segment(val startMs: Long, val offsetMs: Long)

    private val segments = ArrayList<Segment>(4)

    val isIdentity: Boolean get() = segments.isEmpty()

    fun segments(): List<Segment> = segments.toList()

    fun offsetAt(mediaMs: Long): Long {
        var value = 0L
        for (s in segments) {
            if (mediaMs < s.startMs) break
            value = s.offsetMs
        }
        return value
    }

    fun commit(atMs: Long, offsetMs: Long) {
        val last = segments.lastOrNull()
        if (last == null) {
            segments.add(Segment(0L, offsetMs))
            return
        }
        if (kotlin.math.abs(last.offsetMs - offsetMs) < MIN_DELTA_MS) return
        if (atMs - last.startMs < MERGE_WINDOW_MS) {
            segments[segments.size - 1] = Segment(last.startMs, offsetMs)
            return
        }
        segments.add(Segment(atMs, offsetMs))
    }

    fun reset() = segments.clear()

    private companion object {
        const val MIN_DELTA_MS = 150L
        const val MERGE_WINDOW_MS = 5_000L
    }
}
