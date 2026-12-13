package com.remby.tv.subs

import android.util.Log
import com.remby.tv.api.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class SubdlProvider(private val apiKey: String) : SubtitleProvider {

    override val id: String = ID

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    override suspend fun search(query: SubtitleQuery): List<SubtitleCandidate> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) return@withContext emptyList()
            val url = buildUrl(query)
            val text = get(url, SEARCH_TIMEOUT_MS) ?: return@withContext emptyList()
            parse(text, query.languages)
        }

    override suspend fun download(candidate: SubtitleCandidate): ByteArray? =
        withContext(Dispatchers.IO) {
            val full = if (candidate.url.startsWith("http")) {
                candidate.url
            } else {
                DOWNLOAD_HOST + candidate.url
            }
            val request = Request.Builder().url(full).header("User-Agent", Net.UA).build()
            runCatching {
                client(DOWNLOAD_TIMEOUT_MS).newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body ?: return@use null
                    if (body.contentLength() > MAX_BYTES) return@use null
                    body.bytes().takeIf { it.size <= MAX_BYTES }
                }
            }.getOrNull()
        }

    private fun buildUrl(query: SubtitleQuery): String {
        val sb = StringBuilder(BASE)
        sb.append("?api_key=").append(apiKey)
        when {
            !query.imdbId.isNullOrBlank() -> sb.append("&imdb_id=").append(query.imdbId)
            !query.tmdbId.isNullOrBlank() -> sb.append("&tmdb_id=").append(query.tmdbId)
            else -> sb.append("&film_name=").append(encode(query.name))
        }
        query.year?.takeIf { it > 1900 }?.let { sb.append("&year=").append(it) }
        if (query.isEpisode) {
            sb.append("&type=tv")
            sb.append("&season_number=").append(query.season)
            sb.append("&episode_number=").append(query.episode)
        } else {
            sb.append("&type=movie")
        }
        sb.append("&languages=").append(query.languages.joinToString(","))
        sb.append("&subs_per_page=").append(PAGE_SIZE)
        sb.append("&releases=1")
        return sb.toString()
    }

    internal fun parse(text: String, languages: List<String>): List<SubtitleCandidate> {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        if (!root.flag("status")) return emptyList()
        val arr = root["subtitles"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val url = o.str("url")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val lang = o.str("language")?.lowercase()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (languages.none { it.equals(lang, true) }) return@mapNotNull null
            val release = o.str("release_name").orEmpty().ifBlank { o.str("name").orEmpty() }
            SubtitleCandidate(
                provider = id,
                title = o.str("name").orEmpty(),
                releaseName = release,
                language = lang,
                url = url,
                hearingImpaired = o.flag("hi"),
                fps = o["fps"]?.let { (it as? JsonPrimitive)?.doubleOrNull },
            )
        }
    }

    private fun get(url: String, timeoutMs: Long): String? = runCatching {
        val request = Request.Builder().url(url).header("User-Agent", Net.UA).build()
        client(timeoutMs).newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "subdl http ${resp.code}")
                return@use null
            }
            resp.body?.string()?.takeIf { it.length <= MAX_TEXT }
        }
    }.getOrNull()

    private fun client(timeoutMs: Long) = Net.http.newBuilder()
        .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .build()

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.flag(key: String): Boolean {
        val p = this[key] as? JsonPrimitive ?: return false
        return p.booleanOrNull ?: (p.contentOrNull == "true")
    }

    companion object {
        const val ID = "subdl"
        private const val TAG = "JebyTV"
        private const val BASE = "https://api.subdl.com/api/v1/subtitles"
        private const val DOWNLOAD_HOST = "https://dl.subdl.com"
        private const val SEARCH_TIMEOUT_MS = 6_000L
        private const val DOWNLOAD_TIMEOUT_MS = 8_000L
        private const val MAX_BYTES = 4 * 1024 * 1024
        private const val MAX_TEXT = 512 * 1024
        private const val PAGE_SIZE = 15
    }
}
