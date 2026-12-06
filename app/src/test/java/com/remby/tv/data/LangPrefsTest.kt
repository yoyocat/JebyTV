package com.remby.tv.data

import com.remby.tv.api.model.MediaStream
import com.remby.tv.settings.LanguagePref
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LangPrefsTest {

    @Test
    fun `chinese codes are recognised in every spelling`() {
        for (code in listOf("zh", "ZH", "zh-CN", "zh_TW", "chi", "zho", "cmn", "yue", "chs", "cht")) {
            assertTrue("$code should be chinese", LangPrefs.matches(code, "zh"))
        }
    }

    @Test
    fun `other languages match by their own code`() {
        assertTrue(LangPrefs.matches("eng", "en"))
        assertTrue(LangPrefs.matches("EN-US", "en"))
        assertTrue(LangPrefs.matches("jpn", "ja"))
        assertTrue(LangPrefs.matches("ja-JP", "ja"))
        assertFalse(LangPrefs.matches("ja", "en"))
        assertFalse(LangPrefs.matches("eng", "zh"))
    }

    @Test
    fun `unknown and empty codes never match`() {
        assertFalse(LangPrefs.matches(null, "zh"))
        assertFalse(LangPrefs.matches("", "zh"))
        assertFalse(LangPrefs.matches("und", "zh"))
        assertFalse(LangPrefs.matches("unknown", "en"))
    }

    @Test
    fun `no preference matches nothing`() {
        assertFalse(LangPrefs.matches("zh", LangPrefs.NONE))
        assertFalse(LangPrefs.matches("zh", ""))
        assertFalse(LangPrefs.matchesText("中文", LangPrefs.NONE))
    }

    @Test
    fun `track titles are matched by their words`() {
        assertTrue(LangPrefs.matchesText("国语 DTS 5.1", "zh"))
        assertTrue(LangPrefs.matchesText("简中", "zh"))
        assertTrue(LangPrefs.matchesText("English 5.1", "en"))
        assertTrue(LangPrefs.matchesText("日本語", "ja"))
        assertFalse(LangPrefs.matchesText("English", "zh"))
        assertFalse(LangPrefs.matchesText(null, "zh"))
    }

    @Test
    fun `stream matching falls back to the display title`() {
        val byLanguage = MediaStream(language = "chi")
        val byTitle = MediaStream(language = null, displayTitle = "中文字幕")
        val neither = MediaStream(language = "eng", displayTitle = "English")

        assertTrue(LangPrefs.matchesStream(byLanguage, "zh"))
        assertTrue(LangPrefs.matchesStream(byTitle, "zh"))
        assertFalse(LangPrefs.matchesStream(neither, "zh"))
        assertTrue(LangPrefs.matchesStream(neither, "en"))
    }

    @Test
    fun `preferred codes expand to every alias`() {
        val zh = LangPrefs.codesFor("zh").toList()
        assertTrue(zh.contains("zh"))
        assertTrue(zh.contains("chi"))
        assertTrue(zh.contains("zho"))

        assertEquals(listOf("ja", "jpn"), LangPrefs.codesFor("ja").toList())
        assertTrue(LangPrefs.codesFor(LangPrefs.NONE).isEmpty())
        assertTrue(LangPrefs.codesFor("").isEmpty())
    }

    @Test
    fun `language pref resolves codes and labels`() {
        assertEquals(LanguagePref.CHINESE, LanguagePref.from("zh"))
        assertEquals(LanguagePref.ENGLISH, LanguagePref.from("en"))
        assertEquals(LanguagePref.SYSTEM, LanguagePref.from(null))
        assertEquals(LanguagePref.SYSTEM, LanguagePref.from(""))
        assertEquals(LanguagePref.ORIGINAL, LanguagePref.from(LangPrefs.NONE))

        assertEquals("日语", LanguagePref.labelOf("ja"))
        assertEquals("跟随系统（中文）", LanguagePref.describe(null, "zh"))
        assertEquals("英语", LanguagePref.describe("en", "zh"))
    }
}
