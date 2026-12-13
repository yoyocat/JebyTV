package com.remby.tv.data

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SubtitlePolicyTest {

    @Test
    fun `chinese subtitles open over chinese audio`() {
        assertTrue(SubtitlePolicy.autoOpens("chi", "zh"))
    }

    @Test
    fun `chinese subtitles open over english audio`() {
        assertTrue(SubtitlePolicy.autoOpens("eng", "zh"))
    }

    @Test
    fun `english subtitles stay off over english audio`() {
        assertFalse(SubtitlePolicy.autoOpens("eng", "en"))
    }

    @Test
    fun `english subtitles open over chinese audio`() {
        assertTrue(SubtitlePolicy.autoOpens("chi", "en"))
    }

    @Test
    fun `unknown audio language opens subtitles`() {
        assertTrue(SubtitlePolicy.autoOpens(null, "en"))
    }

    @Test
    fun `no preferred language never opens`() {
        assertFalse(SubtitlePolicy.autoOpens("eng", LangPrefs.NONE))
    }

    @Test
    fun `always-on falls back to any track when the preferred language is missing`() {
        assertTrue(SubtitlePolicy.wantsAnyTrack(mode = 1, subtitleLang = "ja"))
    }

    @Test
    fun `always-on does not fall back when subtitles are turned off`() {
        assertFalse(SubtitlePolicy.wantsAnyTrack(mode = 1, subtitleLang = LangPrefs.NONE))
    }

    @Test
    fun `auto mode never falls back to an arbitrary track`() {
        assertFalse(SubtitlePolicy.wantsAnyTrack(mode = 0, subtitleLang = "ja"))
    }

    @Test
    fun `off mode never falls back to an arbitrary track`() {
        assertFalse(SubtitlePolicy.wantsAnyTrack(mode = 2, subtitleLang = "ja"))
    }

    @Test
    fun `foreign audio without a matching track needs a remote subtitle`() {
        assertTrue(SubtitlePolicy.needsRemote(audioLang = "eng", subtitleLang = "zh", hasMatchingTrack = false))
    }

    @Test
    fun `audio already in the wanted language needs nothing`() {
        assertFalse(SubtitlePolicy.needsRemote(audioLang = "chi", subtitleLang = "zh", hasMatchingTrack = false))
    }

    @Test
    fun `a matching track stops the search`() {
        assertFalse(SubtitlePolicy.needsRemote(audioLang = "eng", subtitleLang = "zh", hasMatchingTrack = true))
    }

    @Test
    fun `subtitles off stops the search`() {
        assertFalse(SubtitlePolicy.needsRemote(audioLang = "eng", subtitleLang = LangPrefs.NONE, hasMatchingTrack = false))
        assertFalse(SubtitlePolicy.needsRemote(audioLang = "eng", subtitleLang = "", hasMatchingTrack = false))
    }

    @Test
    fun `unknown audio language counts as foreign`() {
        assertTrue(SubtitlePolicy.needsRemote(audioLang = null, subtitleLang = "zh", hasMatchingTrack = false))
        assertTrue(SubtitlePolicy.needsRemote(audioLang = "und", subtitleLang = "zh", hasMatchingTrack = false))
    }
}
