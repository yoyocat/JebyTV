package com.remby.tv.api.server

import com.remby.tv.api.model.MediaSource

data class ServerProfile(
    val kind: Kind = Kind.EMBY,

    val imageTagRequired: Boolean = true,
    val directStreamUrl: DirectStreamUrl = DirectStreamUrl.PREFER_SERVER_THEN_CONSTRUCT,

    val tokenQueryParam: String = "api_key",
) {
    enum class Kind { EMBY, JELLYFIN, UNKNOWN }

    enum class DirectStreamUrl {
        PREFER_SERVER_THEN_CONSTRUCT,

        SERVER_ONLY,

        CONSTRUCT_ONLY,
    }
}

internal fun resolveSourceUrl(
    profile: ServerProfile,
    src: MediaSource,
    itemId: String,
    playSessionId: String?,
    token: String?,
    construct: () -> String,
): String {
    val fromServer = src.directStreamUrl?.takeIf { it.isNotEmpty() }
    return when (profile.directStreamUrl) {
        ServerProfile.DirectStreamUrl.SERVER_ONLY -> fromServer.orEmpty()
        ServerProfile.DirectStreamUrl.CONSTRUCT_ONLY -> construct()
        ServerProfile.DirectStreamUrl.PREFER_SERVER_THEN_CONSTRUCT -> fromServer ?: construct()
    }
}
