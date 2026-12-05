package com.remby.tv.player

/**
 * 一次播放尝试。
 *
 * sourceIndex / softLevel 与现有实现一致：
 * softLevel=0 表示 AUTO（硬解优先），1 表示全 FFmpeg 软解。
 */
data class PlaybackAttempt(
    val sourceIndex: Int,
    val softLevel: Int,
)

/**
 * 有界降级策略。
 *
 * 原实现藏在 escalate() 里，靠 softLevel 和 sourceIndex 隐式推进。
 * 这里把它变成显式、可测试的序列，并保证长度有限、必然终止。
 */
object PlaybackPolicy {

    const val MAX_ATTEMPTS = 4

    fun plan(
        sourceCount: Int,
        startIndex: Int = 0,
    ): List<PlaybackAttempt> {
        if (sourceCount <= 0) return emptyList()
        val first = startIndex.coerceIn(0, sourceCount - 1)
        val result = ArrayList<PlaybackAttempt>(MAX_ATTEMPTS)

        result += PlaybackAttempt(first, 0)
        result += PlaybackAttempt(first, 1)
        for (i in first + 1 until sourceCount) {
            result += PlaybackAttempt(i, 0)
            if (result.size >= MAX_ATTEMPTS) break
            result += PlaybackAttempt(i, 1)
            if (result.size >= MAX_ATTEMPTS) break
        }
        return result.take(MAX_ATTEMPTS)
    }

    /**
     * 这一类失败值不值得再换一次解码方式。
     *
     * 换软解只对「硬解这条管线不行」有意义：
     *  - MIME_UNSUPPORTED：容器都解不开，软解一样解不开 → 直接换源
     *  - AUDIO_SINK：电视的音频输出拿不下这条轨，换视频解码器没用 → 换源
     *  - SOURCE：这个片源本身有问题 → 换源
     *
     * NETWORK 不跳：那正是"保位重载"该出场的时候，重建播放器再拉一次
     * 往往就恢复了（方案里的第一步就是它）。
     */
    fun shouldSkipSoftDecode(kind: FailureKind): Boolean = when (kind) {
        FailureKind.MIME_UNSUPPORTED,
        FailureKind.AUDIO_SINK,
        FailureKind.SOURCE,
        -> true

        FailureKind.NETWORK,
        FailureKind.RENDERER,
        FailureKind.UNKNOWN,
        -> false
    }
}
