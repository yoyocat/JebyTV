package com.remby.tv.settings

import kotlin.test.Test
import kotlin.test.assertEquals

class SkipOutroTest {

    @Test
    fun `steps start at off and end at three minutes`() {
        assertEquals(0, SkipOutro.steps.first())
        assertEquals(180, SkipOutro.steps.last())
    }

    @Test
    fun `steps are strictly increasing`() {
        assertEquals(SkipOutro.steps.sorted(), SkipOutro.steps)
        assertEquals(SkipOutro.steps.distinct(), SkipOutro.steps)
    }

    @Test
    fun `next wraps back to off`() {
        assertEquals(0, SkipOutro.next(180))
    }

    @Test
    fun `next moves one step up`() {
        assertEquals(45, SkipOutro.next(30))
    }

    @Test
    fun `unknown value falls back to off`() {
        assertEquals(0, SkipOutro.next(37))
    }

    @Test
    fun `label reads off at zero and seconds otherwise`() {
        assertEquals("关", SkipOutro.label(0))
        assertEquals("180 秒", SkipOutro.label(180))
    }
}
