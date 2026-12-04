package com.remby.tv.api

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 全局 OkHttp 实例。Emby 面板在海外（Cloudflare），RTT 实测 205ms，
 * 所以超时给得比默认宽松；播放请求走同一套连接池。
 */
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

/**
 * 请求头构造器。
 *
 * 这套面板对 header 敏感，实测可用的组合（见 tools/probe14.ps1）：
 *   X-Emby-Authorization: MediaBrowser Client="Emby", Device="remby",
 *                         DeviceId="<授权过的 id>", Version="4.8.0.80"[, Token="..."]
 *   X-Emby-Client / X-Emby-DeviceId / X-Emby-DeviceName / X-Emby-Version / X-Emby-Token
 *
 * 关键不是格式，而是 DeviceId 必须在面板设备白名单里，否则一律 403。
 */
class EmbyClient(
    baseUrl: String,
    var token: String? = null,
    var deviceId: String,
    var deviceName: String = "remby",
) {
    var baseUrl: String = baseUrl.trim().trimEnd('/')

    /** 所有请求共用一个 OkHttp 实例，连接池复用（RTT 205ms，握手很贵） */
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

    /** 服务端返回的 DirectStreamUrl 是相对路径，统一转成绝对地址 */
    fun absolute(path: String): String = when {
        path.startsWith("http://", true) || path.startsWith("https://", true) -> path
        path.startsWith("/") -> baseUrl + path
        else -> "$baseUrl/$path"
    }

    /**
     * 直连取流地址。
     *
     * ★ 这个面板的 PlaybackInfo **根本不返回 DirectStreamUrl**（实测字段不存在，
     *   只有 Path 一个服务器本地路径），所以必须自己拼。拼法和 remby（PC 端）完全一致：
     *
     *     {base}/emby/videos/{itemId}/original.{container}
     *         ?DeviceId=&MediaSourceId=&PlaySessionId=&api_key=
     *
     * 注意两点，都是实测踩出来的：
     *   1. 路径是**小写** videos，且带 emby 前缀，不是 Emby 标准的 /Videos/{id}/stream
     *   2. PlaySessionId 要跟 PlaybackInfo 返回的那个一致，否则面板不认这个会话
     */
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

    /**
     * 图片地址。
     *
     * ★ 这个面板必须带 tag，否则返回 500（实测）；[requireTag] 就是
     *   `ServerProfile.imageTagRequired` 的落地点 —— 换到不要求 tag 的服务端时，
     *   缺 tag 也照样出图，而不是整片没有海报。
     */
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

    /**
     * 竖版海报。剧集没有自己的图时退到所属剧集（Series）。
     *
     * ★ maxHeight 要贴着卡片实际高度要。卡片只有 156dp（2 倍屏 ≈ 312px），
     *   以前统一要 480：Coil 只按 2 的幂采样，480 落不回 312，于是一张海报
     *   按 480 解码 —— 每张白占 0.6MB 内存，一屏十几张就是十几 MB。
     */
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

    /**
     * 横版缩略图（继续观看那一行用）。
     * 优先自己的 Thumb → 父级 Thumb → Backdrop → 最后退回海报（会被裁，但至少有图）
     */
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

/** 统一的接口异常，UI 层据此给出中文提示 */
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
