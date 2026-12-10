package com.remby.tv.player

import androidx.media3.common.PlaybackException
import com.remby.tv.R
import com.remby.tv.ui.common.Strings

enum class FailureKind {
    NETWORK,
    RENDERER,
    MIME_UNSUPPORTED,
    AUDIO_SINK,
    SOURCE,
    UNKNOWN,
}

object FailureClassifier {

    fun classify(error: PlaybackException): FailureKind = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_TIMEOUT,
        -> FailureKind.NETWORK

        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        -> FailureKind.RENDERER

        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        -> FailureKind.AUDIO_SINK

        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        -> FailureKind.MIME_UNSUPPORTED

        else -> FailureKind.UNKNOWN
    }

    fun userMessage(kind: FailureKind): String = when (kind) {
        FailureKind.NETWORK -> Strings.get(R.string.player_fail_network)
        FailureKind.RENDERER,
        FailureKind.MIME_UNSUPPORTED,
        -> Strings.get(R.string.player_fail_format)

        FailureKind.AUDIO_SINK -> Strings.get(R.string.player_fail_audio)
        FailureKind.SOURCE -> Strings.get(R.string.player_fail_source)
        FailureKind.UNKNOWN -> Strings.get(R.string.player_fail_unknown)
    }
}
