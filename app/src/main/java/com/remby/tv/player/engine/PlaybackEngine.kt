package com.remby.tv.player.engine

import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player

interface PlaybackEngine : AutoCloseable {

    val player: Player

    val selectedAudioFormat: Format?

    val bandwidthMbps: Double?

    fun prepare(mediaItem: MediaItem, startPositionMs: Long)

    fun play()

    override fun close()
}
