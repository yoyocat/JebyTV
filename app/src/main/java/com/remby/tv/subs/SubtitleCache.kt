package com.remby.tv.subs

import java.io.File

class SubtitleCache(private val dir: File) {

    companion object {
        const val MISS_TTL_MS = 7L * 24 * 3600 * 1000
        const val MAX_BYTES = 20L * 1024 * 1024
        private val EXTS = listOf("srt", "ass", "ssa", "vtt")
        private val SAFE = Regex("[^A-Za-z0-9_-]")
    }

    data class Entry(val file: File, val ext: String, val meta: String?)

    fun hit(itemId: String, lang: String): Entry? {
        val base = key(itemId, lang)
        for (ext in EXTS) {
            val f = File(dir, "$base.$ext")
            if (f.isFile && f.length() > 0L) {
                return Entry(f, ext, File(dir, "$base.json").takeIf { it.isFile }?.readText())
            }
        }
        return null
    }

    @Synchronized
    fun save(itemId: String, lang: String, ext: String, bytes: ByteArray, meta: String) {
        if (bytes.isEmpty()) return
        dir.mkdirs()
        val base = key(itemId, lang)
        EXTS.forEach { File(dir, "$base.$it").delete() }
        File(dir, "$base.$ext").writeBytes(bytes)
        File(dir, "$base.json").writeText(meta)
        File(dir, "$base.miss").delete()
        trim()
    }

    fun missFresh(itemId: String, lang: String): Boolean {
        val f = File(dir, "${key(itemId, lang)}.miss")
        if (!f.isFile) return false
        val at = f.readText().trim().toLongOrNull() ?: return false
        return System.currentTimeMillis() - at < MISS_TTL_MS
    }

    @Synchronized
    fun markMiss(itemId: String, lang: String) {
        dir.mkdirs()
        File(dir, "${key(itemId, lang)}.miss").writeText(System.currentTimeMillis().toString())
    }

    @Synchronized
    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    fun sizeBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    private fun trim() {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_BYTES) return
        files.sortedBy { it.lastModified() }.forEach { f ->
            if (total <= MAX_BYTES) return
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    private fun key(itemId: String, lang: String): String =
        itemId.replace(SAFE, "_") + "-" + lang.replace(SAFE, "_")
}
