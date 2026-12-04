package com.remby.tv.util

/** Emby 时间单位：1 秒 = 10,000,000 ticks */
const val TICKS_PER_SECOND = 10_000_000L
private const val TICKS_PER_MS = 10_000L

fun Long.ticksToMs(): Long = if (this <= 0L) 0L else this / TICKS_PER_MS

fun Long.msToTicks(): Long = if (this <= 0L) 0L else this * TICKS_PER_MS

/**
 * 播放器时间显示。老人友好：不显示毫秒，不超过 1 小时时不显示小时位。
 * 00:32  /  1:23:45
 */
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

/** 详情页大按钮上的文案：继续播放 01:23:45 / 开始播放 */
fun playButtonText(positionMs: Long): String =
    if (positionMs > 30_000L) "继续播放 ${formatDuration(positionMs)}" else "开始播放"
