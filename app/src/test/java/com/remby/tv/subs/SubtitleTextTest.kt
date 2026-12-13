package com.remby.tv.subs

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SubtitleTextTest {

    private val srt = """
        1
        00:00:01,000 --> 00:00:02,000
        你好，世界

        2
        00:00:03,500 --> 00:00:04,800
        第二句
    """.trimIndent()

    @Test
    fun `plain utf8 srt is accepted`() {
        val p = SubtitleText.unwrap(srt.toByteArray(Charsets.UTF_8), "srt")
        assertNotNull(p)
        assertEquals("srt", p.ext)
        assertTrue(String(p.bytes, Charsets.UTF_8).contains("你好"))
    }

    @Test
    fun `gb18030 srt is transcoded`() {
        val raw = srt.toByteArray(Charset.forName("GB18030"))
        val p = SubtitleText.unwrap(raw, "srt")
        assertNotNull(p)
        assertTrue(String(p.bytes, Charsets.UTF_8).contains("你好，世界"))
    }

    @Test
    fun `zip entry is extracted`() {
        val p = SubtitleText.unwrap(zip("Inception.2010.1080p.srt", srt.toByteArray()), null)
        assertNotNull(p)
        assertEquals("srt", p.ext)
        assertTrue(String(p.bytes, Charsets.UTF_8).contains("第二句"))
    }

    @Test
    fun `zip without subtitle is rejected`() {
        assertNull(SubtitleText.unwrap(zip("readme.txt", "hello".toByteArray()), null))
    }

    @Test
    fun `html error page is rejected`() {
        val html = "<html><body>404 not found</body></html>".toByteArray()
        assertNull(SubtitleText.unwrap(html, "srt"))
    }

    @Test
    fun `ass is recognised by script info`() {
        val ass = """
            [Script Info]
            Title: demo

            [Events]
            Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,你好
        """.trimIndent()
        val p = SubtitleText.unwrap(ass.toByteArray(), null)
        assertNotNull(p)
        assertEquals("ass", p.ext)
    }

    private fun zip(name: String, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry(name))
            z.write(body)
            z.closeEntry()
        }
        return out.toByteArray()
    }
}
