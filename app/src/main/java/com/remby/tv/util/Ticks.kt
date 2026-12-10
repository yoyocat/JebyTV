package com.remby.tv.util

import com.remby.tv.R
import com.remby.tv.ui.common.Strings

const val TICKS_PER_SECOND = 10_000_000L
private const val TICKS_PER_MS = 10_000L

fun Long.ticksToMs(): Long = if (this <= 0L) 0L else this / TICKS_PER_MS

fun Long.msToTicks(): Long = if (this <= 0L) 0L else this * TICKS_PER_MS

fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format("%d:%02d:%02d", h, m, s)
    } else {
        String.format("%02d:%02d", m, s)
    }
}

fun playButtonText(positionMs: Long): String =
    if (positionMs > 30_000L) {
        Strings.get(R.string.play_continue, formatDuration(positionMs))
    } else {
        Strings.get(R.string.play_start)
    }

fun runtimeMinutes(ms: Long): Int {
    if (ms <= 0L) return 0
    val totalMin = ms / 60_000L
    return if (totalMin <= 0L) 0 else totalMin.toInt()
}

fun runtimeLabel(ms: Long): String {
    val totalMin = runtimeMinutes(ms)
    if (totalMin <= 0) return ""
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> Strings.get(R.string.duration_hours_minutes, h, m)
        h > 0 -> Strings.get(R.string.duration_hours, h)
        else -> Strings.get(R.string.duration_minutes, m)
    }
}

fun resumePositionMs(serverTicks: Long, localTicks: Long?, totalTicks: Long): Long {
    val best = (localTicks ?: serverTicks).ticksToMs()
    val total = totalTicks.ticksToMs()
    return if (total > 0L && best >= total * 95 / 100) 0L else best
}
