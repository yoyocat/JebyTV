package com.remby.tv.settings

enum class LanguagePref(val label: String, val code: String) {
    SYSTEM("跟随系统", ""),
    ORIGINAL("不指定", "none"),
    CHINESE("中文", "zh"),
    ENGLISH("英语", "en"),
    JAPANESE("日语", "ja"),
    KOREAN("韩语", "ko"),
    FRENCH("法语", "fr"),
    GERMAN("德语", "de"),
    SPANISH("西班牙语", "es"),
    ITALIAN("意大利语", "it"),
    PORTUGUESE("葡萄牙语", "pt"),
    RUSSIAN("俄语", "ru"),
    ;

    companion object {

        fun from(code: String?): LanguagePref =
            entries.firstOrNull { it.code == (code ?: "") } ?: SYSTEM

        fun labelOf(code: String?): String {
            if (code.isNullOrEmpty()) return SYSTEM.label
            return entries.firstOrNull { it.code == code }?.label ?: code.uppercase()
        }

        fun describe(code: String?, systemCode: String): String =
            if (code.isNullOrEmpty()) "${SYSTEM.label}（${labelOf(systemCode)}）" else labelOf(code)
    }
}
