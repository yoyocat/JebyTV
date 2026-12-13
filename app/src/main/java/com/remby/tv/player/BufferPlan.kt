package com.remby.tv.player

import com.remby.tv.capability.RuntimeProfile

data class BufferSizes(
    val minMs: Int,
    val maxMs: Int,
    val backMs: Int,
)

object BufferPlan {

    private const val GROW_MIN_MS = 10_000
    private const val GROW_MIN_CEILING_MS = 45_000
    private const val FLOOR_MS = 10_000
    private const val FORWARD_MAX_MS = 180_000
    private const val BACK_DROP_BELOW_MS = 10_000
    private const val BACK_MAX_MS = 180_000
    private const val BACK_BUDGET_SHARE = 8

    fun plan(
        bitrateBps: Long,
        profile: RuntimeProfile,
        budgetBytes: Int,
        grown: Boolean,
    ): BufferSizes {
        val minMs = if (grown) {
            minOf(profile.bufferMinMs + GROW_MIN_MS, GROW_MIN_CEILING_MS)
        } else {
            profile.bufferMinMs
        }
        if (bitrateBps <= 0L) {
            return BufferSizes(minMs, profile.bufferMaxMs, BACK_MAX_MS)
        }

        val bytesPerSecond = bitrateBps / 8.0
        fun msOf(bytes: Double): Int = (bytes / bytesPerSecond * 1000.0).toInt()

        val shareMs = msOf(budgetBytes.toDouble() / BACK_BUDGET_SHARE)
        val backMs = if (shareMs < BACK_DROP_BELOW_MS) 0 else minOf(shareMs, BACK_MAX_MS)
        val backBytes = backMs * bytesPerSecond / 1000.0
        val forwardBudget = (budgetBytes - backBytes).coerceAtLeast(budgetBytes / 2.0)
        val forwardMs = msOf(forwardBudget).coerceIn(FLOOR_MS, FORWARD_MAX_MS)

        return BufferSizes(minOf(minMs, forwardMs), forwardMs, backMs)
    }
}
