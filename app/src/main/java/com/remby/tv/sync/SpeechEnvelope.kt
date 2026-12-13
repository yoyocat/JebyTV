package com.remby.tv.sync

class SpeechEnvelope(private val capacity: Int = DEFAULT_CAPACITY) {

    data class Window(val startMs: Long, val data: FloatArray)

    private val ring = FloatArray(capacity)
    private var head = 0
    private var count = 0

    @Volatile
    private var total = 0L

    @Volatile
    private var anchorIndex = 0L

    @Volatile
    private var anchorMs = 0L

    fun onFlush(mediaMs: Long) {
        anchorIndex = total
        anchorMs = mediaMs
    }

    fun push(value: Float) {
        ring[head] = value
        head++
        if (head == capacity) head = 0
        if (count < capacity) count++
        total++
    }

    fun window(fromMs: Long, toMs: Long): Window? {
        val oldest = total - count
        val a = anchorIndex + (fromMs - anchorMs) / CELL_MS
        val b = anchorIndex + (toMs - anchorMs) / CELL_MS
        val s = maxOf(a, oldest)
        val e = minOf(b, total - 1)
        if (e - s < MIN_CELLS) return null
        val size = (e - s + 1).toInt()
        val out = FloatArray(size)
        for (i in 0 until size) {
            val abs = s + i
            val idx = Math.floorMod(abs, capacity.toLong()).toInt()
            out[i] = ring[idx]
        }
        return Window(anchorMs + (s - anchorIndex) * CELL_MS, out)
    }

    companion object {
        const val CELL_MS = 10L
        const val CELLS_PER_SEC = 100
        private const val DEFAULT_CAPACITY = 240 * CELLS_PER_SEC
        private const val MIN_CELLS = 200L
    }
}
