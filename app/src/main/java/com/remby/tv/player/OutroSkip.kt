package com.remby.tv.player

object OutroSkip {

    private const val META_MARGIN_MS = 5_000L
    private const val MIN_START_MS = 30_000L

    fun thresholdMs(durationMs: Long, metaMs: Long, skipSeconds: Int): Long {
        if (durationMs <= 0L || skipSeconds <= 0) return 0L
        if (metaMs > durationMs / 2 && metaMs < durationMs - META_MARGIN_MS) return metaMs
        val start = durationMs - skipSeconds * 1000L
        return if (start >= MIN_START_MS) start else 0L
    }
}
