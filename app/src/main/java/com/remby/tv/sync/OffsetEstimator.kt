package com.remby.tv.sync

import kotlin.math.abs
import kotlin.math.sqrt

object OffsetEstimator {

    data class Result(val offsetMs: Long, val score: Double, val fromMs: Long, val toMs: Long)

    private const val COARSE_STEP = 10
    private const val MIN_COVERAGE = 0.12
    private const val MIN_ENERGY = 0.015
    private const val MIN_OVERLAP_RATIO = 0.5

    fun estimate(
        window: SpeechEnvelope.Window,
        cues: List<TimedCue>,
        maxOffsetMs: Long = 30_000,
    ): Result? {
        val audio = window.data
        if (audio.size < 400) return null
        val sub = cueVector(cues, window.startMs, audio.size)
        if (sub.count { it > 0f } < audio.size * MIN_COVERAGE) return null
        if (audio.average() < MIN_ENERGY) return null

        val maxLag = (maxOffsetMs / SpeechEnvelope.CELL_MS).toInt().coerceAtMost(audio.size / 2)
        if (maxLag < COARSE_STEP) return null

        val coarseAudio = downsample(audio, COARSE_STEP)
        val coarseSub = downsample(sub, COARSE_STEP)
        val coarseMaxLag = maxLag / COARSE_STEP

        var bestLag = 0
        var bestScore = -1.0
        for (k in -coarseMaxLag..coarseMaxLag) {
            val s = correlate(coarseAudio, coarseSub, k)
            if (s > bestScore) {
                bestScore = s
                bestLag = k
            }
        }
        if (bestScore <= 0.0) return null

        var fineLag = bestLag * COARSE_STEP
        var fineScore = bestScore
        val from = fineLag - COARSE_STEP
        val to = fineLag + COARSE_STEP
        for (lag in from..to) {
            val s = correlate(audio, sub, lag)
            if (s > fineScore) {
                fineScore = s
                fineLag = lag
            }
        }

        if (fineScore <= 0.0) return null
        val endMs = window.startMs + audio.size * SpeechEnvelope.CELL_MS
        return Result(fineLag * SpeechEnvelope.CELL_MS, fineScore, window.startMs, endMs)
    }

    fun cueVector(cues: List<TimedCue>, startMs: Long, cells: Int): FloatArray {
        val out = FloatArray(cells)
        val endMs = startMs + cells * SpeechEnvelope.CELL_MS
        for (cue in cues) {
            if (cue.endMs <= startMs) continue
            if (cue.startMs >= endMs) break
            val s = ((cue.startMs - startMs) / SpeechEnvelope.CELL_MS).toInt().coerceAtLeast(0)
            val e = ((cue.endMs - startMs) / SpeechEnvelope.CELL_MS).toInt().coerceAtMost(cells - 1)
            for (i in s..e) out[i] = 1f
        }
        return out
    }

    fun correlate(audio: FloatArray, sub: FloatArray, lag: Int): Double {
        val from = maxOf(0, -lag)
        val to = minOf(audio.size, sub.size - lag)
        val n = to - from
        if (n < audio.size * MIN_OVERLAP_RATIO) return 0.0

        var sa = 0.0
        var sb = 0.0
        for (i in from until to) {
            sa += audio[i]
            sb += sub[i + lag]
        }
        val ma = sa / n
        val mb = sb / n

        var num = 0.0
        var da = 0.0
        var db = 0.0
        for (i in from until to) {
            val x = audio[i] - ma
            val y = sub[i + lag] - mb
            num += x * y
            da += x * x
            db += y * y
        }
        if (da <= 1e-9 || db <= 1e-9) return 0.0
        return num / sqrt(da * db)
    }

    fun downsample(values: FloatArray, step: Int): FloatArray {
        if (step <= 1) return values
        val n = values.size / step
        val out = FloatArray(n)
        for (i in 0 until n) {
            var sum = 0f
            val base = i * step
            for (j in 0 until step) sum += values[base + j]
            out[i] = sum / step
        }
        return out
    }

    fun agree(a: Long, b: Long, toleranceMs: Long): Boolean = abs(a - b) <= toleranceMs
}
