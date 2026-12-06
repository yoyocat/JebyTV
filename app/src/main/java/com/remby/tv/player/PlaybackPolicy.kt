package com.remby.tv.player

data class PlaybackAttempt(
    val sourceIndex: Int,
    val softLevel: Int,
)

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
