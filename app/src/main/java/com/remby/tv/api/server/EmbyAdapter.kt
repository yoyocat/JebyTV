package com.remby.tv.api.server

import com.remby.tv.api.EmbyApi
import com.remby.tv.api.EmbyClient
import com.remby.tv.api.model.AuthResult
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.PlaybackInfo
import com.remby.tv.api.model.QueryResult

class EmbyAdapter(
    baseUrl: String,
    token: String? = null,
    deviceId: String,
    deviceName: String = "remby",
    clientName: String = EmbyClient.CLIENT_NAME,
    clientVersion: String = EmbyClient.CLIENT_VERSION,
    modernAuth: Boolean = false,
    private val tokenQueryParam: String = "api_key",
) : MediaServer {

    private val client = EmbyClient(
        baseUrl = baseUrl,
        token = token,
        deviceId = deviceId,
        deviceName = deviceName,
        clientName = clientName,
        clientVersion = clientVersion,
        modernAuth = modernAuth,
    )
    private val api = EmbyApi(client)

    override val token: String? get() = client.token
    override val baseUrl: String get() = client.baseUrl
    override val deviceId: String get() = client.deviceId

    override val profile: ServerProfile = ServerProfile()

    override suspend fun authenticate(username: String, password: String): AuthResult =
        api.authenticate(username, password)

    override suspend fun resume(userId: String, limit: Int): List<BaseItem> =
        api.resume(userId, limit)

    override suspend fun latest(userId: String, limit: Int): List<BaseItem> =
        api.latest(userId, limit)

    override suspend fun item(userId: String, itemId: String): BaseItem =
        api.item(userId, itemId)

    override suspend fun views(userId: String): List<BaseItem> =
        api.views(userId)

    override suspend fun allItems(userId: String, limit: Int, startIndex: Int): QueryResult =
        api.allItems(userId, limit, startIndex)

    override suspend fun items(
        userId: String,
        parentId: String?,
        includeTypes: String?,
        recursive: Boolean,
        sortBy: String,
        sortOrder: String,
        searchTerm: String?,
        startIndex: Int,
        limit: Int,
        extra: Map<String, String>,
    ): QueryResult = api.items(
        userId = userId,
        parentId = parentId,
        includeTypes = includeTypes,
        recursive = recursive,
        sortBy = sortBy,
        sortOrder = sortOrder,
        searchTerm = searchTerm,
        startIndex = startIndex,
        limit = limit,
        extra = extra,
    )

    override suspend fun genres(userId: String, parentId: String): List<String> =
        api.genres(userId, parentId)

    override suspend fun playbackInfo(
        itemId: String,
        userId: String,
        startTicks: Long,
        maxBitrate: Int,
        mediaSourceId: String?,
    ): PlaybackInfo = api.playbackInfo(itemId, userId, startTicks, maxBitrate, mediaSourceId)

    override suspend fun reportStart(
        itemId: String,
        mediaSourceId: String,
        playSessionId: String?,
        positionTicks: Long,
    ) = api.reportStart(itemId, mediaSourceId, playSessionId, positionTicks)

    override suspend fun reportProgress(
        itemId: String,
        mediaSourceId: String,
        playSessionId: String?,
        positionTicks: Long,
        paused: Boolean,
    ) = api.reportProgress(itemId, mediaSourceId, playSessionId, positionTicks, paused)

    override suspend fun reportStopped(
        itemId: String,
        mediaSourceId: String,
        playSessionId: String?,
        positionTicks: Long,
    ) = api.reportStopped(itemId, mediaSourceId, playSessionId, positionTicks)

    override fun absolute(path: String): String = client.absolute(path)

    override fun sourceUrl(
        src: MediaSource,
        itemId: String,
        playSessionId: String?,
        token: String?,
    ): String = resolveSourceUrl(profile, src, itemId, playSessionId, token) {
        streamUrl(
            itemId = itemId,
            mediaSourceId = src.id.ifEmpty { itemId },
            container = src.container,
            playSessionId = playSessionId,
            token = token,
        )
    }

    override fun streamUrl(
        itemId: String,
        mediaSourceId: String,
        container: String?,
        playSessionId: String?,
        token: String?,
    ): String = client.streamUrl(
        itemId = itemId,
        mediaSourceId = mediaSourceId,
        container = container,
        playSessionId = playSessionId,
        token = token,
        tokenQueryParam = tokenQueryParam,
    )

    override fun subtitleUrl(
        itemId: String,
        mediaSourceId: String,
        index: Int,
        format: String,
        token: String?,
    ): String = client.subtitleUrl(
        itemId = itemId,
        mediaSourceId = mediaSourceId,
        index = index,
        format = format,
        token = token,
        tokenQueryParam = tokenQueryParam,
    )

    override fun posterUrl(item: BaseItem, maxHeight: Int): String? =
        client.posterUrl(item, maxHeight, requireTag = profile.imageTagRequired)

    override fun thumbUrl(item: BaseItem, maxWidth: Int): String? =
        client.thumbUrl(item, maxWidth, requireTag = profile.imageTagRequired)
}
