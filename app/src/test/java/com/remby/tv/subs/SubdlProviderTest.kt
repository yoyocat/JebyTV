package com.remby.tv.subs

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SubdlProviderTest {

    private val provider = SubdlProvider("KEY")

    private val response = """
        {"status": true,
         "results": [{"sd_id": 2922, "name": "Inception", "type": "movie", "imdb_id": "tt1375666"}],
         "subtitles": [
           {"release_name": "Inception.2010.2160p.BluRay.REMUX.HEVC.DTS-HD.MA.5.1-FGT",
            "name": "SUBDL::inception-chinese-bg-code-3205555.zip",
            "lang": "chinese-bg-code", "author": "sash35",
            "url": "/subtitle/3189589-3205555.zip?api_key=KEY",
            "language": "ZH", "framerate": 0, "fps": null, "hi": false,
            "season": 0, "episode": null, "full_season": false},
           {"release_name": "Inception.2010.720p.BluRay.x264-SPARKS",
            "name": "SUBDL::inception-chs-3205556.zip",
            "lang": "chinese", "author": "someone",
            "url": "/subtitle/3189588-3205556.zip?api_key=KEY",
            "language": "ZH", "framerate": 23.976, "fps": 23.976, "hi": true,
            "season": 0, "episode": null, "full_season": false}
         ],
         "totalPages": 2, "currentPage": 1}
    """.trimIndent()

    @Test
    fun `parses a real response`() {
        val list = provider.parse(response, listOf("ZH"))
        assertEquals(2, list.size)
        assertEquals("zh", list[0].language)
        assertEquals("Inception.2010.2160p.BluRay.REMUX.HEVC.DTS-HD.MA.5.1-FGT", list[0].releaseName)
        assertTrue(list[0].url.startsWith("/subtitle/"))
        assertEquals(false, list[0].hearingImpaired)
        assertEquals(true, list[1].hearingImpaired)
        assertEquals(23.976, list[1].fps)
    }

    @Test
    fun `drops languages that were not asked for`() {
        assertTrue(provider.parse(response, listOf("EN")).isEmpty())
    }

    @Test
    fun `status false yields nothing`() {
        val body = """{"status": false, "subtitles": [], "error": "invalid api key"}"""
        assertTrue(provider.parse(body, listOf("ZH")).isEmpty())
    }

    @Test
    fun `malformed body yields nothing`() {
        assertTrue(provider.parse("<html>502</html>", listOf("ZH")).isEmpty())
    }

    @Test
    fun `missing release name falls back to the archive name`() {
        val body = """{"status": true, "subtitles": [
            {"name": "only-a-name.srt", "language": "ZH", "url": "/x/1.zip"}]}"""
        val list = provider.parse(body, listOf("ZH"))
        assertEquals(1, list.size)
        assertEquals("only-a-name.srt", list[0].releaseName)
    }
}
