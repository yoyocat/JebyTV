package com.remby.tv.api

import com.remby.tv.R
import com.remby.tv.ui.common.Strings
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object Net {
    const val UA = "JebyTV/1.0 (Android TV)"

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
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
    private val clientName: String = CLIENT_NAME,
    private val clientVersion: String = CLIENT_VERSION,
    private val modernAuth: Boolean = false,
) {
    var baseUrl: String = baseUrl.trim().trimEnd('/')

    val http: OkHttpClient get() = Net.http

    companion object {
        const val CLIENT_NAME = "Emby"
        const val CLIENT_VERSION = "4.8.0.80"
    }

    private fun authHeader(): String = buildString {
        append("MediaBrowser Client=\"").append(clientName)
        append("\", Device=\"").append(deviceName)
        append("\", DeviceId=\"").append(deviceId)
        append("\", Version=\"").append(clientVersion).append('"')
        token?.takeIf { it.isNotEmpty() }?.let { append(", Token=\"").append(it).append('"') }
    }

    fun builder(path: String): Request.Builder {
        val url = absolute(path)
        val b = Request.Builder()
            .url(url)
            .header("X-Emby-Authorization", authHeader())
            .header("X-Emby-Client", clientName)
            .header("X-Emby-DeviceId", deviceId)
            .header("X-Emby-DeviceName", deviceName)
            .header("X-Emby-Version", clientVersion)
            .header("Accept", "application/json")
            .header("User-Agent", Net.UA)
        if (modernAuth) b.header("Authorization", authHeader())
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
        tokenQueryParam: String = "api_key",
    ): String {
        val ext = container?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: "mkv"
        val sb = StringBuilder(baseUrl)
        sb.append("/emby/videos/").append(itemId).append("/original.").append(ext)
        sb.append("?DeviceId=").append(deviceId)
        sb.append("&MediaSourceId=").append(mediaSourceId)
        if (!playSessionId.isNullOrEmpty()) sb.append("&PlaySessionId=").append(playSessionId)
        if (!token.isNullOrEmpty()) sb.append('&').append(tokenQueryParam).append('=').append(token)
        return sb.toString()
    }

    fun subtitleUrl(
        itemId: String,
        mediaSourceId: String,
        index: Int,
        format: String,
        token: String?,
        tokenQueryParam: String = "api_key",
    ): String {
        val sb = StringBuilder(baseUrl)
        sb.append("/Videos/").append(itemId)
        sb.append('/').append(mediaSourceId)
        sb.append("/Subtitles/").append(index)
        sb.append("/Stream.").append(format)
        if (!token.isNullOrEmpty()) sb.append('?').append(tokenQueryParam).append('=').append(token)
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
                    Strings.get(R.string.err_device)
                status == 401 -> Strings.get(R.string.err_http_401)
                status == 403 -> Strings.get(R.string.err_http_403)
                status == 404 -> Strings.get(R.string.err_http_404)
                status == 400 -> Strings.get(R.string.err_http_400)
                status in 500..599 -> Strings.get(R.string.err_http_5xx)
                else -> Strings.get(R.string.err_http_other, status)
            }
            return EmbyException(status, body, msg)
        }
    }
}
