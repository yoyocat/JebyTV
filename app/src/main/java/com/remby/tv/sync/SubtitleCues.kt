package com.remby.tv.sync

data class TimedCue(val startMs: Long, val endMs: Long, val text: String)

object SubtitleCues {

    private val TIME = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})")
    private val ASS_TIME = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})\\.(\\d{1,2})")
    private val ASS_TAG = Regex("\\{[^}]*}")

    fun parse(text: String, ext: String): List<TimedCue> = when (ext.lowercase()) {
        "ass", "ssa" -> parseAss(text)
        else -> parseSrt(text)
    }

    fun parseSrt(text: String): List<TimedCue> {
        val out = ArrayList<TimedCue>(256)
        val blocks = text.replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n[ \t]*\n"))
        for (block in blocks) {
            val lines = block.trim().lines()
            val idx = lines.indexOfFirst { it.contains("-->") }
            if (idx < 0) continue
            val times = TIME.findAll(lines[idx]).toList()
            if (times.size < 2) continue
            val start = millis(times[0]) ?: continue
            val end = millis(times[1]) ?: continue
            if (end <= start) continue
            val body = lines.drop(idx + 1).joinToString("\n").trim()
            if (body.isEmpty()) continue
            out.add(TimedCue(start, end, body))
        }
        return out.sortedBy { it.startMs }
    }

    fun parseAss(text: String): List<TimedCue> {
        val out = ArrayList<TimedCue>(256)
        for (line in text.lines()) {
            if (!line.startsWith("Dialogue:", true)) continue
            val parts = line.substringAfter(':').split(',')
            if (parts.size < 10) continue
            val start = assMillis(parts[1].trim()) ?: continue
            val end = assMillis(parts[2].trim()) ?: continue
            if (end <= start) continue
            val body = parts.drop(9)
                .joinToString(",")
                .replace(ASS_TAG, "")
                .replace("\\N", "\n")
                .trim()
            if (body.isEmpty()) continue
            out.add(TimedCue(start, end, body))
        }
        return out.sortedBy { it.startMs }
    }

    private fun millis(m: MatchResult): Long? {
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        val s = m.groupValues[3].toIntOrNull() ?: return null
        val frac = m.groupValues[4].padEnd(3, '0').take(3).toIntOrNull() ?: return null
        return h * 3_600_000L + min * 60_000L + s * 1_000L + frac
    }

    private fun assMillis(raw: String): Long? {
        val m = ASS_TIME.find(raw) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        val s = m.groupValues[3].toIntOrNull() ?: return null
        val cs = m.groupValues[4].padEnd(2, '0').take(2).toIntOrNull() ?: return null
        return h * 3_600_000L + min * 60_000L + s * 1_000L + cs * 10L
    }
}
