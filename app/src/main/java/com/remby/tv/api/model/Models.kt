package com.remby.tv.api.model

import com.remby.tv.R
import com.remby.tv.ui.common.Strings
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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
    @SerialName("CollectionType") val collectionType: String? = null,
    @SerialName("Chapters") val chapters: List<ChapterInfo>? = null,
    @SerialName("ProviderIds") val providerIds: Map<String, String>? = null,
    @SerialName("OriginalLanguage") val originalLanguage: String? = null,
) {
    fun providerId(name: String): String? =
        providerIds?.entries?.firstOrNull { it.key.equals(name, true) }?.value?.takeIf { it.isNotBlank() }

    val isEpisode: Boolean get() = type.equals("Episode", true)
    val isPlayableType: Boolean
        get() = when (type.lowercase()) {
            "movie", "episode", "video", "musicvideo", "tvchannel" -> true
            else -> false
        }

    val isBrowsableType: Boolean
        get() = isPlayableType || when (type.lowercase()) {
            "series", "boxset", "folder" -> true
            else -> false
        }

    val displayName: String
        get() = if (isEpisode && !seriesName.isNullOrBlank()) {
            val ep = indexNumber?.let { Strings.get(R.string.episode_suffix, it) } ?: ""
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
data class ChapterInfo(
    @SerialName("StartPositionTicks") val startPositionTicks: Long = 0L,
    @SerialName("Name") val name: String? = null,
    @SerialName("MarkerType") val markerType: String? = null,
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
    @SerialName("IsTextSubtitleStream") val isTextSubtitleStream: Boolean = false,
    @SerialName("Profile") val profile: String? = null,
) {
    val isVideo: Boolean get() = type.equals("Video", true)
    val isAudio: Boolean get() = type.equals("Audio", true)
    val isSubtitle: Boolean get() = type.equals("Subtitle", true)
    val codecLower: String get() = codec?.lowercase() ?: ""

    val isTextSubtitle: Boolean
        get() = isSubtitle && (isTextSubtitleStream || codecLower in TEXT_SUBTITLE_CODECS)

    val effectiveHeight: Int
        get() = if (width > 0 && height > 0 && width > height * 16 / 9) {
            width * 9 / 16
        } else {
            height
        }

    private companion object {
        val TEXT_SUBTITLE_CODECS = setOf(
            "subrip", "srt", "ass", "ssa", "webvtt", "vtt", "mov_text", "ttml", "smi", "sami",
        )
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

val MediaSource.videoStream: MediaStream?
    get() = mediaStreams?.firstOrNull { it.isVideo }

val MediaSource.audioStream: MediaStream?
    get() = mediaStreams?.firstOrNull { it.isAudio }
