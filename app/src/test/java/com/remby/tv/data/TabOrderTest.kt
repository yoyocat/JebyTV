package com.remby.tv.data

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 标签顺序的整理规则。
 *
 * 重点不是"排过序的能排对"，而是**没排过 / 后来新加的库**怎么处理：
 * 服务端加一个库就把用户排好的顺序打乱，这种问题现场很难解释清楚。
 */
class TabOrderTest {

    @Test
    fun `没排过就保持服务端顺序`() {
        val ids = listOf("a", "b", "c")
        assertEquals(ids, TabOrder.apply(ids, emptyList()))
    }

    @Test
    fun `按用户排的顺序`() {
        assertEquals(
            listOf("c", "a", "b"),
            TabOrder.apply(listOf("a", "b", "c"), listOf("c", "a", "b")),
        )
    }

    @Test
    fun `新加的库排在后面，彼此保持原顺序`() {
        assertEquals(
            listOf("c", "a", "b", "d", "e"),
            TabOrder.apply(listOf("a", "b", "c", "d", "e"), listOf("c", "a", "b")),
        )
    }

    @Test
    fun `顺序表里残留的已删库不影响结果`() {
        assertEquals(
            listOf("b", "a"),
            TabOrder.apply(listOf("a", "b"), listOf("gone", "b", "a")),
        )
    }
}
