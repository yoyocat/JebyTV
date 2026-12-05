package com.remby.tv.player.engine

import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * 播放引擎抽象。
 *
 * 当前只有 Media3 实现。接口刻意只暴露「上层真的要用」的东西：
 * 播放器本身、当前音频格式、prepare / play / close。
 *
 * 注意：这不是一个完整的 mpv 适配层。轨道选择、字幕开关目前都通过
 * [Player.trackSelectionParameters] 走 Media3 的 API，接入 libmpv 时
 * 需要先把这几处也收进接口，别指望换个实现就能直接跑。
 */
interface PlaybackEngine : AutoCloseable {

    /** 供 PlayerView 绑定、供上层读取位置和状态的播放器 */
    val player: Player

    /**
     * 当前选中的音频格式；还没选出来时返回 null。
     *
     * 上层用它判断音轨语言（中文优先）和展示码率，不需要知道底层是 ExoPlayer。
     */
    val selectedAudioFormat: Format?

    /**
     * 引擎自己统计出来的链路码率估计（Mbps）；样本还不够时返回 null。
     *
     * 比另发一条 HTTP 探测请求靠谱：探测连接是和播放**抢**带宽的，
     * 服务端一旦把探测排到后面，读数就会离谱地低。这里的数字来自真实分片下载，
     * 没有额外流量。
     */
    val bandwidthMbps: Double?

    /** 绑定媒体并进入可播放状态 */
    fun prepare(mediaItem: MediaItem, startPositionMs: Long)

    /** 开始播放 */
    fun play()

    /** 释放底层资源 */
    override fun close()
}
