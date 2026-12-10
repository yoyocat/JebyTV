package com.remby.tv.settings

import androidx.annotation.StringRes
import com.remby.tv.R
import com.remby.tv.ui.common.Strings

enum class LayoutPreset(@StringRes private val labelRes: Int) {
    AUTO(R.string.layout_auto),
    COMPACT(R.string.layout_compact),
    MEDIUM(R.string.layout_medium),
    LARGE(R.string.layout_large),
    ;

    val label: String get() = Strings.get(labelRes)

    companion object {
        fun from(value: String?): LayoutPreset =
            runCatching { valueOf(value ?: "") }.getOrDefault(AUTO)

        fun next(current: LayoutPreset): LayoutPreset =
            entries[(current.ordinal + 1) % entries.size]
    }
}

data class SourcePolicy(
    val largeHeightThreshold: Int = 1600,
    val largePenalty: Int = 45,
    val largeBonus: Int = 0,
    val fhdHeightThreshold: Int = 1080,
    val fhdPenalty: Int = 15,
    val bitrateCapMbps: Double = 12.0,
    val bitratePenaltyPerMbps: Double = 3.0,
    val directPlayBonus: Int = 3,

    val useLinkProbe: Boolean = true,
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

enum class SourcePreset(@StringRes private val labelRes: Int, val policy: SourcePolicy) {
    BALANCED(R.string.source_balanced, SourcePolicy.BALANCED),
    QUALITY(R.string.source_quality, SourcePolicy.QUALITY),
    SPEED(R.string.source_speed, SourcePolicy.SPEED),
    ;

    val label: String get() = Strings.get(labelRes)

    companion object {
        fun from(value: String?): SourcePreset =
            runCatching { valueOf(value ?: "") }.getOrDefault(BALANCED)

        fun next(current: SourcePreset): SourcePreset =
            entries[(current.ordinal + 1) % entries.size]
    }
}

enum class PosterPreset(
    @StringRes private val labelRes: Int,
    val detailHeightPx: Int?,
    val gridHeightPx: Int?,
    val thumbWidthPx: Int?,
) {
    AUTO(R.string.poster_auto, null, null, null),
    SAVE(R.string.poster_save, 480, 320, 480),
    CLEAR(R.string.poster_clear, 720, 480, 720),
    SHARP(R.string.poster_sharp, 1080, 720, 1080),
    ;

    val label: String get() = Strings.get(labelRes)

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
