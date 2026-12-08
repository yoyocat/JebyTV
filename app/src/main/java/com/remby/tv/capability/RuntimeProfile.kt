package com.remby.tv.capability

enum class RuntimeProfile {
    LITE,
    STANDARD;

    val imageCacheBytes: Int
        get() = if (this == LITE) 24 * 1024 * 1024 else 48 * 1024 * 1024

    val posterMaxHeight: Int
        get() = if (this == LITE) 480 else 720

    fun posterMaxHeight(density: Float): Int {
        if (this == LITE || density <= 2f) return posterMaxHeight
        val factor = (density / 2f).coerceAtMost(2f)
        return (posterMaxHeight * factor).toInt()
    }

    val bufferMinMs: Int
        get() = if (this == LITE) 15_000 else 20_000

    val bufferMaxMs: Int
        get() = if (this == LITE) 60_000 else 90_000

    val defaultBufferBudgetBytes: Int
        get() = if (this == LITE) 128 * 1024 * 1024 else 256 * 1024 * 1024

    fun bufferBudgetBytes(totalMemMb: Int, largeMemoryClassMb: Int): Int {
        val byTotal = if (totalMemMb > 0) {
            totalMemMb.toLong() * 1024L * 1024L / BUDGET_SHARE
        } else {
            0L
        }
        val byHeap = if (largeMemoryClassMb > 0) {
            largeMemoryClassMb.toLong() * 1024L * 1024L / HEAP_SHARE
        } else {
            0L
        }
        val limit = listOf(byTotal, byHeap).filter { it > 0L }.minOrNull()
            ?: defaultBufferBudgetBytes.toLong()
        return limit.coerceIn(MIN_BUDGET_BYTES.toLong(), MAX_BUDGET_BYTES.toLong()).toInt()
    }

    fun focusScale(base: Float): Float {
        val delta = base - 1f
        return 1f + if (this == LITE) delta * 0.5f else delta
    }

    val focusDurationMs: Long
        get() = if (this == LITE) 60L else 90L

    companion object {
        private const val BUDGET_SHARE = 8
        private const val HEAP_SHARE = 3
        private const val MIN_BUDGET_BYTES = 64 * 1024 * 1024
        private const val MAX_BUDGET_BYTES = 256 * 1024 * 1024

        fun decide(caps: DeviceCapabilities): RuntimeProfile = when {
            caps.apiLevel >= 26 && caps.is64Bit && caps.memoryClassMb >= 160 -> STANDARD
            else -> LITE
        }
    }
}
