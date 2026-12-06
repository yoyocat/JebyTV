package com.remby.tv.player

import com.remby.tv.capability.RuntimeProfile

object BufferPlan {

    private const val GROW_MIN_MS = 10_000
    private const val GROW_MAX_MS = 15_000
    private const val GROW_MIN_CEILING_MS = 45_000
    private const val GROW_MAX_CEILING_MS = 120_000
    private const val FLOOR_MS = 10_000

    fun durations(
        bitrateBps: Long,
        profile: RuntimeProfile,
        budgetBytes: Int,
        grown: Boolean,
    ): Pair<Int, Int> {
        val minMs = if (grown) {
            minOf(profile.bufferMinMs + GROW_MIN_MS, GROW_MIN_CEILING_MS)
        } else {
            profile.bufferMinMs
        }
        val maxMs = if (grown) {
            minOf(profile.bufferMaxMs + GROW_MAX_MS, GROW_MAX_CEILING_MS)
        } else {
            profile.bufferMaxMs
        }
        if (bitrateBps <= 0L) return minMs to maxMs

        val bytesPerSecond = bitrateBps / 8.0
        val budgetMs = (budgetBytes / bytesPerSecond * 1000.0).toInt()
        val capped = budgetMs.coerceIn(FLOOR_MS, maxMs)
        return minOf(minMs, capped) to capped
    }
}
