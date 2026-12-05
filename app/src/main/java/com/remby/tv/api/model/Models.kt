package com.remby.tv.api.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Emby 的 JSON 全是 PascalCase，这里统一用 @SerialName 映射，
 * Kotlin 侧保持正常命名。所有类都给了默认值，服务端少字段不会炸。
 */

@Serializable
data class QueryResult(
    @SerialName("Items") val items: List<BaseItem> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCount: Int = 0,
)

@Serializable
data class BaseItem(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("Type") val type: String = "",
    @SerialName("Overview") val overview: String? = null,
    @SerialName("ProductionYear") val productionYear: Int? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("IndexNumber") val indexNumber: Int? = null,
    @SerialName("ParentIndexNumber") val parentIndexNumber: Int? = null,
    @SerialName("SeriesId") val seriesId: String? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("SeriesPrimaryImageTag") val seriesPrimaryImageTag: String? = null,
    @SerialName("ParentThumbItemId") val parentThumbItemId: String? = null,
    @SerialName("ParentThumbImageTag") val parentThumbImageTag: String? = null,
    @SerialName("ImageTags") val imageTags: Map<String, String>? = null,
    @SerialName("BackdropImageTags") val backdropImageTags: List<String>? = null,
    @SerialName("UserData") val userData: UserData? = null,
    @SerialName("MediaSources") val mediaSources: List<MediaSource>? = null,
    @SerialName("MediaStreams") val mediaStreams: List<MediaStream>? = null,
    @SerialName("Container") val container: String? = null,
    @SerialName("PrimaryImageAspectRatio") val primaryImageAspectRatio: Double? = null,
    /** 只有媒体库（CollectionFolder）才有：movies / tvshows / boxsets / music ... */
    @SerialName("CollectionType") val collectionType: String? = null,
) {
    val isEpisode: Boolean get() = type.equals("Episode", true)
    val isPlayableType: Boolean
        get() = when (type.lowercase()) {
            "movie", "episode", "video", "musicvideo", "tvchannel" -> true
            else -> false
        }

    /**
     * 能不能摆成一张卡片给用户点。
     *
     * 比 [isPlayableType] 宽：**整部剧（Series）本身不能直接播，但点进去看分集是正常的**。
     * `/Items/Latest` 返回的恰恰是"一部剧一条"，拿 isPlayableType 去筛会把剧集全灭掉 ——
     * 首页"最近添加"只剩零星几部电影，看着像坏了。
     */
    val isBrowsableType: Boolean
        get() = isPlayableType || when (type.lowercase()) {
            "series", "boxset", "folder" -> true
            else -> false
        }

    /** 卡片上显示的名字：剧集要带上剧名，否则老人只看到"第 3 集" */
    val displayName: String
        get() = if (isEpisode && !seriesName.isNullOrBlank()) {
            val ep = indexNumber?.let { " 第${it}集" } ?: ""
            "$seriesName$ep"
        } else {
            name
        }
}

@Serializable
data class UserData(
    @SerialName("PlaybackPositionTicks") val playbackPositionTicks: Long = 0L,
    @SerialName("PlayCount") val playCount: Int = 0,
    @SerialName("Played") val played: Boolean = false,
    @SerialName("PlayedPercentage") val playedPercentage: Double? = null,
    @SerialName("UnplayedItemCount") val unplayedItemCount: Int? = null,
)

@Serializable
data class MediaSource(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String? = null,
    @SerialName("Path") val path: String? = null,
    @SerialName("Container") val container: String? = null,
    @SerialName("Size") val size: Long = 0L,
    @SerialName("Bitrate") val bitrate: Long = 0L,
    @SerialName("RunTimeTicks") val runTimeTicks: Long = 0L,
    @SerialName("MediaStreams") val mediaStreams: List<MediaStream>? = null,
    @SerialName("DirectStreamUrl") val directStreamUrl: String? = null,
    @SerialName("TranscodingUrl") val transcodingUrl: String? = null,
    @SerialName("SupportsDirectPlay") val supportsDirectPlay: Boolean = false,
    @SerialName("SupportsDirectStream") val supportsDirectStream: Boolean = false,
    @SerialName("SupportsTranscoding") val supportsTranscoding: Boolean = false,
)

@Serializable
data class MediaStream(
    @SerialName("Type") val type: String = "",
    @SerialName("Codec") val codec: String? = null,
    @SerialName("Index") val index: Int = -1,
    @SerialName("Width") val width: Int = 0,
    @SerialName("Height") val height: Int = 0,
    @SerialName("BitRate") val bitRate: Long = 0L,
    @SerialName("BitDepth") val bitDepth: Int = 0,
    @SerialName("Channels") val channels: Int = 0,
    @SerialName("ChannelLayout") val channelLayout: String? = null,
    @SerialName("Language") val language: String? = null,
    @SerialName("DisplayTitle") val displayTitle: String? = null,
    @SerialName("IsDefault") val isDefault: Boolean = false,
    @SerialName("IsExternal") val isExternal: Boolean = false,
    @SerialName("Profile") val profile: String? = null,
) {
    val isVideo: Boolean get() = type.equals("Video", true)
    val isAudio: Boolean get() = type.equals("Audio", true)
    val isSubtitle: Boolean get() = type.equals("Subtitle", true)
    val codecLower: String get() = codec?.lowercase() ?: ""

    /**
     * 按 16:9 折算的等效高度。
     *
     * 宽银幕片源上下裁过黑边，3840×1776 / 1920×888 这类尺寸的 height 会掉一档，
     * 拿 height 直接跟 1080 / 2160 比就会把 4K 判成 1080p。
     * 画幅比例不该影响"这是几 K"的判断，所以**比 16:9 更宽**的按宽度折回去；
     * 4:3、竖屏这类比 16:9 窄的，height 本身就是它的竖向分辨率，原样用。
     */
    val effectiveHeight: Int
        get() = if (width > 0 && height > 0 && width > height * 16 / 9) {
            width * 9 / 16
        } else {
            height
        }
}

@Serializable
data class PlaybackInfo(
    @SerialName("PlaySessionId") val playSessionId: String? = null,
    @SerialName("MediaSources") val mediaSources: List<MediaSource>? = null,
)

@Serializable
data class AuthResult(
    @SerialName("AccessToken") val accessToken: String? = null,
    @SerialName("ServerId") val serverId: String? = null,
    @SerialName("User") val user: EmbyUser? = null,
)

@Serializable
data class EmbyUser(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
)

// ---------- 扩展：取视频流 / 音频流 ----------

val MediaSource.videoStream: MediaStream?
    get() = mediaStreams?.firstOrNull { it.isVideo }

val MediaSource.audioStream: MediaStream?
    get() = mediaStreams?.firstOrNull { it.isAudio }
