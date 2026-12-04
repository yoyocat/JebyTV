package com.remby.tv.player

import android.util.Log
import java.util.ArrayDeque

/**
 * 播放诊断记录。
 *
 * 只存分类与位置信息，不存 token、设备 ID 或服务器地址。
 * 当前先落 logcat 与内存，后续可接导出入口。
 */
object Diagnostics {

    private const val TAG = "RembyTV"
    private const val MAX_ENTRIES = 50

    data class Entry(
        val timeMs: Long,
        val reason: String,
        val kind: FailureKind,
        val sourceIndex: Int,
        val softLevel: Int,
    )

    private val entries = ArrayDeque<Entry>()

    @Synchronized
    fun record(
        reason: String,
        kind: FailureKind = FailureKind.UNKNOWN,
        sourceIndex: Int = -1,
        softLevel: Int = -1,
    ) {
        val entry = Entry(
            timeMs = System.currentTimeMillis(),
            reason = reason,
            kind = kind,
            sourceIndex = sourceIndex,
            softLevel = softLevel,
        )
        entries.addLast(entry)
        while (entries.size > MAX_ENTRIES) entries.removeFirst()
        Log.w(TAG, "diagnostic kind=${entry.kind} source=$sourceIndex soft=$softLevel reason=$reason")
    }

    @Synchronized
    fun dump(): String = buildString {
        append("RembyTV playback diagnostics\n")
        if (entries.isEmpty()) {
            append("(empty)\n")
            return@buildString
        }
        for (e in entries) {
            append("${e.timeMs} kind=${e.kind} source=${e.sourceIndex} soft=${e.softLevel} reason=${e.reason}\n")
        }
    }

    @Synchronized
    fun clear() = entries.clear()
}
