package com.remby.tv.player

import android.util.Log
import java.io.File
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

    /**
     * 把整份诊断文本写进应用私有目录，返回文件；失败返回 null。
     *
     * 电视上没有"分享"这个概念，所以落成本地文件 + 把路径显示给用户，
     * 他能用文件管理器拷到 U 盘，或者直接用 adb pull 出来。
     *
     * ★ 只写调用方给的文本（分类、位置、档位），不含 token / 设备 ID / 服务器地址。
     */
    fun export(context: android.content.Context, text: String): File? = runCatching {
        // 优先写到外部私有目录：电视上用户能拿文件管理器拷到 U 盘，
        // 没有外部存储时退回内部目录（还能 adb pull）
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        val dir = File(base, "diagnostics")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "diagnostics-${System.currentTimeMillis()}.txt")
        file.writeText(text)
        Log.i(TAG, "diagnostics exported to ${file.absolutePath}")
        file
    }.getOrNull()
}
