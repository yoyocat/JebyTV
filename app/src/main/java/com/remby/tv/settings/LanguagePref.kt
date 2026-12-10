package com.remby.tv.settings

import androidx.annotation.StringRes
import com.remby.tv.R
import com.remby.tv.ui.common.Strings

enum class LanguagePref(@StringRes private val labelRes: Int, val code: String) {
    SYSTEM(R.string.lang_system, ""),
    ORIGINAL(R.string.lang_original, "none"),
    CHINESE(R.string.lang_zh, "zh"),
    ENGLISH(R.string.lang_en, "en"),
    JAPANESE(R.string.lang_ja, "ja"),
    KOREAN(R.string.lang_ko, "ko"),
    FRENCH(R.string.lang_fr, "fr"),
    GERMAN(R.string.lang_de, "de"),
    SPANISH(R.string.lang_es, "es"),
    ITALIAN(R.string.lang_it, "it"),
    PORTUGUESE(R.string.lang_pt, "pt"),
    RUSSIAN(R.string.lang_ru, "ru"),
    ;

    val label: String get() = Strings.get(labelRes)

    companion object {

        fun from(code: String?): LanguagePref =
            entries.firstOrNull { it.code == (code ?: "") } ?: SYSTEM

        fun labelOf(code: String?): String {
            if (code.isNullOrEmpty()) return SYSTEM.label
            return entries.firstOrNull { it.code == code }?.label ?: code.uppercase()
        }

        fun describe(code: String?, systemCode: String): String =
            if (code.isNullOrEmpty()) {
                Strings.get(R.string.lang_follow_with, SYSTEM.label, labelOf(systemCode))
            } else {
                labelOf(code)
            }
    }
}
