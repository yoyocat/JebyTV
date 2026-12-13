package com.remby.tv.sync

class CueRenderer(private val cues: List<TimedCue>) {

    val size: Int get() = cues.size

    fun activeAt(positionMs: Long, offsetMs: Long): List<TimedCue> {
        if (cues.isEmpty()) return emptyList()
        val t = positionMs - offsetMs
        var out: ArrayList<TimedCue>? = null
        for (cue in cues) {
            if (cue.startMs > t) break
            if (cue.endMs < t) continue
            if (out == null) out = ArrayList(2)
            out.add(cue)
        }
        return out ?: emptyList()
    }
}
