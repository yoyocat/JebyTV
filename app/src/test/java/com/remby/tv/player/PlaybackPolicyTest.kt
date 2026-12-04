package com.remby.tv.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaybackPolicyTest {

    @Test
    fun `single source produces two attempts`() {
        val plan = PlaybackPolicy.plan(sourceCount = 1)
        assertEquals(
            listOf(PlaybackAttempt(0, 0), PlaybackAttempt(0, 1)),
            plan,
        )
    }

    @Test
    fun `multiple sources follow auto then ffmpeg per source`() {
        val plan = PlaybackPolicy.plan(sourceCount = 3)
        assertEquals(
            listOf(
                PlaybackAttempt(0, 0),
                PlaybackAttempt(0, 1),
                PlaybackAttempt(1, 0),
                PlaybackAttempt(1, 1),
            ),
            plan,
        )
    }

    @Test
    fun `plan is always bounded`() {
        val plan = PlaybackPolicy.plan(sourceCount = 100, startIndex = 50)
        assertTrue(plan.isNotEmpty())
        assertTrue(plan.size <= PlaybackPolicy.MAX_ATTEMPTS)
        assertEquals(PlaybackAttempt(50, 0), plan.first())
    }
}
