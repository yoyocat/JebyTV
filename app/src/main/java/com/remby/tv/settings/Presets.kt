package com.remby.tv.settings

/**
 * 用户可调预设。
 *
 * 三个预设的 AUTO 值都必须等价于改动前的策略：
 * 默认不打扰现有用户，只有明确在设置里切换后才改变行为。
 */

enum class LayoutPreset(val label: String) {
    AUTO("自动（推荐）"),
    COMPACT("紧凑（1080p）"),
    MEDIUM("中等（4K 1.5x）"),
    LARGE("大屏（4K 低密度）"),
    ;

    companion object {
        fun from(value: String?): LayoutPreset =
            runCatching { valueOf(value ?: "") }.getOrDefault(AUTO)

        fun next(current: LayoutPreset): LayoutPreset =
            entries[(current.ordinal + 1) % entries.size]
    }
}

/**
 * 选源打分参数。
 *
 * 默认构造值就是当前线上策略，便于单元测试和旧调用点零改动。
 */
data class SourcePolicy(
    val largeHeightThreshold: Int = 1600,
    val largePenalty: Int = 45,
    /** 画质优先时给大屏片源的正向加分；BALANCED 为 0 */
    val largeBonus: Int = 0,
    val fhdHeightThreshold: Int = 1080,
    val fhdPenalty: Int = 15,
    val bitrateCapMbps: Double = 12.0,
    val bitratePenaltyPerMbps: Double = 3.0,
    val directPlayBonus: Int = 3,
    /**
     * 是否允许用实测链路容量收紧码率上限。
     *
     * 打开着，但 `App.linkMbps` 现在恒为 null（这条链路上量不到容量，
     * 原因见该字段的注释），所以实际永远走 [bitrateCapMbps]。
     * 将来真能量到容量时不用改这里，直接喂数就行。
     */
    val useLinkProbe: Boolean = true,
    /** 即使链路探测到更高带宽，也不超过这个上限。Double.MAX_VALUE 表示不限。 */
    val maxCapMbps: Double = Double.MAX_VALUE,
) {
    companion object {
        val BALANCED = SourcePolicy()

        val QUALITY = SourcePolicy(
            largePenalty = 0,
            largeBonus = 20,
            fhdPenalty = 0,
            bitrateCapMbps = 40.0,
            bitratePenaltyPerMbps = 1.0,
        )

        val SPEED = SourcePolicy(
            largePenalty = 60,
            fhdPenalty = 25,
            bitrateCapMbps = 8.0,
            bitratePenaltyPerMbps = 4.0,
            maxCapMbps = 8.0,
        )
    }
}

enum class SourcePreset(val label: String, val policy: SourcePolicy) {
    BALANCED("平衡（当前策略）", SourcePolicy.BALANCED),
    QUALITY("画质优先", SourcePolicy.QUALITY),
    SPEED("流畅优先", SourcePolicy.SPEED),
    ;

    companion object {
        fun from(value: String?): SourcePreset =
            runCatching { valueOf(value ?: "") }.getOrDefault(BALANCED)

        fun next(current: SourcePreset): SourcePreset =
            entries[(current.ordinal + 1) % entries.size]
    }
}

/**
 * 海报请求尺寸。null = 沿用当前运行时档位/默认值。
 */
enum class PosterPreset(
    val label: String,
    val detailHeightPx: Int?,
    val gridHeightPx: Int?,
    val thumbWidthPx: Int?,
) {
    AUTO("默认（当前策略）", null, null, null),
    SAVE("省内存", 480, 320, 480),
    CLEAR("清晰", 720, 480, 720),
    SHARP("超清", 1080, 720, 1080),
    ;

    fun detailHeight(runtimeMax: Int): Int = detailHeightPx ?: runtimeMax
    fun gridHeight(): Int = gridHeightPx ?: 320
    fun thumbWidth(): Int = thumbWidthPx ?: 480

    companion object {
        fun from(value: String?): PosterPreset =
            runCatching { valueOf(value ?: "") }.getOrDefault(AUTO)

        fun next(current: PosterPreset): PosterPreset =
            entries[(current.ordinal + 1) % entries.size]
    }
}
