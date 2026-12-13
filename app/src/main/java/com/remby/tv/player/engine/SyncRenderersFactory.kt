package com.remby.tv.player.engine

import android.content.Context
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.remby.tv.sync.EnvelopeSink
import com.remby.tv.sync.SpeechEnvelope
import com.remby.tv.sync.SyncProbe
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory

class SyncRenderersFactory(
    context: Context,
    private val envelope: SpeechEnvelope,
    private val probe: SyncProbe,
) : NextRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink {
        val tee = TeeAudioProcessor(EnvelopeSink(envelope) { probe.positionMs })
        return DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .setAudioProcessors(arrayOf(tee))
            .build()
    }
}
