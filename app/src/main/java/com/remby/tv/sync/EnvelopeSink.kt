package com.remby.tv.sync

import androidx.media3.common.C
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.sqrt

class EnvelopeSink(
    private val envelope: SpeechEnvelope,
    private val positionMs: () -> Long,
) : TeeAudioProcessor.AudioBufferSink {

    private var samplesPerCell = 480
    private var channels = 2
    private var usable = true
    private var sum = 0.0
    private var count = 0

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        channels = channelCount.coerceAtLeast(1)
        samplesPerCell = (sampleRateHz / SpeechEnvelope.CELLS_PER_SEC).coerceAtLeast(1)
        usable = encoding == C.ENCODING_PCM_16BIT
        sum = 0.0
        count = 0
        envelope.onFlush(positionMs())
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (!usable || buffer.remaining() < 2) return
        val shorts = buffer.asShortBuffer()
        val perCell = samplesPerCell * channels
        while (shorts.hasRemaining()) {
            val v = shorts.get() / 32768.0
            sum += v * v
            count++
            if (count >= perCell) {
                envelope.push(sqrt(sum / count).toFloat())
                sum = 0.0
                count = 0
            }
        }
    }
}
