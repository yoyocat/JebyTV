package com.remby.tv.api

import android.net.Uri
import com.remby.tv.api.model.AuthResult
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.PlaybackInfo
import com.remby.tv.api.model.QueryResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class EmbyApi(private val client: EmbyClient) {

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        private const val FIELDS = "MediaSources,AlternateMediaSources,MediaStreams,Overview,Chapters"

        private const val FIELDS_LIST = "MediaSources,AlternateMediaSources,Overview"
    }

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    private suspend fun raw(
        path: String,
        method: String = "GET",
        body: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val rb = client.builder(path)
        when (method) {
            "GET" -> rb.get()
            "POST" -> rb.post((body ?: "{}").toRequestBody(JSON_MEDIA))
            "DELETE" -> rb.delete()
            else -> rb.method(method, (body ?: "").toRequestBody(JSON_MEDIA))
        }
        client.http.newCall(rb.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw EmbyException.from(resp.code, text)
            text
        }
    }

    private suspend inline fun <reified T> getJson(path: String): T {
        val text = raw(path)
        return json.decodeFromString<T>(text)
    }

    suspend fun authenticate(username: String, password: String): AuthResult {
        val body = json.encodeToString(AuthBody.serializer(), AuthBody(username, password))
        val text = raw("/Users/AuthenticateByName", "POST", body)
        val res = json.decodeFromString(AuthResult.serializer(), text)
        res.accessToken?.takeIf { it.isNotEmpty() }?.let { client.token = it }
        return res
    }

    suspend fun systemInfo(): String = raw("/System/Info")

    suspend fun resume(userId: String, limit: Int = 20): List<BaseItem> {
        val path = "/Users/$userId/Items/Resume" +
            "?Limit=$limit&MediaTypes=Video&Fields=$FIELDS_LIST&EnableImages=true&ImageTypeLimit=3"
        return getJson<QueryResult>(path).items
    }

    suspend fun latest(userId: String, limit: Int = 40): List<BaseItem> {
        val path = "/Users/$userId/Items/Latest" +
            "?Limit=$limit&Fields=$FIELDS_LIST&EnableImages=true&ImageTypeLimit=3"
        return getJson<List<BaseItem>>(path)
    }

    suspend fun item(userId: String, itemId: String): BaseItem =
        getJson("/Users/$userId/Items/$itemId?Fields=$FIELDS")

    suspend fun views(userId: String): List<BaseItem> =
        getJson<QueryResult>("/Users/$userId/Views").items

    suspend fun allItems(userId: String, limit: Int = 200, startIndex: Int = 0): QueryResult {
        val path = "/Users/$userId/Items?Recursive=true&IncludeItemTypes=Movie,Episode" +
            "&SortBy=DateCreated&SortOrder=Descending&Limit=$limit&StartIndex=$startIndex" +
            "&Fields=$FIELDS_LIST&EnableImages=true&ImageTypeLimit=3"
        return getJson(path)
    }

    suspend fun items(
        userId: String,
        parentId: String? = null,
        includeTypes: String? = null,
        recursive: Boolean = true,
        sortBy: String = "SortName",
        sortOrder: String = "Ascending",
        searchTerm: String? = null,
        startIndex: Int = 0,
        limit: Int = 60,
        extra: Map<String, String> = emptyMap(),
    ): QueryResult {
        val sb = StringBuilder("/Users/$userId/Items?")
        sb.append("Recursive=").append(recursive)
        sb.append("&SortBy=").append(sortBy).append("&SortOrder=").append(sortOrder)
        sb.append("&Limit=").append(limit)
        sb.append("&StartIndex=").append(startIndex)
        sb.append("&Fields=").append(FIELDS_LIST)
        sb.append("&EnableImages=true&ImageTypeLimit=3")
        if (!parentId.isNullOrEmpty()) sb.append("&ParentId=").append(parentId)
        if (!includeTypes.isNullOrEmpty()) sb.append("&IncludeItemTypes=").append(includeTypes)
        if (!searchTerm.isNullOrEmpty()) sb.append("&SearchTerm=").append(Uri.encode(searchTerm))
        extra.forEach { (k, v) ->
            if (v.isNotEmpty()) sb.append('&').append(k).append('=').append(Uri.encode(v))
        }
        return getJson(sb.toString())
    }

    suspend fun genres(userId: String, parentId: String): List<String> {
        val text = raw("/Genres?UserId=$userId&ParentId=$parentId&Recursive=true", "GET")
        val root = json.parseToJsonElement(text).jsonObject
        return root["Items"]?.jsonArray?.mapNotNull {
            it.jsonObject["Name"]?.jsonPrimitive?.contentOrNull
        }.orEmpty()
    }

    suspend fun playbackInfo(
        itemId: String,
        userId: String,
        startTicks: Long = 0L,
        maxBitrate: Int = 20_000_000,
        mediaSourceId: String? = null,
    ): PlaybackInfo {
        val path = "/Items/$itemId/PlaybackInfo?UserId=$userId" +
            "&StartTimeTicks=$startTicks&MaxStreamingBitrate=$maxBitrate"
        val body = buildString {
            append("{\"MaxStreamingBitrate\":").append(maxBitrate)
            append(",\"AutoOpenLiveStream\":false,\"IsPlayback\":true")
            mediaSourceId?.takeIf { it.isNotEmpty() }
                ?.let { append(",\"MediaSourceId\":\"").append(it).append('"') }
            append('}')
        }
        val text = raw(path, "POST", body)
        return json.decodeFromString(PlaybackInfo.serializer(), text)
    }

    suspend fun reportStart(
        itemId: String,
        mediaSourceId: String,
        playSessionId: String?,
        positionTicks: Long,
    ) = report("/Sessions/Playing", itemId, mediaSourceId, playSessionId, positionTicks, false)

    suspend fun reportProgress(
        itemId: String,
        mediaSourceId: String,
        playSessionId: String?,
        positionTicks: Long,
        paused: Boolean,
    ) = report("/Sessions/Playing/Progress", itemId, mediaSourceId, playSessionId, positionTicks, paused)

    suspend fun reportStopped(
        itemId: String,
        mediaSourceId: String,
        playSessionId: String?,
        positionTicks: Long,
    ) = report("/Sessions/Playing/Stopped", itemId, mediaSourceId, playSessionId, positionTicks, false)

    private suspend fun report(
        path: String,
        itemId: String,
        mediaSourceId: String,
        playSessionId: String?,
        positionTicks: Long,
        paused: Boolean,
    ) {
        val safePos = if (positionTicks < 0L) 0L else positionTicks
        runCatching {
            val body = buildString {
                append("{\"ItemId\":\"").append(itemId).append("\",")
                append("\"MediaSourceId\":\"").append(mediaSourceId).append("\",")
                if (!playSessionId.isNullOrEmpty()) {
                    append("\"PlaySessionId\":\"").append(playSessionId).append("\",")
                }
                append("\"PositionTicks\":").append(safePos).append(',')
                append("\"CanSeek\":true,")
                append("\"IsPaused\":").append(paused).append(',')
                append("\"IsMuted\":false,")
                append("\"PlayMethod\":\"DirectStream\",")
                append("\"RepeatMode\":\"RepeatNone\"}")
            }
            raw(path, "POST", body)
        }.onFailure {
            android.util.Log.w("JebyTV", "report fail $path pos=$safePos: ${it.message}")
        }
    }

    @kotlinx.serialization.Serializable
    private data class AuthBody(
        @kotlinx.serialization.SerialName("Username") val username: String,
        @kotlinx.serialization.SerialName("Pw") val password: String,
    )
}
