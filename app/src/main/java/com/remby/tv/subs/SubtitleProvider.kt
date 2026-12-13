package com.remby.tv.subs

data class SubtitleQuery(
    val itemId: String,
    val imdbId: String?,
    val tmdbId: String?,
    val name: String,
    val year: Int?,
    val season: Int?,
    val episode: Int?,
    val languages: List<String>,
    val localFileName: String?,
) {
    val isEpisode: Boolean get() = season != null && episode != null
}

data class SubtitleCandidate(
    val provider: String,
    val title: String,
    val releaseName: String,
    val language: String,
    val url: String,
    val hearingImpaired: Boolean = false,
    val fps: Double? = null,
    val releaseComparable: Boolean = true,
    val score: Double = 0.0,
)

interface SubtitleProvider {
    val id: String
    suspend fun search(query: SubtitleQuery): List<SubtitleCandidate>
    suspend fun download(candidate: SubtitleCandidate): ByteArray?
}
