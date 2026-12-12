package com.remby.tv.api.server

import com.remby.tv.api.model.AuthResult
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.PlaybackInfo
import com.remby.tv.api.model.QueryResult

interface MediaServer {

    val profile: ServerProfile

    val baseUrl: String
    val token: String?
    val deviceId: String

    suspend fun authenticate(username: String, password: String): AuthResult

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

    suspend fun playbackInfo(
        itemId: String,
        userId: String,
        startTicks: Long,
        maxBitrate: Int,
        mediaSourceId: String? = null,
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

    fun absolute(path: String): String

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

    fun subtitleUrl(
        itemId: String,
        mediaSourceId: String,
        index: Int,
        format: String,
        token: String?,
    ): String

    fun posterUrl(item: BaseItem, maxHeight: Int = 320): String?
    fun thumbUrl(item: BaseItem, maxWidth: Int = 480): String?
}
