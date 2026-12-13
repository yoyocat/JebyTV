package com.remby.tv.subs

import com.remby.tv.data.SourcePicker
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

object SubtitleText {

    private const val MAX_ENTRY_BYTES = 4 * 1024 * 1024
    private const val MAX_ENTRIES = 64
    private val EXTS = setOf("srt", "ass", "ssa", "vtt")

    data class Payload(val ext: String, val bytes: ByteArray, val text: String)

    fun unwrap(raw: ByteArray, hintExt: String?): Payload? {
        if (raw.isEmpty() || raw.size > MAX_ENTRY_BYTES) return null
        if (isZip(raw)) {
            val entry = firstEntry(raw) ?: return null
            return build(entry.first, entry.second)
        }
        val ext = hintExt?.lowercase()?.takeIf { it in EXTS } ?: sniffExt(raw) ?: return null
        return build(raw, ext)
    }

    fun kindOf(ext: String): SourcePicker.SubtitleKind? = when (ext.lowercase()) {
        "srt" -> SourcePicker.SubtitleKind.SRT
        "ass" -> SourcePicker.SubtitleKind.ASS
        "ssa" -> SourcePicker.SubtitleKind.SSA
        "vtt" -> SourcePicker.SubtitleKind.VTT
        else -> null
    }

    fun decode(bytes: ByteArray): String? {
        strict(bytes, Charsets.UTF_8)?.let { return it }
        strict(bytes, Charset.forName("GB18030"))?.let { return it }
        strict(bytes, Charset.forName("Big5"))?.let { return it }
        return null
    }

    private fun build(bytes: ByteArray, ext: String): Payload? {
        if (bytes.isEmpty() || bytes.size > MAX_ENTRY_BYTES) return null
        val kind = kindOf(ext) ?: return null
        val text = decode(bytes)?.trimStart('\uFEFF')?.trim() ?: return null
        if (text.isEmpty()) return null
        if (!SourcePicker.looksLikeSubtitle(kind, text.take(64 * 1024))) return null
        return Payload(ext, text.toByteArray(Charsets.UTF_8), text)
    }

    private fun strict(bytes: ByteArray, cs: Charset): String? = runCatching {
        cs.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun isZip(raw: ByteArray): Boolean =
        raw.size > 4 && raw[0] == 'P'.code.toByte() && raw[1] == 'K'.code.toByte()

    private fun sniffExt(raw: ByteArray): String? {
        val head = String(raw, 0, minOf(raw.size, 4096), Charsets.ISO_8859_1)
        return when {
            head.contains("[Script Info]") || head.contains("[Events]") -> "ass"
            head.contains("WEBVTT") -> "vtt"
            head.contains("-->") -> "srt"
            else -> null
        }
    }

    private fun firstEntry(raw: ByteArray): Pair<ByteArray, String>? {
        runCatching {
            ZipInputStream(ByteArrayInputStream(raw)).use { zip ->
                var seen = 0
                while (seen < MAX_ENTRIES) {
                    val entry = zip.nextEntry ?: return null
                    seen++
                    if (entry.isDirectory) continue
                    val ext = entry.name.substringAfterLast('.', "").lowercase()
                    if (ext !in EXTS) continue
                    if (entry.size > MAX_ENTRY_BYTES) continue
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val n = zip.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_ENTRY_BYTES) return null
                        out.write(buf, 0, n)
                    }
                    if (total == 0) continue
                    return out.toByteArray() to ext
                }
                null
            }
        }.getOrNull()?.let { return it }
        return null
    }
}
