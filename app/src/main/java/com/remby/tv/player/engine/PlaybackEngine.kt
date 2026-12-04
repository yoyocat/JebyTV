package com.remby.tv.player.engine

import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * 播放引擎抽象。
 *
 * 当前只有 Media3 实现；将来 Pro 档可以在不改动 Activity 的前提下接入 libmpv。
 */
interface PlaybackEngine : AutoCloseable {

    /** 供 PlayerView 绑定、供上层读取位置和状态的播放器 */
    val player: Player

    /** 绑定媒体并进入可播放状态 */
    fun prepare(mediaItem: MediaItem, startPositionMs: Long)

    /** 开始播放 */
    fun play()

    /** 释放底层资源 */
    override fun close()
}
