package com.remby.tv.util

import kotlin.test.Test
import kotlin.test.assertEquals

class RuntimeLabelTest {

    private fun ms(minutes: Int): Long = minutes * 60_000L

    @Test
    fun `hours and minutes are both spelled out`() {
        assertEquals("2小时15分", runtimeLabel(ms(135)))
    }

    @Test
    fun `whole hours drop the minutes part`() {
        assertEquals("2小时", runtimeLabel(ms(120)))
    }

    @Test
    fun `under an hour stays in minutes`() {
        assertEquals("45分", runtimeLabel(ms(45)))
    }

    @Test
    fun `unknown runtime renders nothing`() {
        assertEquals("", runtimeLabel(0L))
        assertEquals("", runtimeLabel(-1L))
    }

    @Test
    fun `seconds do not round up into a minute`() {
        assertEquals("", runtimeLabel(59_000L))
    }
}
