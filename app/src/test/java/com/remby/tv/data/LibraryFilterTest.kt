package com.remby.tv.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 多选筛选的参数拼接和持久化。
 *
 * 这里的分隔符是**实测出来的**，不是猜的 —— 写反了不报错，只是"筛完一条都没有"，
 * 所以钉成测试，改坏了能立刻发现。
 */
class LibraryFilterTest {

    @Test
    fun `多个类型用竖线拼成或`() {
        val f = LibraryFilter(genres = setOf("动作", "喜剧"))
        assertEquals("动作|喜剧", f.params()["Genres"])
    }

    @Test
    fun `多个语言用逗号拼成或`() {
        val f = LibraryFilter(languages = setOf("chi", "eng"))
        assertEquals("chi,eng", f.params()["AudioLanguages"])
    }

    @Test
    fun `没选就不发参数`() {
        val p = LibraryFilter.NONE.params()
        assertTrue(p.isEmpty())
    }

    @Test
    fun `选了两项就算有筛选`() {
        assertTrue(LibraryFilter(genres = setOf("动作")).active)
        assertTrue(LibraryFilter(languages = setOf("chi")).active)
        assertTrue(!LibraryFilter.NONE.active)
    }

    @Test
    fun `同样的条件 key 一致，与集合顺序无关`() {
        val a = LibraryFilter(genres = setOf("动作", "喜剧"), languages = setOf("chi", "eng"))
        val b = LibraryFilter(genres = setOf("喜剧", "动作"), languages = setOf("eng", "chi"))
        assertEquals(a.key(), b.key())
    }

    @Test
    fun `编码解码能还原`() {
        val f = LibraryFilter(
            played = "IsUnplayed",
            genres = setOf("动作", "喜剧"),
            year = 0,
            beforeYear = 2020,
            languages = setOf("chi"),
        )
        val back = LibraryFilter.decode(f.encode())
        assertEquals(f, back)
    }

    @Test
    fun `年份、类型、语言三个维度同时生效`() {
        // 面板对这几个参数是"与"的关系，实测 2022 + 喜剧 + 中文 = 10 条
        // （单独：喜剧 6377、中文 1797、2022 年 2190）
        val p = LibraryFilter(genres = setOf("喜剧"), year = 2022, languages = setOf("chi")).params()
        assertEquals("喜剧", p["Genres"])
        assertEquals("chi", p["AudioLanguages"])
        assertEquals("2022-01-01", p["MinPremiereDate"])
        assertEquals("2022-12-31", p["MaxPremiereDate"])
    }

    @Test
    fun `更早只发上限`() {
        val p = LibraryFilter(beforeYear = 2006).params()
        assertEquals("2006-01-01", p["MaxPremiereDate"])
        assertNull(p["MinPremiereDate"])
    }

    @Test
    fun `空条件也能还原`() {
        assertEquals(LibraryFilter.NONE, LibraryFilter.decode(LibraryFilter.NONE.encode()))
    }

    @Test
    fun `脏数据当没设过`() {
        assertNull(LibraryFilter.decode(null))
        assertNull(LibraryFilter.decode(""))
        assertNull(LibraryFilter.decode("只有一段"))
        assertNull(LibraryFilter.decode("a~b~c~d~e~f"))
    }
}
