package com.remby.tv.data

import com.remby.tv.api.model.MediaStream

object LangPrefs {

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

    fun isChinese(code: String?): Boolean {
        val c = code?.trim()?.lowercase() ?: return false
        if (c.isEmpty() || c == "und" || c == "unknown") return false
        if (c in CN_CODES) return true
        return c.startsWith("zh") || c.startsWith("chi") ||
            c.startsWith("zho") || c.startsWith("cmn") || c.startsWith("yue")
    }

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
