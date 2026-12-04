package com.remby.tv.api

import com.remby.tv.api.model.AuthResult
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.PlaybackInfo
import com.remby.tv.api.model.QueryResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Emby 接口封装。只包方案第 1 节里实测过 ✅ 的接口，没有一条是猜的。
 */
class EmbyApi(private val client: EmbyClient) {

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private const val FIELDS = "MediaSources,MediaStreams,Overview"
    }

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    // ---------------------------------------------------------------- 底层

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

    // ---------------------------------------------------------------- 登录

    /** POST /Users/AuthenticateByName —— 成功后把 token 写回 client */
    suspend fun authenticate(username: String, password: String): AuthResult {
        val body = json.encodeToString(AuthBody.serializer(), AuthBody(username, password))
        val text = raw("/Users/AuthenticateByName", "POST", body)
        val res = json.decodeFromString(AuthResult.serializer(), text)
        res.accessToken?.takeIf { it.isNotEmpty() }?.let { client.token = it }
        return res
    }

    suspend fun systemInfo(): String = raw("/System/Info")

    // ---------------------------------------------------------------- 列表

    /** 继续观看。Emby 的这个接口天然按最后播放时间倒序 */
    suspend fun resume(userId: String, limit: Int = 20): List<BaseItem> {
        val path = "/Users/$userId/Items/Resume" +
            "?Limit=$limit&MediaTypes=Video&Fields=$FIELDS&EnableImages=true&ImageTypeLimit=3"
        return getJson<QueryResult>(path).items
    }

    /** 最近添加。★ 这个接口返回的是裸数组，不是 QueryResult */
    suspend fun latest(userId: String, limit: Int = 40): List<BaseItem> {
        val path = "/Users/$userId/Items/Latest" +
            "?Limit=$limit&Fields=$FIELDS&EnableImages=true&ImageTypeLimit=3"
        return getJson<List<BaseItem>>(path)
    }

    /** 单个条目详情（详情页用来补全简介和真实进度） */
    suspend fun item(userId: String, itemId: String): BaseItem =
        getJson("/Users/$userId/Items/$itemId?Fields=$FIELDS")

    /** 整库浏览（设置里"显示全部影片"时用，M2 再接分页） */
    suspend fun allItems(userId: String, limit: Int = 200, startIndex: Int = 0): QueryResult {
        val path = "/Users/$userId/Items?Recursive=true&IncludeItemTypes=Movie,Episode" +
            "&SortBy=DateCreated&SortOrder=Descending&Limit=$limit&StartIndex=$startIndex" +
            "&Fields=$FIELDS&EnableImages=true&ImageTypeLimit=3"
        return getJson(path)
    }

    // ---------------------------------------------------------------- 播放

    /**
     * POST /Items/{id}/PlaybackInfo
     * 返回的 MediaSources[i].DirectStreamUrl 必须原样使用 ——
     * 这个面板把路径改成了小写 /videos/{id}/original.mkv，不是标准 Emby 的 /Videos/{id}/stream。
     */
    suspend fun playbackInfo(
        itemId: String,
        userId: String,
        startTicks: Long = 0L,
        maxBitrate: Int = 20_000_000,
    ): PlaybackInfo {
        val path = "/Items/$itemId/PlaybackInfo?UserId=$userId" +
            "&StartTimeTicks=$startTicks&MaxStreamingBitrate=$maxBitrate"
        val body = """{"MaxStreamingBitrate":$maxBitrate,"AutoOpenLiveStream":false,"IsPlayback":true}"""
        val text = raw(path, "POST", body)
        return json.decodeFromString(PlaybackInfo.serializer(), text)
    }

    // ---------------------------------------------------------------- 进度回报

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
        // 进度回报失败不能影响播放，静默吞掉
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
            android.util.Log.w("RembyTV", "report fail $path pos=$safePos: ${it.message}")
        }
    }

    @kotlinx.serialization.Serializable
    private data class AuthBody(
        @kotlinx.serialization.SerialName("Username") val username: String,
        @kotlinx.serialization.SerialName("Pw") val password: String,
    )
}
