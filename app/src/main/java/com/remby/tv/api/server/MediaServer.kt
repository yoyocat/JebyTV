package com.remby.tv.api.server

import com.remby.tv.api.model.AuthResult
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.PlaybackInfo
import com.remby.tv.api.model.QueryResult

/**
 * 媒体服务端抽象。
 *
 * 当前只有 Emby 实现。这一层的作用是让上层不再依赖具体服务端的路径约定、
 * 认证细节和直链拼接方式；将来接 Jellyfin 或做服务端方言探测，只需替换实现。
 */
interface MediaServer {

    /** 当前服务端的能力描述 */
    val profile: ServerProfile

    /** 会话身份，供 Repo 判断是否需要重建适配器 */
    val baseUrl: String
    val token: String?
    val deviceId: String

    // 认证
    suspend fun authenticate(username: String, password: String): AuthResult

    // 浏览
    suspend fun resume(userId: String, limit: Int): List<BaseItem>
    suspend fun latest(userId: String, limit: Int): List<BaseItem>
    suspend fun item(userId: String, itemId: String): BaseItem
    suspend fun views(userId: String): List<BaseItem>
    suspend fun allItems(userId: String, limit: Int, startIndex: Int): QueryResult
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
    ): QueryResult
    suspend fun genres(userId: String, parentId: String): List<String>

    // 播放
    suspend fun playbackInfo(
        itemId: String,
        userId: String,
        startTicks: Long,
        maxBitrate: Int,
    ): PlaybackInfo

    suspend fun reportStart(
        itemId: String,
        mediaSourceId: String,
        playSessionId: String?,
        positionTicks: Long,
    )

    suspend fun reportProgress(
        itemId: String,
        mediaSourceId: String,
        playSessionId: String?,
        positionTicks: Long,
        paused: Boolean,
    )

    suspend fun reportStopped(
        itemId: String,
        mediaSourceId: String,
        playSessionId: String?,
        positionTicks: Long,
    )

    // URL 构造
    fun absolute(path: String): String

    /**
     * 这一条源最终拿去播的地址。
     *
     * A5：直链怎么选由适配器决定，上层不再出现
     * 「服务端给了就用、没给就拼」这种假设。
     */
    fun sourceUrl(
        src: MediaSource,
        itemId: String,
        playSessionId: String?,
        token: String?,
    ): String

    fun streamUrl(
        itemId: String,
        mediaSourceId: String,
        container: String?,
        playSessionId: String?,
        token: String?,
    ): String
    fun posterUrl(item: BaseItem, maxHeight: Int = 320): String?
    fun thumbUrl(item: BaseItem, maxWidth: Int = 480): String?
}
