package com.remby.tv.data

import android.content.Context
import android.content.SharedPreferences
import com.remby.tv.settings.LayoutPreset
import com.remby.tv.settings.PosterPreset
import com.remby.tv.settings.SourcePreset

/**
 * 会话持久化。开机直进首页、不用重新登录，靠的就是这里。
 */
class Session(context: Context) {

    companion object {
        private const val SP_NAME = "remby_session"
        const val DEFAULT_SERVER = "https://look.bigmelook.com"
        const val DEFAULT_DEVICE_ID = "9e4de3fc8a50568d"
    }

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    var server: String
        get() = sp.getString("server", DEFAULT_SERVER) ?: DEFAULT_SERVER
        set(v) = sp.edit().putString("server", v.trim().trimEnd('/')).apply()

    var token: String?
        get() = sp.getString("token", null)
        set(v) = sp.edit().putString("token", v).apply()

    var userId: String?
        get() = sp.getString("userId", null)
        set(v) = sp.edit().putString("userId", v).apply()

    var userName: String?
        get() = sp.getString("userName", null)
        set(v) = sp.edit().putString("userName", v).apply()

    /** ★ 这个值必须在面板设备白名单里，否则所有接口 403。设置里可改 */
    var deviceId: String
        get() = sp.getString("deviceId", DEFAULT_DEVICE_ID) ?: DEFAULT_DEVICE_ID
        set(v) = sp.edit().putString("deviceId", v.trim()).apply()

    /** 服务端方言；登录时探测一次，默认按 Emby 兼容模式 */
    var serverKind: String
        get() = sp.getString("serverKind", "EMBY") ?: "EMBY"
        set(v) = sp.edit().putString("serverKind", v).apply()

    /** 是否显示"可能播不了"的条目。默认 false —— 老人不该踩坑 */
    var showAll: Boolean
        get() = sp.getBoolean("showAll", false)
        set(v) = sp.edit().putBoolean("showAll", v).apply()

    /**
     * 字幕策略：
     *   0 = 自动（音轨不是中文时才开中文字幕）
     *   1 = 一直开中文字幕
     *   2 = 一直关
     */
    var subtitleMode: Int
        get() = sp.getInt("subtitleMode", 0)
        set(v) = sp.edit().putInt("subtitleMode", v).apply()

    val subtitleModeLabel: String
        get() = when (subtitleMode) {
            1 -> "一直开中文字幕"
            2 -> "一直关"
            else -> "自动（外语片自动开中文字幕）"
        }

    /** 界面密度预设；AUTO 会在低密度大屏上自动放大布局 */
    var layoutPreset: String
        get() = sp.getString("layoutPreset", LayoutPreset.AUTO.name)
            ?: LayoutPreset.AUTO.name
        set(v) = sp.edit().putString("layoutPreset", v).apply()

    /** 选源策略预设；AUTO 等价于原有平衡策略 */
    var sourcePreset: String
        get() = sp.getString("sourcePreset", SourcePreset.BALANCED.name)
            ?: SourcePreset.BALANCED.name
        set(v) = sp.edit().putString("sourcePreset", v).apply()

    /** 海报请求尺寸预设；AUTO 沿用运行时档位与旧默认值 */
    var posterPreset: String
        get() = sp.getString("posterPreset", PosterPreset.AUTO.name)
            ?: PosterPreset.AUTO.name
        set(v) = sp.edit().putString("posterPreset", v).apply()

    /** 上次播放的条目 id，首页焦点停在这张卡上 */
    var lastItemId: String?
        get() = sp.getString("lastItemId", null)
        set(v) = sp.edit().putString("lastItemId", v).apply()

    /**
     * 媒体库列表的本地副本（id \t 名字 \t 类型，一行一个）。
     * 开机时先拿它把顶部标签画出来，再去后台刷新。
     */
    var librariesRaw: String?
        get() = sp.getString("libraries", null)
        set(v) = sp.edit().putString("libraries", v).apply()

    /**
     * 被藏起来的媒体库 id（逗号分隔）。
     *
     * 这台服务器有 12 个库，一屏标签条放不下，老人要划好几下才找得到。
     * 用不上的库（相声小品、演唱会…）在设置里关掉就行。
     */
    private var hiddenLibraries: String
        get() = sp.getString("hiddenLibraries", "").orEmpty()
        set(v) = sp.edit().putString("hiddenLibraries", v).apply()

    fun isLibraryHidden(id: String): Boolean =
        hiddenLibraries.split(',').any { it.trim() == id }

    fun setLibraryHidden(id: String, hidden: Boolean) {
        val ids = hiddenLibraries.split(',').filter { it.isNotBlank() }.toMutableSet()
        if (hidden) ids.add(id) else ids.remove(id)
        hiddenLibraries = ids.joinToString(",")
    }

    val hiddenLibraryCount: Int
        get() = hiddenLibraries.split(',').count { it.isNotBlank() }

    val isLoggedIn: Boolean
        get() = !token.isNullOrEmpty() && !userId.isNullOrEmpty()

    fun saveLogin(
        server: String,
        token: String,
        userId: String,
        userName: String,
        serverKind: String = "EMBY",
    ) {
        sp.edit()
            .putString("server", server.trim().trimEnd('/'))
            .putString("token", token)
            .putString("userId", userId)
            .putString("userName", userName)
            .putString("serverKind", serverKind)
            .apply()
    }

    /** 只清登录态，保留服务器地址和设备 id（老人不用重填） */
    fun logout() {
        sp.edit().remove("token").remove("userId").remove("userName").apply()
    }
}
