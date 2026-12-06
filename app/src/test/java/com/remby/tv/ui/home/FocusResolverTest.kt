package com.remby.tv.ui.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 焦点落点的判定规则。
 *
 * 这套规则是拿实际踩过的 bug 换来的，所以每条用例都对着一个真实场景：
 * 网格被 hide 掉焦点却还要往上面放、看完的剧集从「继续观看」消失、
 * 从「最近添加」点进去回来却被拽到上面那排。
 */
class FocusResolverTest {

    private class Fake(
        private val items: Map<Slot, List<String>>,
        private val visible: Set<Slot> = items.keys,
    ) : FocusData {
        override fun isVisible(slot: Slot): Boolean = slot in visible
        override fun count(slot: Slot): Int = items[slot]?.size ?: 0
        override fun indexOf(slot: Slot, id: String): Int = items[slot]?.indexOf(id) ?: -1
    }

    @Test
    fun `没有候选就不动焦点`() {
        val scene = Fake(mapOf(Slot.RECENT to listOf("a", "b")))
        assertNull(resolveFocus(listOf(null), scene))
        assertNull(resolveFocus(emptyList(), scene))
    }

    @Test
    fun `目标区域不可见就跳过，不往 GONE 的列表上放焦点`() {
        // 从分集网格退回首页：网格已经 hide 了，目标却还指着网格里那一集
        val scene = Fake(
            items = mapOf(Slot.GRID to listOf("ep4"), Slot.RECENT to listOf("movie")),
            visible = setOf(Slot.RECENT),
        )
        assertEquals(Hit(Slot.RECENT, 0), resolveFocus(listOf(FocusTarget(Slot.GRID, "ep4")), scene))
    }

    @Test
    fun `目标区域可见但是空的，也算落空`() {
        val scene = Fake(mapOf(Slot.GRID to emptyList()), visible = setOf(Slot.GRID))
        assertNull(resolveFocus(listOf(FocusTarget(Slot.GRID, "ep4")), scene))
    }

    @Test
    fun `id 命中就落在它身上`() {
        val scene = Fake(mapOf(Slot.RECENT to listOf("a", "b", "c")))
        assertEquals(Hit(Slot.RECENT, 2), resolveFocus(listOf(FocusTarget(Slot.RECENT, "c")), scene))
    }

    @Test
    fun `看完的那集从继续观看消失，就落到最近添加那张卡上`() {
        // 这是修复"返回首页焦点跑到继续观看第一张"的那个 bug 的核心用例：
        // 以前的写法是"有继续观看就聚焦第一张"，等于没还原
        val scene = Fake(
            mapOf(
                Slot.CONTINUE to listOf("other1", "other2"),
                Slot.RECENT to listOf("movie", "series"),
            ),
        )
        val hit = resolveFocus(
            listOf(FocusTarget(Slot.CONTINUE, "finished"), FocusTarget(Slot.RECENT, "series")),
            scene,
        )
        assertEquals(Hit(Slot.RECENT, 1), hit)
    }

    @Test
    fun `所有 id 都找不到才退到第一个可见区域的第一条`() {
        val scene = Fake(
            mapOf(
                Slot.CONTINUE to listOf("x"),
                Slot.RECENT to listOf("y"),
            ),
        )
        val hit = resolveFocus(
            listOf(FocusTarget(Slot.CONTINUE, "gone1"), FocusTarget(Slot.RECENT, "gone2")),
            scene,
        )
        assertEquals(Hit(Slot.CONTINUE, 0), hit)
    }

    @Test
    fun `itemId 为空表示这一块的第一条，不再往后试`() {
        val scene = Fake(
            mapOf(Slot.GRID to listOf("ep1", "ep2"), Slot.RECENT to listOf("movie")),
        )
        val hit = resolveFocus(
            listOf(FocusTarget(Slot.GRID), FocusTarget(Slot.RECENT, "movie")),
            scene,
        )
        assertEquals(Hit(Slot.GRID, 0), hit)
    }

    @Test
    fun `高优先级命中就停，后面的候选不参与`() {
        val scene = Fake(mapOf(Slot.CONTINUE to listOf("a"), Slot.RECENT to listOf("b")))
        val hit = resolveFocus(
            listOf(FocusTarget(Slot.CONTINUE, "a"), FocusTarget(Slot.RECENT, "b")),
            scene,
        )
        assertEquals(Hit(Slot.CONTINUE, 0), hit)
    }

    @Test
    fun `不可见的区域即使排在前面也不参与兜底`() {
        // 兜底只能落在"看得见"的区域，否则又会把焦点放到 GONE 的列表上
        val scene = Fake(
            items = mapOf(Slot.CONTINUE to listOf("a"), Slot.RECENT to listOf("b")),
            visible = setOf(Slot.RECENT),
        )
        val hit = resolveFocus(
            listOf(FocusTarget(Slot.CONTINUE, "nope"), FocusTarget(Slot.RECENT, "nope2")),
            scene,
        )
        assertEquals(Hit(Slot.RECENT, 0), hit)
    }
}
