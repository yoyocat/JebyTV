package com.remby.tv.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    @Test
    fun `soft decode retry is skipped for failures it cannot fix`() {
        assertTrue(PlaybackPolicy.shouldSkipSoftDecode(FailureKind.MIME_UNSUPPORTED))
        assertTrue(PlaybackPolicy.shouldSkipSoftDecode(FailureKind.AUDIO_SINK))
        assertTrue(PlaybackPolicy.shouldSkipSoftDecode(FailureKind.SOURCE))

        assertFalse(PlaybackPolicy.shouldSkipSoftDecode(FailureKind.NETWORK))
        assertFalse(PlaybackPolicy.shouldSkipSoftDecode(FailureKind.RENDERER))
        assertFalse(PlaybackPolicy.shouldSkipSoftDecode(FailureKind.UNKNOWN))
    }

    @Test
    fun `user message differs for retryable and terminal failures`() {
        val network = FailureClassifier.userMessage(FailureKind.NETWORK)
        val format = FailureClassifier.userMessage(FailureKind.MIME_UNSUPPORTED)
        val unknown = FailureClassifier.userMessage(FailureKind.UNKNOWN)

        assertTrue(network.contains("网络"))
        assertTrue(format.contains("格式"))
        assertTrue(unknown.contains("换一部"))
    }
}
