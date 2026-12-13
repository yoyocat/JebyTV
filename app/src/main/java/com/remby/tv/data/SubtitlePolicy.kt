package com.remby.tv.data

object SubtitlePolicy {

    fun autoOpens(audioLang: String?, subtitleLang: String): Boolean {
        if (subtitleLang.isEmpty() || subtitleLang == LangPrefs.NONE) return false
        if (LangPrefs.isChinese(subtitleLang)) return true
        return !LangPrefs.matches(audioLang, subtitleLang)
    }

    fun wantsAnyTrack(mode: Int, subtitleLang: String): Boolean =
        mode == 1 && subtitleLang.isNotEmpty() && subtitleLang != LangPrefs.NONE

    fun needsRemote(
        audioLang: String?,
        subtitleLang: String,
        hasMatchingTrack: Boolean,
    ): Boolean {
        if (subtitleLang.isEmpty() || subtitleLang == LangPrefs.NONE) return false
        if (hasMatchingTrack) return false
        return !LangPrefs.matches(audioLang, subtitleLang)
    }
}
