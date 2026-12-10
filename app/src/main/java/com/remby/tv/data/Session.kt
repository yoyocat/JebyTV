package com.remby.tv.data

import android.content.Context
import android.content.SharedPreferences
import com.remby.tv.BuildConfig
import com.remby.tv.settings.LayoutPreset
import com.remby.tv.settings.PosterPreset
import com.remby.tv.settings.SourcePreset
import com.remby.tv.settings.SubtitleColor
import com.remby.tv.settings.SubtitleFont
import com.remby.tv.settings.SubtitleSize
import java.util.Locale
import java.util.UUID

class Session(context: Context) {

    companion object {
        private const val SP_NAME = "remby_session"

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

    var deviceId: String
        get() = sp.getString("deviceId", null)?.takeIf { it.isNotBlank() } ?: createDeviceId()
        set(v) = sp.edit().putString("deviceId", v.trim()).apply()

    private fun createDeviceId(): String {
        val id = UUID.randomUUID().toString()
            .replace("-", "")
            .lowercase(Locale.US)
            .take(DEVICE_ID_LEN)
        sp.edit().putString("deviceId", id).apply()
        return id
    }

    var serverKind: String
        get() = sp.getString("serverKind", "EMBY") ?: "EMBY"
        set(v) = sp.edit().putString("serverKind", v).apply()

    var showAll: Boolean
        get() = sp.getBoolean("showAll", false)
        set(v) = sp.edit().putBoolean("showAll", v).apply()

    var subtitleMode: Int
        get() = sp.getInt("subtitleMode", 0)
        set(v) = sp.edit().putInt("subtitleMode", v).apply()

    var audioLang: String?
        get() = sp.getString("audioLang", null)
        set(v) = sp.edit().putString("audioLang", v).apply()

    var subtitleLang: String?
        get() = sp.getString("subtitleLang", null)
        set(v) = sp.edit().putString("subtitleLang", v).apply()

    var subtitleColor: String
        get() = sp.getString("subtitleColor", SubtitleColor.WHITE.name)
            ?: SubtitleColor.WHITE.name
        set(v) = sp.edit().putString("subtitleColor", v).apply()

    var subtitleSize: String
        get() = sp.getString("subtitleSize", SubtitleSize.NORMAL.name)
            ?: SubtitleSize.NORMAL.name
        set(v) = sp.edit().putString("subtitleSize", v).apply()

    var subtitleFont: String
        get() = sp.getString("subtitleFont", SubtitleFont.DEFAULT.name)
            ?: SubtitleFont.DEFAULT.name
        set(v) = sp.edit().putString("subtitleFont", v).apply()

    var layoutPreset: String
        get() = sp.getString("layoutPreset", LayoutPreset.AUTO.name)
            ?: LayoutPreset.AUTO.name
        set(v) = sp.edit().putString("layoutPreset", v).apply()

    var sourcePreset: String
        get() = sp.getString("sourcePreset", SourcePreset.BALANCED.name)
            ?: SourcePreset.BALANCED.name
        set(v) = sp.edit().putString("sourcePreset", v).apply()

    var posterPreset: String
        get() = sp.getString("posterPreset", PosterPreset.AUTO.name)
            ?: PosterPreset.AUTO.name
        set(v) = sp.edit().putString("posterPreset", v).apply()

    var autoPlayNext: Boolean
        get() = sp.getBoolean("autoPlayNext", false)
        set(v) = sp.edit().putBoolean("autoPlayNext", v).apply()

    var skipOutroSec: Int
        get() = sp.getInt("skipOutroSec", 0)
        set(v) = sp.edit().putInt("skipOutroSec", v.coerceAtLeast(0)).apply()

    var lastItemId: String?
        get() = sp.getString("lastItemId", null)
        set(v) = sp.edit().putString("lastItemId", v).apply()

    var librariesRaw: String?
        get() = sp.getString("libraries", null)
        set(v) = sp.edit().putString("libraries", v).apply()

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

    fun librarySort(libId: String): Int? =
        libraryPrefs()[libId]?.get(0)?.takeIf { it.isNotEmpty() }?.toIntOrNull()

    fun setLibrarySort(libId: String, index: Int) {
        val map = libraryPrefs()
        val cur = map[libId] ?: arrayOf("", "")
        map[libId] = arrayOf(index.toString(), cur[1])
        writeLibraryPrefs(map)
    }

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

    fun logout() {
        sp.edit().remove("token").remove("userId").remove("userName").apply()
    }
}
