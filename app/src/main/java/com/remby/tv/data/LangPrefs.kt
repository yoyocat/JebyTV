package com.remby.tv.data

import com.remby.tv.api.model.MediaStream

object LangPrefs {

    const val NONE = "none"

    private val ALIASES: Map<String, List<String>> = mapOf(
        "zh" to listOf(
            "chi", "zho", "cmn", "yue", "chs", "cht",
            "zh-cn", "zh-tw", "zh-hk", "zh-sg", "zh-hans", "zh-hant", "zh_cn", "zh_tw",
        ),
        "en" to listOf("eng"),
        "ja" to listOf("jpn"),
        "ko" to listOf("kor"),
        "fr" to listOf("fre", "fra"),
        "de" to listOf("ger", "deu"),
        "es" to listOf("spa"),
        "it" to listOf("ita"),
        "pt" to listOf("por"),
        "ru" to listOf("rus"),
    )

    private val WORDS: Map<String, List<String>> = mapOf(
        "zh" to listOf(
            "中文", "国语", "國語", "汉语", "漢語", "普通话", "普通話",
            "简体", "簡體", "繁体", "繁體", "粤语", "粵語",
            "中字", "简中", "繁中", "chinese", "mandarin", "cantonese",
        ),
        "en" to listOf("英文", "英语", "英語", "english"),
        "ja" to listOf("日文", "日语", "日本語", "japanese"),
        "ko" to listOf("韩文", "韩语", "한국어", "korean"),
        "fr" to listOf("法文", "法语", "français", "french"),
        "de" to listOf("德文", "德语", "deutsch", "german"),
        "es" to listOf("西班牙语", "西班牙文", "español", "spanish"),
        "it" to listOf("意大利语", "意大利文", "italiano", "italian"),
        "pt" to listOf("葡萄牙语", "葡萄牙文", "português", "portuguese"),
        "ru" to listOf("俄语", "俄文", "русский", "russian"),
    )

    fun codesFor(lang: String): Array<String> {
        if (lang.isEmpty() || lang == NONE) return emptyArray()
        return (listOf(lang) + ALIASES[lang].orEmpty()).distinct().toTypedArray()
    }

    private fun normalize(code: String?): String? {
        val c = code?.trim()?.lowercase() ?: return null
        if (c.isEmpty() || c == "und" || c == "unknown") return null
        return c
    }

    fun matches(code: String?, lang: String): Boolean {
        if (lang.isEmpty() || lang == NONE) return false
        val c = normalize(code) ?: return false
        val want = lang.lowercase()
        if (c == want) return true
        if (c.startsWith("$want-") || c.startsWith("${want}_")) return true
        return ALIASES[want].orEmpty().any { alias ->
            c == alias || c.startsWith("$alias-") || c.startsWith("${alias}_")
        }
    }

    fun matchesText(text: String?, lang: String): Boolean {
        if (lang.isEmpty() || lang == NONE) return false
        val t = text?.lowercase() ?: return false
        if (t.isEmpty()) return false
        return WORDS[lang].orEmpty().any { t.contains(it) }
    }

    fun matchesStream(s: MediaStream?, lang: String): Boolean {
        if (s == null) return false
        return matches(s.language, lang) ||
            matchesText(s.displayTitle, lang) ||
            matchesText(s.language, lang)
    }

    fun isChinese(code: String?): Boolean = matches(code, "zh")

    fun isChineseText(text: String?): Boolean = matchesText(text, "zh")

    fun isChineseStream(s: MediaStream?): Boolean = matchesStream(s, "zh")
}
