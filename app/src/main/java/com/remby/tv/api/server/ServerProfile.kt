package com.remby.tv.api.server

import com.remby.tv.api.model.MediaSource

/**
 * 服务端能力描述。
 *
 * 这里只放「真的会影响行为」的字段 —— 每个字段都必须在适配器或上层被读到，
 * 否则就是文档而不是配置。等真正需要转码能力、搜索上限时再加回来。
 */
data class ServerProfile(
    val kind: Kind = Kind.EMBY,
    /**
     * 图片 URL 是否必须带 tag。
     *
     * 当前面板（Emby 定制版）不带 tag 会返回 500，所以必须为 true；
     * Jellyfin 允许省略，缺 tag 时仍能出图。
     */
    val imageTagRequired: Boolean = true,
    /** 直链从哪来：服务端返回 / 自己拼 / 先服务端后自己拼 */
    val directStreamUrl: DirectStreamUrl = DirectStreamUrl.PREFER_SERVER_THEN_CONSTRUCT,
) {
    enum class Kind { EMBY, JELLYFIN, UNKNOWN }

    enum class DirectStreamUrl {
        /** 先用服务端返回值，拿不到时按服务端约定构造 */
        PREFER_SERVER_THEN_CONSTRUCT,

        /** 只使用服务端返回值，拿不到就当这条源没有地址 */
        SERVER_ONLY,

        /** 服务端返回的地址不可信（定制面板会返回服务器本地 Path），一律自己拼 */
        CONSTRUCT_ONLY,
    }
}

/**
 * 直链选择的唯一实现。
 *
 * 放在这里而不是写成 [MediaServer] 的默认方法：`JellyfinAdapter` 是委托实现，
 * 接口默认方法里的 `profile` 会取到被委托对象（Emby）的 profile，静默走错分支。
 * 显式传 profile 就不会有这个问题。
 */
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
