package com.remby.tv.player.engine

import android.content.Context
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.remby.tv.api.Net
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderManager
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderMode
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import java.io.IOException

data class Media3Config(
    val softwareOnly: Boolean,
    val videoNeedsFfmpeg: Boolean,
    val audioNeedsFfmpeg: Boolean,
    val bufferMinMs: Int,
    val bufferMaxMs: Int,
    val token: String?,
)

/**
 * Media3 + FFmpeg 扩展引擎。
 *
 * 行为从 PlayerActivity 原样迁出：硬解优先，必要时全 FFmpeg。
 */
class Media3Engine(
    context: Context,
    config: Media3Config,
) : PlaybackEngine {

    private val bandwidthMeter: BandwidthMeter = DefaultBandwidthMeter.Builder(context).build()
    private val exoPlayer: ExoPlayer = build(context, config, bandwidthMeter)

    override val player: Player get() = exoPlayer

    override val selectedAudioFormat: Format?
        get() = runCatching { exoPlayer.audioFormat }.getOrNull()

    override val bandwidthMbps: Double?
        get() = runCatching { bandwidthMeter.bitrateEstimate }
            .getOrNull()
            ?.takeIf { it > 0L }
            ?.let { it / 1_000_000.0 }

    override fun prepare(mediaItem: MediaItem, startPositionMs: Long) {
        val uri = mediaItem.localConfiguration?.uri?.toString()?.substringBefore('?')
        Log.i(TAG, "engine.prepare uri=$uri start=$startPositionMs")
        exoPlayer.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    override fun play() {
        exoPlayer.play()
    }

    override fun close() {
        exoPlayer.release()
    }

    private companion object {
        const val TAG = "RembyTV"

        fun build(
            context: Context,
            config: Media3Config,
            bandwidthMeter: BandwidthMeter,
        ): ExoPlayer {
            val videoMode = when {
                config.softwareOnly -> DecoderMode.FFMPEG
                config.videoNeedsFfmpeg -> DecoderMode.FFMPEG
                else -> DecoderMode.AUTO
            }
            val audioMode = when {
                config.softwareOnly -> DecoderMode.FFMPEG
                config.audioNeedsFfmpeg -> DecoderMode.FFMPEG
                else -> DecoderMode.AUTO
            }

            val renderers: DefaultRenderersFactory = NextRenderersFactory(context).also { f ->
                f.setEnableDecoderFallback(true)
                f.setDecoderManager(DecoderManager(videoMode, audioMode))
            }

            val okFactory = OkHttpDataSource.Factory(Net.http)
                .setUserAgent(Net.UA)
                .apply {
                    config.token?.takeIf { it.isNotEmpty() }?.let {
                        setDefaultRequestProperties(mapOf("X-Emby-Token" to it))
                    }
                }
            val dsFactory = DefaultDataSource.Factory(context, okFactory)
            // 缓冲档位打出来：这一版改过"什么时候加缓冲"的判据，
            // 出问题时一眼能看出用的是 20s/45s 还是加大过的档。
            Log.i(
                TAG,
                "engine buffer=${config.bufferMinMs}/${config.bufferMaxMs}ms soft=${config.softwareOnly}",
            )

            val mediaSourceFactory = DefaultMediaSourceFactory(dsFactory)

            return ExoPlayer.Builder(context, renderers)
                .setMediaSourceFactory(mediaSourceFactory)
                .setBandwidthMeter(bandwidthMeter)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    true,
                )
                .setLoadControl(
                    DefaultLoadControl.Builder()
                        .setBufferDurationsMs(
                            config.bufferMinMs,
                            config.bufferMaxMs,
                            2_500,
                            5_000,
                        )
                        .build()
                )
                .setHandleAudioBecomingNoisy(true)
                .build()
                .also { it.addAnalyticsListener(loggingListener()) }
        }

        fun loggingListener() = object : AnalyticsListener {
            override fun onLoadError(
                eventTime: EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
                error: IOException,
                wasCanceled: Boolean,
            ) {
                Log.w(TAG, "loadError uri=${loadEventInfo.uri} ${error.javaClass.simpleName}: ${error.message}", error)
            }

            override fun onPlayerError(eventTime: EventTime, error: androidx.media3.common.PlaybackException) {
                Log.w(TAG, "playerError ${error.errorCodeName}", error)
            }
        }
    }
}
