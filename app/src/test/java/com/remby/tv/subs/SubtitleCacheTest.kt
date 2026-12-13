package com.remby.tv.subs

import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SubtitleCacheTest {

    private val dir = Files.createTempDirectory("subs").toFile()
    private val cache = SubtitleCache(dir)

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun `saved subtitle is found again`() {
        cache.save("abc", "zh", "srt", "1\n00:00:01,000 --> 00:00:02,000\n你好\n".toByteArray())
        val hit = assertNotNull(cache.hit("abc", "zh"))
        assertEquals("srt", hit.ext)
        assertTrue(hit.file.readText().contains("你好"))
    }

    @Test
    fun `different language is a separate entry`() {
        cache.save("abc", "zh", "srt", "x --> y".toByteArray())
        assertNull(cache.hit("abc", "en"))
    }

    @Test
    fun `save clears a previous miss`() {
        cache.markMiss("abc", "zh")
        assertTrue(cache.missFresh("abc", "zh"))
        cache.save("abc", "zh", "srt", "x --> y".toByteArray())
        assertTrue(!cache.missFresh("abc", "zh"))
    }

    @Test
    fun `miss is not a hit`() {
        cache.markMiss("abc", "zh")
        assertNull(cache.hit("abc", "zh"))
    }

    @Test
    fun `clear removes everything`() {
        cache.save("abc", "zh", "srt", "x --> y".toByteArray())
        cache.clear()
        assertNull(cache.hit("abc", "zh"))
        assertEquals(0L, cache.sizeBytes())
    }

    @Test
    fun `saving a new format replaces the old one`() {
        cache.save("abc", "zh", "srt", "x --> y".toByteArray())
        cache.save("abc", "zh", "ass", "[Events] Dialogue: 0".toByteArray())
        assertEquals("ass", assertNotNull(cache.hit("abc", "zh")).ext)
        assertEquals(1, dir.listFiles()?.count { it.extension in setOf("srt", "ass") })
    }
}
