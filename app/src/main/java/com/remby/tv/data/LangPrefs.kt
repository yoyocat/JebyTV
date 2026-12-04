package com.remby.tv.data

import com.remby.tv.api.model.MediaStream

/**
 * 中文识别。
 *
 * 现实里同一个"中文"会被写成各种样子：
 *   容器语言标签：zh / chi / zho / cmn / chs / cht / zh-CN / zh-Hans / yue
 *   面板显示名：  "国语" "普通话" "粤语" "中文" "简体" "繁體" "Chinese"
 *   甚至 "Chinese (Simplified)"、"Mandarin 5.1"
 *
 * 所以既要比语言码，也要比显示名，两个都试。
 */
object LangPrefs {

    /**
     * 给 ExoPlayer 的偏好顺序。Media3 会把 chi/zho 归一化成 zh，
     * 但 cmn（普通话）和 yue（粤语）不在它的映射表里，得原样传进去。
     */
    val PREFERRED: Array<String> = arrayOf("zh", "chi", "zho", "cmn", "yue", "chs", "cht")

    private val CN_CODES = setOf(
        "zh", "chi", "zho", "cmn", "yue", "chs", "cht",
        "zh-cn", "zh-tw", "zh-hk", "zh-sg",
        "zh-hans", "zh-hant", "zh_cn", "zh_tw",
        "chinese", "mandarin", "cantonese",
    )

    private val CN_WORDS = arrayOf(
        "中文", "国语", "國語", "汉语", "漢語", "普通话", "普通話",
        "简体", "簡體", "繁体", "繁體", "粤语", "粵語",
        "中字", "简中", "繁中", "chinese", "mandarin", "cantonese",
    )

    /** 语言码是不是中文 */
    fun isChinese(code: String?): Boolean {
        val c = code?.trim()?.lowercase() ?: return false
        if (c.isEmpty() || c == "und" || c == "unknown") return false
        if (c in CN_CODES) return true
        return c.startsWith("zh") || c.startsWith("chi") ||
            c.startsWith("zho") || c.startsWith("cmn") || c.startsWith("yue")
    }

    /** 显示名里有没有中文线索（"国语 DTS 5.1"、"Chinese (Simplified)"） */
    fun isChineseText(text: String?): Boolean {
        val t = text?.lowercase() ?: return false
        if (t.isEmpty()) return false
        return CN_WORDS.any { t.contains(it) }
    }

    fun isChineseStream(s: MediaStream?): Boolean {
        if (s == null) return false
        return isChinese(s.language) ||
            isChineseText(s.displayTitle) ||
            isChineseText(s.language)
    }
}
