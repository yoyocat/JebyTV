package com.remby.tv.capability

/**
 * 运行时档位。
 *
 * 当前免费包内部只有 Lite / Standard 两档；Pro 是未来可选产品，不在这里启用。
 */
enum class RuntimeProfile {
    LITE,
    STANDARD;

    /**
     * 图片内存缓存占最大堆的比例。
     *
     * 改动前是全局 0.12。Lite 收紧到 0.10（低端机优先保堆），
     * Standard 放宽到 0.16 —— 它要求 64 位 + API 26 + memoryClass ≥ 160MB，
     * 多出来的这部分换海报滚动时的命中率。如果后面发现 OOM 回潮，
     * 先把这个值调回 0.12。
     */
    val imageCachePercent: Double
        get() = if (this == LITE) 0.10 else 0.16

    /** 详情页海报请求高度 */
    val posterMaxHeight: Int
        get() = if (this == LITE) 480 else 720

    /** 播放缓冲：最小 / 最大（毫秒） */
    val bufferMinMs: Int
        get() = if (this == LITE) 15_000 else 20_000

    val bufferMaxMs: Int
        get() = if (this == LITE) 30_000 else 45_000

    /** 焦点动画强度：Lite 减半，降低弱设备上的动画开销 */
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
