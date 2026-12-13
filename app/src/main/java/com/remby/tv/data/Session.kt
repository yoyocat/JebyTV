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

        private const val KEY_ACCOUNTS = "accounts"
        private const val KEY_CURRENT = "current"
        private const val KEY_SERVER = "server"
        private const val KEY_LAST_USER = "lastUser"

        private const val LEGACY_TOKEN = "token"
        private const val LEGACY_USER_ID = "userId"
        private const val LEGACY_USER_NAME = "userName"
        private const val LEGACY_KIND = "serverKind"
        private const val KEY_LIBRARIES = "libraries"
        private const val KEY_LAST_ITEM = "lastItemId"
        private const val KEY_HIDDEN_RESUME = "hiddenResume"
        private const val HIDDEN_RESUME_MAX = 200
    }

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    private class Holder(val account: Account?)

    @Volatile
    private var accountsCache: List<Account>? = null

    @Volatile
    private var currentHolder: Holder? = null

    init {
        migrateLegacy()
    }

    private var accountsRaw: String
        get() = sp.getString(KEY_ACCOUNTS, "").orEmpty()
        set(v) {
            accountsCache = null
            currentHolder = null
            sp.edit().putString(KEY_ACCOUNTS, v).apply()
        }

    private var currentKey: String
        get() = sp.getString(KEY_CURRENT, "").orEmpty()
        set(v) {
            currentHolder = null
            sp.edit().putString(KEY_CURRENT, v).apply()
        }

    private fun stored(): List<Account> {
        accountsCache?.let { return it }
        val list = Accounts.decode(accountsRaw)
        accountsCache = list
        return list
    }

    val accounts: List<Account>
        get() = Accounts.usable(stored())

    val current: Account?
        get() = (currentHolder ?: Holder(Accounts.find(stored(), currentKey)).also { currentHolder = it }).account

    val server: String
        get() = current?.server ?: sp.getString(KEY_SERVER, null) ?: BuildConfig.DEFAULT_SERVER

    val token: String?
        get() = current?.token

    val userId: String?
        get() = current?.userId

    val userName: String?
        get() = current?.userName

    val serverKind: String
        get() = current?.serverKind ?: "EMBY"

    val isLoggedIn: Boolean
        get() = current != null

    val lastUserName: String
        get() = sp.getString(KEY_LAST_USER, null) ?: current?.userName.orEmpty()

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

    var subtitleOnline: Boolean
        get() = sp.getBoolean("subtitleOnline", false)
        set(v) = sp.edit().putBoolean("subtitleOnline", v).apply()

    var subdlKey: String
        get() = sp.getString("subdlKey", "").orEmpty()
        set(v) = sp.edit().putString("subdlKey", v.trim()).apply()

    var assrtToken: String
        get() = sp.getString("assrtToken", "").orEmpty()
        set(v) = sp.edit().putString("assrtToken", v.trim()).apply()

    var subtitleSync: Boolean
        get() = sp.getBoolean("subtitleSync", false)
        set(v) = sp.edit().putBoolean("subtitleSync", v).apply()

    var skipOutroSec: Int
        get() = sp.getInt("skipOutroSec", 0)
        set(v) = sp.edit().putInt("skipOutroSec", v.coerceAtLeast(0)).apply()

    private fun scoped(name: String): String {
        val a = current ?: return name
        return "${a.server}\t${a.userId}\t$name"
    }

    var lastItemId: String?
        get() = sp.getString(scoped(KEY_LAST_ITEM), null)
        set(v) = sp.edit().putString(scoped(KEY_LAST_ITEM), v).apply()

    var librariesRaw: String?
        get() = sp.getString(scoped(KEY_LIBRARIES), null)
        set(v) = sp.edit().putString(scoped(KEY_LIBRARIES), v).apply()

    private var hiddenResumeRaw: String
        get() = sp.getString(scoped(KEY_HIDDEN_RESUME), "").orEmpty()
        set(v) = sp.edit().putString(scoped(KEY_HIDDEN_RESUME), v).apply()

    fun hiddenResume(): Set<String> =
        hiddenResumeRaw.split(',').filter { it.isNotBlank() }.toSet()

    fun isResumeHidden(id: String): Boolean =
        id.isNotEmpty() && hiddenResumeRaw.split(',').any { it == id }

    fun hideResume(id: String) {
        if (id.isEmpty()) return
        val ids = hiddenResume().toMutableSet()
        if (!ids.add(id)) return
        hiddenResumeRaw = ids.toList().takeLast(HIDDEN_RESUME_MAX).joinToString(",")
    }

    fun unhideResume(id: String) {
        if (id.isEmpty()) return
        val ids = hiddenResume().toMutableSet()
        if (!ids.remove(id)) return
        hiddenResumeRaw = ids.joinToString(",")
    }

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
        val clean = server.trim().trimEnd('/')
        val account = Account(clean, userId, userName, token, serverKind)
        accountsRaw = Accounts.encode(Accounts.upsert(stored(), account))
        currentKey = Accounts.key(account)
        sp.edit()
            .putString(KEY_SERVER, clean)
            .putString(KEY_LAST_USER, userName)
            .apply()
    }

    fun switchTo(account: Account) {
        if (Accounts.find(stored(), account.key) == null) return
        currentKey = account.key
        sp.edit()
            .putString(KEY_SERVER, account.server)
            .putString(KEY_LAST_USER, account.displayName)
            .apply()
    }

    fun logout() {
        val a = current ?: return
        accountsRaw = Accounts.encode(Accounts.remove(stored(), a))
        currentKey = ""
        sp.edit()
            .putString(KEY_SERVER, a.server)
            .putString(KEY_LAST_USER, a.displayName)
            .apply()
    }

    private fun migrateLegacy() {
        if (currentKey.isNotEmpty()) return
        val token = sp.getString(LEGACY_TOKEN, null)
        val uid = sp.getString(LEGACY_USER_ID, null)
        if (token.isNullOrEmpty() || uid.isNullOrEmpty()) return
        val server = (sp.getString(KEY_SERVER, null) ?: BuildConfig.DEFAULT_SERVER)
            .trim()
            .trimEnd('/')
        if (server.isEmpty()) return

        val account = Account(
            server = server,
            userId = uid,
            userName = sp.getString(LEGACY_USER_NAME, null).orEmpty(),
            token = token,
            serverKind = sp.getString(LEGACY_KIND, null) ?: "EMBY",
        )
        accountsRaw = Accounts.encode(Accounts.upsert(stored(), account))
        currentKey = Accounts.key(account)

        val editor = sp.edit()
            .remove(LEGACY_TOKEN)
            .remove(LEGACY_USER_ID)
            .remove(LEGACY_USER_NAME)
            .remove(LEGACY_KIND)
        sp.getString(KEY_LIBRARIES, null)?.let { editor.putString(scoped(KEY_LIBRARIES), it) }
        sp.getString(KEY_LAST_ITEM, null)?.let { editor.putString(scoped(KEY_LAST_ITEM), it) }
        editor.remove(KEY_LIBRARIES).remove(KEY_LAST_ITEM).apply()
    }
}
