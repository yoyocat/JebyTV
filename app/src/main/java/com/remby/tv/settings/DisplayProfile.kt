package com.remby.tv.settings

import android.content.Context
import kotlin.math.floor
import kotlin.math.max

/**
 * 屏幕布局档位。
 *
 * 4K/8K 电视把自己报成低密度是很常见的：此时 widthPixels 很大，
 * 但 widthDp 也跟着变大，写死的 7 列 + 104dp 卡片会缩在一角。
 *
 * AUTO 按 density 分三档：
 *   density ≥ 1.9  → 1.0×（正常密度 4K，例如 3840px @2x → 1920dp）
 *   density 1.4~1.9 → 1.25×（4K @1.5x → 2560dp）
 *   density < 1.4  → 1.5×（真正的低密度，例如 3840px @1x → 3840dp）
 *
 * 1080p（物理宽 ≤ 2000px）无论 density 报多少都保持原样，不打扰现有用户。
 */
data class DisplayProfile(
    val scale: Float,
    val gridSpan: Int,
    val lowDensityLarge: Boolean,
) {
    companion object {
        const val BASE_SPAN = 7
        private const val BASE_CARD_WIDTH_DP = 122f // 104 卡片 + 6 内边距 + 12 间距
        private const val HORIZONTAL_PADDING_DP = 52f

        fun resolve(widthPx: Int, density: Float, preset: LayoutPreset): DisplayProfile {
            val d = if (density > 0f) density else 1f
            val widthDp = widthPx / d
            val is4k = widthPx >= 3400
            val lowDensityLarge = is4k && d < 1.4f

            val autoScale = when {
                !is4k -> 1f
                d >= 1.9f -> 1f
                d >= 1.4f -> 1.25f
                else -> 1.5f
            }
            val scale = when (preset) {
                LayoutPreset.COMPACT -> 1f
                LayoutPreset.MEDIUM -> 1.25f
                LayoutPreset.LARGE -> 1.5f
                LayoutPreset.AUTO -> autoScale
            }

            // 1080p（无论 density 报多少）保持原有 7 列；只有 4K 级物理宽度才重算列数。
            // 这样现有电视的布局一个像素都不变，避免“顺手改坏”。
            val span = when {
                preset == LayoutPreset.COMPACT -> BASE_SPAN
                widthPx <= 2000 -> BASE_SPAN
                else -> max(
                    BASE_SPAN,
                    floor((widthDp - HORIZONTAL_PADDING_DP) / (BASE_CARD_WIDTH_DP * scale)).toInt(),
                )
            }
            return DisplayProfile(scale, span, lowDensityLarge)
        }

        fun from(context: Context, preset: LayoutPreset): DisplayProfile {
            val dm = context.resources.displayMetrics
            return resolve(dm.widthPixels, dm.density, preset)
        }
    }
}
