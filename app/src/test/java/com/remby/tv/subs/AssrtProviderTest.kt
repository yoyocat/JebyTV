package com.remby.tv.subs

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AssrtProviderTest {

    private val provider = AssrtProvider("token")

    @Test
    fun `search parses ids and flags netdisk entries`() {
        val list = provider.parseSearch(SEARCH)
        assertEquals(5, list.size)
        assertEquals("assrt:714169", list[0].url)
        assertEquals("zh", list[0].language)
        assertFalse(list[0].releaseComparable, "netdisk upload has no scene markers")

        val refined = list.first { it.url == "assrt:679247" }
        assertEquals("Inception.2010.1080p.BluRay.x264-REFiNED", refined.releaseName)
        assertTrue(refined.releaseComparable)

        val cn = list.first { it.url == "assrt:603592" }
        assertFalse(cn.releaseComparable, "chinese-only release name is not scene comparable")
    }

    @Test
    fun `search falls back to native name when videoname missing`() {
        val list = provider.parseSearch(SEARCH)
        val noVideoname = list.first { it.url == "assrt:679248" }
        assertEquals("盗梦空间", noVideoname.releaseName)
    }

    @Test
    fun `search rejects non zero status`() {
        assertTrue(provider.parseSearch("""{"status":30001,"msg":"token error"}""").isEmpty())
        assertTrue(provider.parseSearch("not json").isEmpty())
        assertTrue(provider.parseSearch("""{"status":0}""").isEmpty())
    }

    @Test
    fun `detail url falls back to sub url when filelist is empty object`() {
        val url = provider.firstFileUrl(DETAIL_EMPTY_FILELIST)
        assertTrue(url != null && url.contains("/download/714169/"), "was $url")
    }

    @Test
    fun `detail prefers filelist url over sub url`() {
        val url = provider.firstFileUrl(DETAIL_WITH_FILELIST)
        assertEquals("http://file1.assrt.net/download/612777/inner.srt", url)
    }

    @Test
    fun `detail skips readme entry in filelist`() {
        val url = provider.firstFileUrl(DETAIL_FILELIST_WITH_TXT)
        assertEquals("http://file1.assrt.net/onthefly/612777/-/1/a.ass", url)
    }

    private companion object {
        val SEARCH = """
            {"status":0,"sub":{"result":"succeed","subs":[
            {"id":714169,"native_name":"盗梦空间 Inception (2010)","videoname":"盗梦空间国配特效字幕(匹配02.28.08)"},
            {"id":679247,"native_name":"盗梦空间","videoname":"Inception.2010.1080p.BluRay.x264-REFiNED"},
            {"id":679248,"native_name":"盗梦空间"},
            {"id":626317,"native_name":"盗梦空间","videoname":"Inception.2010.UHD.BluRay.1080p.DTS.HDR.x265-TnP"},
            {"id":603592,"native_name":"盗梦空间","videoname":"盗梦空间.2010.国配字幕"}
            ]}}
        """.trimIndent()

        val DETAIL_EMPTY_FILELIST = """
            {"status":0,"sub":{"subs":[{"id":714169,"filelist":{},
            "url":"http://file0.assrt.net/download/714169/x.zip?api=1"}]}}
        """.trimIndent()

        val DETAIL_WITH_FILELIST = """
            {"status":0,"sub":{"subs":[{"id":612777,"filelist":[
            {"url":"http://file1.assrt.net/download/612777/inner.srt"}],
            "url":"http://file0.assrt.net/download/612777/x.zip"}]}}
        """.trimIndent()

        val DETAIL_FILELIST_WITH_TXT = """
            {"status":0,"sub":{"subs":[{"id":612777,"filelist":[
            {"url":"http://file1.assrt.net/onthefly/612777/-/0/readme.txt"},
            {"url":"http://file1.assrt.net/onthefly/612777/-/1/a.ass"}],
            "url":"http://file0.assrt.net/download/612777/x.zip"}]}}
        """.trimIndent()
    }
}
