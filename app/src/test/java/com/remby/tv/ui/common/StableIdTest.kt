package com.remby.tv.ui.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StableIdTest {

    @Test
    fun `同一个 id 永远得到同一个值`() {
        assertEquals(stableIdOf("2574320"), stableIdOf("2574320"))
        assertEquals(stableIdOf("abc-def"), stableIdOf("abc-def"))
    }

    @Test
    fun `空 id 返回 0，且不占用 NO_ID`() {
        assertEquals(0L, stableIdOf(null))
        assertEquals(0L, stableIdOf(""))
        assertTrue(stableIdOf("x") >= 0)
    }

    @Test
    fun `结果永远是非负数`() {
        for (i in 0 until 5000) {
            assertTrue(stableIdOf("id-$i") >= 0, "id-$i 产出了负数")
        }
    }

    @Test
    fun `五万个 id 不撞车`() {
        val n = 50_000
        val seen = HashSet<Long>(n * 2)
        for (i in 0 until n) {
            val id = "e${i}0a4f9c2b7d15"
            assertTrue(seen.add(stableIdOf(id)), "撞车了：$id")
        }
        assertEquals(n, seen.size)
    }

    @Test
    fun `相近的 id 会散开`() {
        assertTrue(stableIdOf("2574320") != stableIdOf("2574321"))
        assertTrue(stableIdOf("a") != stableIdOf("b"))
    }
}
