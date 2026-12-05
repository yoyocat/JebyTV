package com.remby.tv.player

import androidx.media3.common.PlaybackException

enum class FailureKind {
    NETWORK,
    RENDERER,
    MIME_UNSUPPORTED,
    AUDIO_SINK,
    SOURCE,
    UNKNOWN,
}

/** 把 Media3 错误码收敛成可解释、可统计的类别 */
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

    /**
     * 给用户看的一句话。
     *
     * 老人不需要知道 renderer 和 MIME 的区别，但"网络不好"和
     * "这台电视放不了这个格式"必须分开 —— 前者他会重试，后者他该换片。
     */
    fun userMessage(kind: FailureKind): String = when (kind) {
        FailureKind.NETWORK -> "网络不太好\n检查一下网络再试吧"
        FailureKind.RENDERER,
        FailureKind.MIME_UNSUPPORTED,
        -> "这部片子的格式这台电视放不了\n换一部试试吧"

        FailureKind.AUDIO_SINK -> "这台电视解不了这部片子的声音\n换一部试试吧"
        FailureKind.SOURCE -> "服务器上这个片源有问题\n换一部试试吧"
        FailureKind.UNKNOWN -> "这部片子暂时播不了\n换一部试试吧"
    }
}
