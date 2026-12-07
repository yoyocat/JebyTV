package com.remby.tv.capability

enum class RuntimeProfile {
    LITE,
    STANDARD;

    val imageCachePercent: Double
        get() = if (this == LITE) 0.10 else 0.16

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

    fun bufferBudgetBytes(totalMemMb: Int): Int {
        if (totalMemMb <= 0) return defaultBufferBudgetBytes
        val share = totalMemMb.toLong() * 1024L * 1024L / BUDGET_SHARE
        return share
            .coerceIn(MIN_BUDGET_BYTES.toLong(), MAX_BUDGET_BYTES.toLong())
            .toInt()
    }

    fun focusScale(base: Float): Float {
        val delta = base - 1f
        return 1f + if (this == LITE) delta * 0.5f else delta
    }

    val focusDurationMs: Long
        get() = if (this == LITE) 60L else 90L

    companion object {
        private const val BUDGET_SHARE = 8
        private const val MIN_BUDGET_BYTES = 64 * 1024 * 1024
        private const val MAX_BUDGET_BYTES = 256 * 1024 * 1024

        fun decide(caps: DeviceCapabilities): RuntimeProfile = when {
            caps.apiLevel >= 26 && caps.is64Bit && caps.memoryClassMb >= 160 -> STANDARD
            else -> LITE
        }
    }
}
