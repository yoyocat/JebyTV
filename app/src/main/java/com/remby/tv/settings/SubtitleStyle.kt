package com.remby.tv.settings

import android.graphics.Color
import android.graphics.Typeface
import androidx.media3.ui.CaptionStyleCompat

enum class SubtitleSize(val label: String, val fraction: Float) {
    SMALL("小", 0.040f),
    NORMAL("标准", 0.053f),
    LARGE("大", 0.075f),
    HUGE("特大", 0.100f),
    ;

    companion object {
        fun from(value: String?): SubtitleSize =
            runCatching { valueOf(value ?: "") }.getOrDefault(NORMAL)
    }
}

enum class SubtitleFont(val label: String, val typeface: Typeface?) {
    DEFAULT("默认", null),
    SANS("黑体", Typeface.SANS_SERIF),
    SERIF("宋体", Typeface.SERIF),
    MONO("等宽", Typeface.MONOSPACE),
    ;

    companion object {
        fun from(value: String?): SubtitleFont =
            runCatching { valueOf(value ?: "") }.getOrDefault(DEFAULT)
    }
}

object SubtitleStyle {

    fun caption(font: SubtitleFont): CaptionStyleCompat = CaptionStyleCompat(
        Color.WHITE,
        Color.TRANSPARENT,
        Color.TRANSPARENT,
        CaptionStyleCompat.EDGE_TYPE_OUTLINE,
        Color.BLACK,
        font.typeface,
    )
}
