package com.remby.tv.api.server

/**
 * 服务端能力描述。
 *
 * 现在所有值都是默认值，行为与原有 Emby 实现完全一致。
 * 后续做服务端方言探测时，只需要把探测结果写进这里，上层无需改动。
 */
data class ServerProfile(
    val kind: Kind = Kind.EMBY,
    val supportsTranscoding: Boolean = false,
    val imageTagRequired: Boolean = true,
    val searchResultLimit: Int = 20,
    val directStreamUrl: DirectStreamUrl = DirectStreamUrl.PREFER_SERVER_THEN_CONSTRUCT,
) {
    enum class Kind { EMBY, JELLYFIN, UNKNOWN }

    enum class DirectStreamUrl {
        /** 先用服务端返回值，拿不到时按服务端约定构造 */
        PREFER_SERVER_THEN_CONSTRUCT,

        /** 只使用服务端返回值 */
        SERVER_ONLY,
    }
}
