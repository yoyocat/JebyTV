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
        // 换软解救不了这几类：容器解不开、音频输出拿不下、片源本身坏了
        assertTrue(PlaybackPolicy.shouldSkipSoftDecode(FailureKind.MIME_UNSUPPORTED))
        assertTrue(PlaybackPolicy.shouldSkipSoftDecode(FailureKind.AUDIO_SINK))
        assertTrue(PlaybackPolicy.shouldSkipSoftDecode(FailureKind.SOURCE))

        // 网络问题恰恰要靠"重建播放器再拉一次"来恢复，不能跳
        assertFalse(PlaybackPolicy.shouldSkipSoftDecode(FailureKind.NETWORK))
        // 硬解这条管线挂了才是软解该出场的时候
        assertFalse(PlaybackPolicy.shouldSkipSoftDecode(FailureKind.RENDERER))
        assertFalse(PlaybackPolicy.shouldSkipSoftDecode(FailureKind.UNKNOWN))
    }

    @Test
    fun `user message differs for retryable and terminal failures`() {
        val network = FailureClassifier.userMessage(FailureKind.NETWORK)
        val format = FailureClassifier.userMessage(FailureKind.MIME_UNSUPPORTED)
        val unknown = FailureClassifier.userMessage(FailureKind.UNKNOWN)

        // 网络问题是"再试一次"，格式问题是"换一部"，两者不能混
        assertTrue(network.contains("网络"))
        assertTrue(format.contains("格式"))
        assertTrue(unknown.contains("换一部"))
    }
}
