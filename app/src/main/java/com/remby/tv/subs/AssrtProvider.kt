package com.remby.tv.subs

import android.util.Log
import com.remby.tv.api.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class AssrtProvider(private val token: String) : SubtitleProvider {

    override val id: String = ID

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    override suspend fun search(query: SubtitleQuery): List<SubtitleCandidate> =
        withContext(Dispatchers.IO) {
            if (token.isBlank()) return@withContext emptyList()
            val q = buildString {
                append(query.name)
                if (query.isEpisode) append(" S%02dE%02d".format(query.season, query.episode))
            }
            val url = "$BASE/sub/search?token=$token&q=${URLEncoder.encode(q, "UTF-8")}" +
                "&cnt=$PAGE_SIZE&pos=0"
            val text = get(url) ?: return@withContext emptyList()
            parseSearch(text)
        }

    override suspend fun download(candidate: SubtitleCandidate): ByteArray? =
        withContext(Dispatchers.IO) {
            val id = candidate.url.removePrefix(PREFIX)
            if (id.isEmpty()) return@withContext null
            val detail = get("$BASE/sub/detail?token=$token&id=$id") ?: return@withContext null
            val fileUrl = firstFileUrl(detail) ?: return@withContext null
            fetch(fileUrl)
        }

    internal fun parseSearch(text: String): List<SubtitleCandidate> {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        if (!ok(root)) return emptyList()
        val sub = root["sub"] as? JsonObject ?: return emptyList()
        val arr = sub["subs"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = (o["id"] as? JsonPrimitive)?.intOrNull?.toString() ?: return@mapNotNull null
            val native = o.str("native_name").orEmpty()
            val videoname = o.str("videoname").orEmpty()
            SubtitleCandidate(
                provider = id,
                title = native,
                releaseName = videoname.ifBlank { native },
                language = "zh",
                url = PREFIX + id,
                releaseComparable = comparable(videoname),
            )
        }
    }

    private fun comparable(videoname: String): Boolean {
        if (videoname.isBlank()) return false
        if (SCENE_HINT.containsMatchIn(videoname)) return true
        return LATIN_WORD.containsMatchIn(videoname) && YEAR.containsMatchIn(videoname)
    }

    internal fun firstFileUrl(text: String): String? {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        if (!ok(root)) return null
        val sub = root["sub"] as? JsonObject ?: return null
        val arr = sub["subs"] as? JsonArray ?: return null
        val urls = ArrayList<String>(4)
        for (el in arr) {
            val files = (el as? JsonObject)?.get("filelist") as? JsonArray ?: continue
            for (f in files) {
                val url = (f as? JsonObject)?.str("url")?.takeIf { it.isNotBlank() } ?: continue
                urls.add(url)
            }
        }
        urls.firstOrNull { isSubtitleUrl(it) }?.let { return it }
        urls.firstOrNull()?.let { return it }
        for (el in arr) {
            val url = (el as? JsonObject)?.str("url")?.takeIf { it.isNotBlank() }
            if (url != null) return url
        }
        return null
    }

    private fun isSubtitleUrl(url: String): Boolean =
        url.substringBefore('?').substringAfterLast('.', "").lowercase() in SUB_EXT

    private fun fetch(url: String): ByteArray? {
        val full = if (url.startsWith("http")) url else "$BASE$url"
        return runCatching {
            val request = Request.Builder().url(full).header("User-Agent", Net.UA).build()
            client().newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "assrt download http ${resp.code}")
                    return@use null
                }
                val body = resp.body ?: return@use null
                if (body.contentLength() > MAX_BYTES) return@use null
                body.bytes().takeIf { it.size <= MAX_BYTES }
            }
        }.getOrNull()
    }

    private fun get(url: String): String? = runCatching {
        val request = Request.Builder().url(url).header("User-Agent", Net.UA).build()
        client().newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "assrt http ${resp.code}")
                return@use null
            }
            resp.body?.string()?.takeIf { it.length <= MAX_TEXT }
        }
    }.getOrNull()

    private fun ok(root: JsonObject): Boolean =
        (root["status"] as? JsonPrimitive)?.intOrNull == 0

    private fun client() = Net.http.newBuilder()
        .callTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    companion object {
        const val ID = "assrt"
        private const val TAG = "JebyTV"
        private const val BASE = "https://api.assrt.net/v1"
        private const val PREFIX = "assrt:"
        private const val TIMEOUT_MS = 7_000L
        private const val MAX_BYTES = 4 * 1024 * 1024
        private const val MAX_TEXT = 512 * 1024
        private const val PAGE_SIZE = 10
        private val SUB_EXT = setOf("srt", "ass", "ssa", "vtt")
        private val SCENE_HINT = Regex(
            "(?i)2160p|1080p|720p|576p|480p|blu-?ray|bdrip|brrip|web-?dl|webrip|hdtv|dvdrip|remux",
        )
        private val LATIN_WORD = Regex("[A-Za-z]{3,}")
        private val YEAR = Regex("(?<![0-9])(?:19|20)\\d{2}(?![0-9])")
    }
}
