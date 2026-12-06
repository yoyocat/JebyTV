package com.remby.tv.api

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object Net {
    const val UA = "RembyTV/1.0 (Android TV)"

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }
}

class EmbyClient(
    baseUrl: String,
    var token: String? = null,
    var deviceId: String,
    var deviceName: String = "remby",
) {
    var baseUrl: String = baseUrl.trim().trimEnd('/')

    val http: OkHttpClient get() = Net.http

    companion object {
        const val CLIENT_NAME = "Emby"
        const val CLIENT_VERSION = "4.8.0.80"
    }

    private fun authHeader(): String = buildString {
        append("MediaBrowser Client=\"").append(CLIENT_NAME)
        append("\", Device=\"").append(deviceName)
        append("\", DeviceId=\"").append(deviceId)
        append("\", Version=\"").append(CLIENT_VERSION).append('"')
        token?.takeIf { it.isNotEmpty() }?.let { append(", Token=\"").append(it).append('"') }
    }

    fun builder(path: String): Request.Builder {
        val url = absolute(path)
        val b = Request.Builder()
            .url(url)
            .header("X-Emby-Authorization", authHeader())
            .header("X-Emby-Client", CLIENT_NAME)
            .header("X-Emby-DeviceId", deviceId)
            .header("X-Emby-DeviceName", deviceName)
            .header("X-Emby-Version", CLIENT_VERSION)
            .header("Accept", "application/json")
            .header("User-Agent", Net.UA)
        token?.takeIf { it.isNotEmpty() }?.let { b.header("X-Emby-Token", it) }
        return b
    }

    fun absolute(path: String): String = when {
        path.startsWith("http://", true) || path.startsWith("https://", true) -> path
        path.startsWith("/") -> baseUrl + path
        else -> "$baseUrl/$path"
    }

    fun streamUrl(
        itemId: String,
        mediaSourceId: String,
        container: String?,
        playSessionId: String?,
        token: String?,
    ): String {
        val ext = container?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: "mkv"
        val sb = StringBuilder(baseUrl)
        sb.append("/emby/videos/").append(itemId).append("/original.").append(ext)
        sb.append("?DeviceId=").append(deviceId)
        sb.append("&MediaSourceId=").append(mediaSourceId)
        if (!playSessionId.isNullOrEmpty()) sb.append("&PlaySessionId=").append(playSessionId)
        if (!token.isNullOrEmpty()) sb.append("&api_key=").append(token)
        return sb.toString()
    }

    fun imageUrl(
        itemId: String,
        type: String = "Primary",
        index: Int? = null,
        tag: String? = null,
        maxWidth: Int? = null,
        maxHeight: Int? = null,
        requireTag: Boolean = true,
    ): String? {
        if (itemId.isEmpty()) return null
        if (requireTag && tag.isNullOrEmpty()) return null
        val sb = StringBuilder(baseUrl)
        sb.append("/Items/").append(itemId).append("/Images/").append(type)
        if (index != null) sb.append('/').append(index)
        var first = true
        fun param(name: String, value: Any?) {
            if (value == null) return
            if (value is String && value.isEmpty()) return
            sb.append(if (first) '?' else '&').append(name).append('=').append(value)
            first = false
        }
        param("tag", tag)
        param("quality", 88)
        param("maxWidth", maxWidth)
        param("maxHeight", maxHeight)
        return sb.toString()
    }

    fun posterUrl(
        item: com.remby.tv.api.model.BaseItem,
        maxHeight: Int = 320,
        requireTag: Boolean = true,
    ): String? {
        val ownTag = item.imageTags?.get("Primary")
        if (!ownTag.isNullOrEmpty()) {
            return imageUrl(item.id, "Primary", null, ownTag, maxHeight = maxHeight, requireTag = requireTag)
        }
        val seriesId = item.seriesId
        val seriesTag = item.seriesPrimaryImageTag
        if (!seriesId.isNullOrEmpty() && !seriesTag.isNullOrEmpty()) {
            return imageUrl(seriesId, "Primary", null, seriesTag, maxHeight = maxHeight, requireTag = requireTag)
        }
        return null
    }

    fun thumbUrl(
        item: com.remby.tv.api.model.BaseItem,
        maxWidth: Int = 480,
        requireTag: Boolean = true,
    ): String? {
        item.imageTags?.get("Thumb")?.takeIf { it.isNotEmpty() }?.let { tag ->
            return imageUrl(item.id, "Thumb", null, tag, maxWidth = maxWidth, requireTag = requireTag)
        }
        val parentId = item.parentThumbItemId
        val parentTag = item.parentThumbImageTag
        if (!parentId.isNullOrEmpty() && !parentTag.isNullOrEmpty()) {
            return imageUrl(parentId, "Thumb", null, parentTag, maxWidth = maxWidth, requireTag = requireTag)
        }
        item.backdropImageTags?.firstOrNull()?.takeIf { it.isNotEmpty() }?.let { tag ->
            return imageUrl(item.id, "Backdrop", 0, tag, maxWidth = maxWidth, requireTag = requireTag)
        }
        return posterUrl(item, maxHeight = maxWidth, requireTag = requireTag)
    }
}

class EmbyException(
    val status: Int,
    val rawBody: String,
    override val message: String,
) : java.io.IOException(message) {

    val isDeviceRejected: Boolean
        get() = status == 403 && rawBody.contains("device identity", ignoreCase = true)

    companion object {
        fun from(status: Int, body: String): EmbyException {
            val msg = when {
                status == 403 && body.contains("device identity", true) ->
                    "这台电视没有播放权限，请联系服务商开通设备。"
                status == 401 -> "登录已过期，请重新登录。"
                status == 403 -> "没有权限访问这个内容。"
                status == 404 -> "服务器上找不到这个视频。"
                status == 400 -> "服务器拒绝了这次请求，检查一下服务器地址。"
                status in 500..599 -> "服务器忙，稍等一下再试。"
                else -> "网络请求失败（$status）。"
            }
            return EmbyException(status, body, msg)
        }
    }
}
