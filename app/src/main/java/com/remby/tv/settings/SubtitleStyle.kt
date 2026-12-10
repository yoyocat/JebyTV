package com.remby.tv.settings

import android.graphics.Color
import android.graphics.Typeface
import androidx.annotation.StringRes
import androidx.media3.ui.CaptionStyleCompat
import com.remby.tv.R
import com.remby.tv.ui.common.Strings

enum class SubtitleSize(@StringRes private val labelRes: Int, val fraction: Float) {
    SMALL(R.string.size_small, 0.040f),
    NORMAL(R.string.size_normal, 0.053f),
    LARGE(R.string.size_large, 0.064f),
    HUGE(R.string.size_huge, 0.080f),
    ;

    val label: String get() = Strings.get(labelRes)

    companion object {
        fun from(value: String?): SubtitleSize =
            runCatching { valueOf(value ?: "") }.getOrDefault(NORMAL)
    }
}

enum class SubtitleFont(@StringRes private val labelRes: Int, val typeface: Typeface?) {
    DEFAULT(R.string.font_default, null),
    SANS(R.string.font_sans, Typeface.SANS_SERIF),
    SERIF(R.string.font_serif, Typeface.SERIF),
    MONO(R.string.font_mono, Typeface.MONOSPACE),
    ;

    val label: String get() = Strings.get(labelRes)

    companion object {
        fun from(value: String?): SubtitleFont =
            runCatching { valueOf(value ?: "") }.getOrDefault(DEFAULT)
    }
}

enum class SubtitleColor(@StringRes private val labelRes: Int, val color: Int) {
    WHITE(R.string.color_white, Color.WHITE),
    YELLOW(R.string.color_yellow, Color.YELLOW),
    GREEN(R.string.color_green, Color.GREEN),
    CYAN(R.string.color_cyan, Color.CYAN),
    PINK(R.string.color_pink, Color.rgb(255, 170, 200)),
    ;

    val label: String get() = Strings.get(labelRes)

    companion object {
        fun from(value: String?): SubtitleColor =
            runCatching { valueOf(value ?: "") }.getOrDefault(WHITE)
    }
}

object SubtitleStyle {

    fun caption(font: SubtitleFont, color: SubtitleColor): CaptionStyleCompat = CaptionStyleCompat(
        color.color,
        Color.TRANSPARENT,
        Color.TRANSPARENT,
        CaptionStyleCompat.EDGE_TYPE_OUTLINE,
        Color.BLACK,
        font.typeface,
    )
}
