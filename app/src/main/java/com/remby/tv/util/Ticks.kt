package com.remby.tv.util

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
    if (positionMs > 30_000L) "继续播放 ${formatDuration(positionMs)}" else "开始播放"

/**
 * 该从哪儿续播。刚退出播放器时本机记的位置比服务端新（上报还没落地），
 * 本地有记录就完全采信本地——包括 0：把进度拖回开头再退出，不能又跳回老位置。
 * 看到 95% 以上按看完处理，回到 0，和服务端标记已播放的口径一致。
 */
fun resumePositionMs(serverTicks: Long, localTicks: Long?, totalTicks: Long): Long {
    val best = (localTicks ?: serverTicks).ticksToMs()
    val total = totalTicks.ticksToMs()
    return if (total > 0L && best >= total * 95 / 100) 0L else best
}
