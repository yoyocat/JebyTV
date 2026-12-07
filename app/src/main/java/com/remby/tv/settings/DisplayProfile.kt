package com.remby.tv.settings

import android.content.Context
import kotlin.math.floor
import kotlin.math.max

data class DisplayProfile(
    val scale: Float,
    val gridSpan: Int,
    val lowDensityLarge: Boolean,
) {
    companion object {
        const val BASE_SPAN = 7
        const val MAX_SPAN = 20
        private const val BASE_CARD_WIDTH_DP = 122f
        private const val HORIZONTAL_PADDING_DP = 52f
        private const val WIDE_PX = 3400
        private const val MEDIUM_WIDTH_DP = 2000f
        private const val LARGE_WIDTH_DP = 3000f

        fun resolve(widthPx: Int, density: Float, preset: LayoutPreset): DisplayProfile {
            val d = if (density > 0f) density else 1f
            val widthDp = widthPx / d
            val wide = widthPx >= WIDE_PX
            val lowDensityLarge = wide && d < 1.4f

            val autoScale = when {
                widthDp < MEDIUM_WIDTH_DP -> 1f
                widthDp < LARGE_WIDTH_DP -> 1.25f
                else -> 1.5f
            }
            val scale = when (preset) {
                LayoutPreset.COMPACT -> 1f
                LayoutPreset.MEDIUM -> 1.25f
                LayoutPreset.LARGE -> 1.5f
                LayoutPreset.AUTO -> autoScale
            }

            val span = when {
                preset == LayoutPreset.COMPACT -> BASE_SPAN
                widthPx <= 2000 -> BASE_SPAN
                else -> max(
                    BASE_SPAN,
                    floor((widthDp - HORIZONTAL_PADDING_DP) / (BASE_CARD_WIDTH_DP * scale)).toInt(),
                ).coerceAtMost(MAX_SPAN)
            }
            return DisplayProfile(scale, span, lowDensityLarge)
        }

        fun from(context: Context, preset: LayoutPreset): DisplayProfile {
            val dm = context.resources.displayMetrics
            return resolve(dm.widthPixels, dm.density, preset)
        }
    }
}
