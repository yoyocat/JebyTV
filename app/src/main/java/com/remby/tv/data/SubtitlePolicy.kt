package com.remby.tv.data

object SubtitlePolicy {

    fun autoOpens(audioLang: String?, subtitleLang: String): Boolean {
        if (subtitleLang.isEmpty() || subtitleLang == LangPrefs.NONE) return false
        if (LangPrefs.isChinese(subtitleLang)) return true
        return !LangPrefs.matches(audioLang, subtitleLang)
    }
}
