package com.remby.tv.data

import android.content.Context
import android.content.SharedPreferences
import com.remby.tv.BuildConfig
import com.remby.tv.settings.LayoutPreset
import com.remby.tv.settings.PosterPreset
import com.remby.tv.settings.SourcePreset
import java.util.Locale
import java.util.UUID

/**
 * 会话持久化。开机直进首页、不用重新登录，靠的就是这里。
 */
class Session(context: Context) {

    companion object {
        private const val SP_NAME = "remby_session"

        /** 设备 id 长度；和服务端历史格式保持一致（16 位十六进制） */
        private const val DEVICE_ID_LEN = 16
    }

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    var server: String
        get() = sp.getString("server", null)
            ?: BuildConfig.DEFAULT_SERVER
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

    /**
     * 设备 id。服务端可能对设备做白名单，没授权一律 403，所以设置里可改。
     *
     * 每台设备一个：第一次读到时生成并落盘，之后一直不变（退出登录也不清）。
     * 写死一个共用 id 等于把白名单作废 —— 服务端没法按设备限流/封禁/审计。
     */
    var deviceId: String
        get() = sp.getString("deviceId", null)?.takeIf { it.isNotBlank() } ?: createDeviceId()
        set(v) = sp.edit().putString("deviceId", v.trim()).apply()

    /** 生成并落盘。只在该设备第一次读 deviceId 时走一次 */
    private fun createDeviceId(): String {
        val id = UUID.randomUUID().toString()
            .replace("-", "")
            .lowercase(Locale.US)
            .take(DEVICE_ID_LEN)
        sp.edit().putString("deviceId", id).apply()
        return id
    }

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

    /**
     * 顶部标签的排列顺序（媒体库 id，逗号分隔）。
     *
     * 空 = 按服务端返回的顺序。只存 id 不存名字：服务商改名不该让顺序失效。
     * 顺序表里没有的库（新加的）排到最后，彼此保持服务端顺序 ——
     * 加一个库不该把用户排好的顺序打乱。
     */
    private var tabOrderRaw: String
        get() = sp.getString("tabOrder", "").orEmpty()
        set(v) = sp.edit().putString("tabOrder", v).apply()

    fun tabOrder(): List<String> =
        tabOrderRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun setTabOrder(ids: List<String>) {
        tabOrderRaw = ids.joinToString(",")
    }

    val isLoggedIn: Boolean
        get() = !token.isNullOrEmpty() && !userId.isNullOrEmpty()

    // ------------------------------------------------------------ 媒体库默认值

    /**
     * 每个媒体库的默认排序 / 默认筛选。
     *
     * 一行一个库：`库id \t 排序下标 \t 筛选编码`（后两项为空表示没设过）。
     * 用途是给家里老人配一次就长期生效 —— 比如"电影"固定成"国产 + 按添加日期"，
     * 不用每次进标签都手动改一遍。
     *
     * 排序下标是 `HomeActivity.sortOptions` 的下标，筛选编码见 [LibraryFilter.encode]。
     * 下标越界一律当没设过（排序选项以后可能增减），别让一条旧数据把首页弄崩。
     */
    private var libraryPrefsRaw: String
        get() = sp.getString("libraryPrefs", "").orEmpty()
        set(v) = sp.edit().putString("libraryPrefs", v).apply()

    private fun libraryPrefs(): MutableMap<String, Array<String>> {
        val map = LinkedHashMap<String, Array<String>>()
        libraryPrefsRaw.lineSequence().forEach { line ->
            val p = line.split('\t')
            if (p.size >= 3 && p[0].isNotEmpty()) {
                map[p[0]] = arrayOf(p[1], p[2])
            }
        }
        return map
    }

    private fun writeLibraryPrefs(map: Map<String, Array<String>>) {
        libraryPrefsRaw = map.entries
            .filter { it.value[0].isNotEmpty() || it.value[1].isNotEmpty() }
            .joinToString("\n") { "${it.key}\t${it.value[0]}\t${it.value[1]}" }
    }

    /** 这个库的默认排序下标；没设过返回 null（由调用方决定默认用哪个） */
    fun librarySort(libId: String): Int? =
        libraryPrefs()[libId]?.get(0)?.takeIf { it.isNotEmpty() }?.toIntOrNull()

    fun setLibrarySort(libId: String, index: Int) {
        val map = libraryPrefs()
        val cur = map[libId] ?: arrayOf("", "")
        map[libId] = arrayOf(index.toString(), cur[1])
        writeLibraryPrefs(map)
    }

    /** 这个库的默认筛选；没设过返回 null */
    fun libraryFilter(libId: String): LibraryFilter? {
        val raw = libraryPrefs()[libId]?.get(1)?.takeIf { it.isNotEmpty() } ?: return null
        return LibraryFilter.decode(raw)
    }

    fun setLibraryFilter(libId: String, filter: LibraryFilter) {
        val map = libraryPrefs()
        val cur = map[libId] ?: arrayOf("", "")
        map[libId] = arrayOf(cur[0], filter.encode())
        writeLibraryPrefs(map)
    }

    fun clearLibraryPrefs(libId: String) {
        val map = libraryPrefs()
        map.remove(libId)
        writeLibraryPrefs(map)
    }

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
