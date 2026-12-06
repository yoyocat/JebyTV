package com.remby.tv.capability

enum class RuntimeProfile {
    LITE,
    STANDARD;

    val imageCachePercent: Double
        get() = if (this == LITE) 0.10 else 0.16

    val posterMaxHeight: Int
        get() = if (this == LITE) 480 else 720

    val bufferMinMs: Int
        get() = if (this == LITE) 15_000 else 20_000

    val bufferMaxMs: Int
        get() = if (this == LITE) 30_000 else 45_000

    fun focusScale(base: Float): Float {
        val delta = base - 1f
        return 1f + if (this == LITE) delta * 0.5f else delta
    }

    val focusDurationMs: Long
        get() = if (this == LITE) 60L else 90L

    companion object {
        fun decide(caps: DeviceCapabilities): RuntimeProfile = when {
            caps.apiLevel >= 26 && caps.is64Bit && caps.memoryClassMb >= 160 -> STANDARD
            else -> LITE
        }
    }
}
