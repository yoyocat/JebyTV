package com.remby.tv.api.server

import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.MediaSource

/**
 * Jellyfin 服务端实现。
 *
 * Jellyfin 与 Emby 在认证、浏览、进度回报上高度兼容，
 * 因此先委托给 [EmbyAdapter]，只覆盖服务端画像和直链构造。
 */
class JellyfinAdapter private constructor(
    private val emby: EmbyAdapter,
) : MediaServer by emby {

    constructor(
        baseUrl: String,
        token: String? = null,
        deviceId: String,
        deviceName: String = "remby",
    ) : this(EmbyAdapter(baseUrl, token, deviceId, deviceName))

    override val baseUrl: String get() = emby.baseUrl
    override val token: String? get() = emby.token
    override val deviceId: String get() = emby.deviceId

    override val profile: ServerProfile = ServerProfile(
        kind = ServerProfile.Kind.JELLYFIN,
        imageTagRequired = false,
        directStreamUrl = ServerProfile.DirectStreamUrl.PREFER_SERVER_THEN_CONSTRUCT,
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
        // 容器未知时不要瞎填 .mkv：Jellyfin 支持不带扩展名的 static 流，
        // 填错扩展名会让 Content-Type 和真实容器对不上，ExoPlayer 直接解不出来
        val ext = container?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val sb = StringBuilder(baseUrl)
        sb.append("/Videos/").append(itemId).append("/stream")
        if (ext != null) sb.append('.').append(ext)
        sb.append("?static=true")
        sb.append("&MediaSourceId=").append(mediaSourceId)
        sb.append("&DeviceId=").append(deviceId)
        if (!playSessionId.isNullOrEmpty()) sb.append("&PlaySessionId=").append(playSessionId)
        if (!token.isNullOrEmpty()) sb.append("&api_key=").append(token)
        return sb.toString()
    }

    /** Jellyfin 的图片 tag 是可选的；有就带上，没有也照样出图。 */
    override fun posterUrl(item: BaseItem, maxHeight: Int): String? {
        if (item.id.isEmpty()) return null
        val ownTag = item.imageTags?.get("Primary")
        val seriesId = item.seriesId
        // 有自带海报就用自带的；没有但属于剧集时退到剧集海报。
        // Jellyfin 允许 tag 为空，所以这里不再因为缺 tag 直接返回 null。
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
