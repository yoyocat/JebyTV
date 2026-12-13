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
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.remby.tv.api.Net
import com.remby.tv.sync.SpeechEnvelope
import com.remby.tv.sync.SyncProbe
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderManager
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderMode
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import java.io.IOException

data class Media3Config(
    val softwareOnly: Boolean,
    val videoNeedsFfmpeg: Boolean,
    val audioNeedsFfmpeg: Boolean,
    val bitrateBps: Long,
    val bufferMinMs: Int,
    val bufferMaxMs: Int,
    val backBufferMs: Int,
    val targetBufferBytes: Int,
    val token: String?,
    val modernAuth: Boolean = false,
    val syncEnvelope: SpeechEnvelope? = null,
    val syncProbe: SyncProbe? = null,
)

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
        const val TAG = "JebyTV"

        const val SLOW_LOAD_MS = 2_000L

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

            val envelope = config.syncEnvelope
            val probe = config.syncProbe
            val renderers: DefaultRenderersFactory = (
                if (envelope != null && probe != null) {
                    SyncRenderersFactory(context, envelope, probe)
                } else {
                    NextRenderersFactory(context)
                }
                ).also { f ->
                f.setEnableDecoderFallback(true)
                f.setDecoderManager(DecoderManager(videoMode, audioMode))
            }

            val okFactory = OkHttpDataSource.Factory(Net.http)
                .setUserAgent(Net.UA)
                .apply {
                    config.token?.takeIf { it.isNotEmpty() }?.let { token ->
                        setDefaultRequestProperties(
                            if (config.modernAuth) {
                                mapOf("Authorization" to "MediaBrowser Token=\"$token\"")
                            } else {
                                mapOf("X-Emby-Token" to token)
                            },
                        )
                    }
                }
            val dsFactory = DefaultDataSource.Factory(context, okFactory)
            Log.i(
                TAG,
                "engine buffer=${config.bufferMinMs}/${config.bufferMaxMs}ms " +
                    "back=${config.backBufferMs}ms br=${config.bitrateBps} " +
                    "cap=${config.targetBufferBytes / 1024 / 1024}MB " +
                    "soft=${config.softwareOnly}",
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
                        .setBackBuffer(config.backBufferMs, true)
                        .setTargetBufferBytes(config.targetBufferBytes)
                        .build()
                )
                .setSeekParameters(SeekParameters.CLOSEST_SYNC)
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

            override fun onLoadCompleted(
                eventTime: EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
            ) {
                if (loadEventInfo.loadDurationMs >= SLOW_LOAD_MS) {
                    Log.w(
                        TAG,
                        "slowLoad bytes=${loadEventInfo.bytesLoaded} ms=${loadEventInfo.loadDurationMs}",
                    )
                }
            }

            override fun onVideoDecoderInitialized(
                eventTime: EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                Log.i(TAG, "decoder=$decoderName init=${initializationDurationMs}ms")
            }

            override fun onVideoInputFormatChanged(
                eventTime: EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?,
            ) {
                Log.i(
                    TAG,
                    "video ${format.sampleMimeType} ${format.width}x${format.height}@${format.frameRate}",
                )
            }

            override fun onDroppedVideoFrames(
                eventTime: EventTime,
                droppedFrames: Int,
                elapsedMs: Long,
            ) {
                Log.w(TAG, "droppedFrames=$droppedFrames in ${elapsedMs}ms")
            }

            override fun onPlayerError(eventTime: EventTime, error: androidx.media3.common.PlaybackException) {
                Log.w(TAG, "playerError ${error.errorCodeName}", error)
            }
        }
    }
}
