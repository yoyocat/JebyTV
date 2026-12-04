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

/**
 * Emby 接口封装。只包方案第 1 节里实测过 ✅ 的接口，没有一条是猜的。
 */
class EmbyApi(private val client: EmbyClient) {

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        /** 单条详情：简介、流信息都要 */
        private const val FIELDS = "MediaSources,MediaStreams,Overview"

        /**
         * 列表用。实测（60 条一页，电影库）：
         *   MediaSources,MediaStreams,Overview → 520 KB
         *   MediaSources,Overview              → 315 KB
         *   MediaSources                       → 283 KB
         * 顶层的 MediaStreams 和 MediaSources 里嵌套的那份是**重复的**，
         * 去掉能省 40%，而角标和"能不能播"的判断全都只看嵌套那份。
         * 简介留着 —— 详情页第一帧就能显示，不用等第二次请求。
         */
        private const val FIELDS_LIST = "MediaSources,Overview"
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
            "?Limit=$limit&MediaTypes=Video&Fields=$FIELDS_LIST&EnableImages=true&ImageTypeLimit=3"
        return getJson<QueryResult>(path).items
    }

    /** 最近添加。★ 这个接口返回的是裸数组，不是 QueryResult */
    suspend fun latest(userId: String, limit: Int = 40): List<BaseItem> {
        val path = "/Users/$userId/Items/Latest" +
            "?Limit=$limit&Fields=$FIELDS_LIST&EnableImages=true&ImageTypeLimit=3"
        return getJson<List<BaseItem>>(path)
    }

    /** 单个条目详情（详情页用来补全简介和真实进度） */
    suspend fun item(userId: String, itemId: String): BaseItem =
        getJson("/Users/$userId/Items/$itemId?Fields=$FIELDS")

    /**
     * 用户的媒体库列表（侧边栏那些"电影/剧集/纪录片"）。
     *
     * 返回的每一项都是 CollectionFolder，带 CollectionType：
     *   movies / tvshows / boxsets / music / homevideos ...
     * 标签页就是按它生成的，不是写死的。
     */
    suspend fun views(userId: String): List<BaseItem> =
        getJson<QueryResult>("/Users/$userId/Views").items

    /** 整库浏览（设置里"显示全部影片"时用） */
    suspend fun allItems(userId: String, limit: Int = 200, startIndex: Int = 0): QueryResult {
        val path = "/Users/$userId/Items?Recursive=true&IncludeItemTypes=Movie,Episode" +
            "&SortBy=DateCreated&SortOrder=Descending&Limit=$limit&StartIndex=$startIndex" +
            "&Fields=$FIELDS_LIST&EnableImages=true&ImageTypeLimit=3"
        return getJson(path)
    }

    /**
     * 列表 / 分类浏览 / 搜索，全都走这一个接口。
     *
     * @param parentId     限定在某个媒体库（或某个合集）里；null = 整个服务器
     * @param includeTypes "Movie"、"Series"、"Movie,Series"；null 表示不筛
     * @param recursive    true = 连同子文件夹一起；进合集里面看时用 false
     * @param searchTerm   片名关键字
     * @param sortOrder    升/降序。**不能写死**：DateCreated / CommunityRating 这类
     *                     指标，用户要的是"最近添加""评分最高"，升序会给出最旧/最差的那批
     *
     * 排序用 SortName 升序 —— 实测这个面板的 SortName 对中文是按拼音排的
     * （爸 → 白 → 吃 → 大 → 骗），老人想找某部片子能顺着往下翻。
     */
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
        // 筛选条件：Filters= / Genres= / AudioLanguages= / Min(Max)PremiereDate=
        // 统一走 extra，不再一个个加形参 —— 筛选项以后还会长
        extra.forEach { (k, v) ->
            if (v.isNotEmpty()) sb.append('&').append(k).append('=').append(Uri.encode(v))
        }
        return getJson(sb.toString())
    }

    /**
     * 某个媒体库里有哪些类型（喜剧 / 恐怖 / 动作 …）。
     *
     * 面板没有 /Items/Filters（实测 404），只能走 /Genres。返回值只用到 Name。
     */
    suspend fun genres(userId: String, parentId: String): List<String> {
        val text = raw("/Genres?UserId=$userId&ParentId=$parentId&Recursive=true", "GET")
        val root = json.parseToJsonElement(text).jsonObject
        return root["Items"]?.jsonArray?.mapNotNull {
            it.jsonObject["Name"]?.jsonPrimitive?.contentOrNull
        }.orEmpty()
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
