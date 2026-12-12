package com.remby.tv.api.server

import com.remby.tv.BuildConfig
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.MediaSource

class JellyfinAdapter private constructor(
    private val emby: EmbyAdapter,
) : MediaServer by emby {

    companion object {
        private const val CLIENT_NAME = "JebyTV"
        private const val TOKEN_PARAM = "ApiKey"
    }

    constructor(
        baseUrl: String,
        token: String? = null,
        deviceId: String,
        deviceName: String = "remby",
    ) : this(
        EmbyAdapter(
            baseUrl = baseUrl,
            token = token,
            deviceId = deviceId,
            deviceName = deviceName,
            clientName = CLIENT_NAME,
            clientVersion = BuildConfig.VERSION_NAME,
            modernAuth = true,
            tokenQueryParam = TOKEN_PARAM,
        )
    )

    override val baseUrl: String get() = emby.baseUrl
    override val token: String? get() = emby.token
    override val deviceId: String get() = emby.deviceId

    override val profile: ServerProfile = ServerProfile(
        kind = ServerProfile.Kind.JELLYFIN,
        imageTagRequired = false,
        directStreamUrl = ServerProfile.DirectStreamUrl.PREFER_SERVER_THEN_CONSTRUCT,
        tokenQueryParam = TOKEN_PARAM,
    )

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
    ): String {
        val ext = container?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val sb = StringBuilder(baseUrl)
        sb.append("/Videos/").append(itemId).append("/stream")
        if (ext != null) sb.append('.').append(ext)
        sb.append("?static=true")
        sb.append("&MediaSourceId=").append(mediaSourceId)
        sb.append("&DeviceId=").append(deviceId)
        if (!playSessionId.isNullOrEmpty()) sb.append("&PlaySessionId=").append(playSessionId)
        if (!token.isNullOrEmpty()) sb.append('&').append(profile.tokenQueryParam).append('=').append(token)
        return sb.toString()
    }

    override fun posterUrl(item: BaseItem, maxHeight: Int): String? {
        if (item.id.isEmpty()) return null
        val ownTag = item.imageTags?.get("Primary")
        val seriesId = item.seriesId
        if (!ownTag.isNullOrEmpty() || seriesId.isNullOrEmpty()) {
            return imageUrl(item.id, "Primary", null, ownTag, maxHeight = maxHeight)
        }
        return imageUrl(
            itemId = seriesId,
            type = "Primary",
            tag = item.seriesPrimaryImageTag,
            maxHeight = maxHeight,
        )
    }

    override fun thumbUrl(item: BaseItem, maxWidth: Int): String? {
        item.imageTags?.get("Thumb")?.takeIf { it.isNotEmpty() }?.let { tag ->
            return imageUrl(item.id, "Thumb", null, tag, maxWidth = maxWidth)
        }
        val parentId = item.parentThumbItemId
        if (!parentId.isNullOrEmpty()) {
            return imageUrl(
                itemId = parentId,
                type = "Thumb",
                tag = item.parentThumbImageTag,
                maxWidth = maxWidth,
            )
        }
        item.backdropImageTags?.firstOrNull()?.takeIf { it.isNotEmpty() }?.let { tag ->
            return imageUrl(item.id, "Backdrop", 0, tag, maxWidth = maxWidth)
        }
        return posterUrl(item, maxHeight = maxWidth)
    }

    private fun imageUrl(
        itemId: String,
        type: String,
        index: Int? = null,
        tag: String?,
        maxWidth: Int? = null,
        maxHeight: Int? = null,
    ): String {
        val sb = StringBuilder(baseUrl)
            .append("/Items/").append(itemId)
            .append("/Images/").append(type)
        if (index != null) sb.append('/').append(index)
        var first = true
        fun param(name: String, value: Any?) {
            if (value == null) return
            sb.append(if (first) '?' else '&').append(name).append('=').append(value)
            first = false
        }
        param("tag", tag?.takeIf { it.isNotEmpty() })
        param("quality", 88)
        param("maxWidth", maxWidth)
        param("maxHeight", maxHeight)
        return sb.toString()
    }
}
