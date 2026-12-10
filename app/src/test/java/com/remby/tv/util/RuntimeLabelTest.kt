package com.remby.tv.util

import kotlin.test.Test
import kotlin.test.assertEquals

class RuntimeLabelTest {

    private fun ms(minutes: Int): Long = minutes * 60_000L

    @Test
    fun `hours and minutes both count`() {
        assertEquals(135, runtimeMinutes(ms(135)))
    }

    @Test
    fun `whole hours keep their minutes at zero`() {
        assertEquals(120, runtimeMinutes(ms(120)))
    }

    @Test
    fun `under an hour stays in minutes`() {
        assertEquals(45, runtimeMinutes(ms(45)))
    }

    @Test
    fun `unknown runtime reads as zero`() {
        assertEquals(0, runtimeMinutes(0L))
        assertEquals(0, runtimeMinutes(-1L))
    }

    @Test
    fun `seconds do not round up into a minute`() {
        assertEquals(0, runtimeMinutes(59_000L))
    }
}
