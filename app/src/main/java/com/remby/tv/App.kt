package com.remby.tv

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import com.remby.tv.api.Net
import com.remby.tv.capability.DeviceCapabilities
import com.remby.tv.capability.RuntimeProfile
import com.remby.tv.data.CodecLabel
import com.remby.tv.data.Repo
import com.remby.tv.data.Session
import com.remby.tv.settings.LanguagePref
import com.remby.tv.settings.LayoutPreset
import com.remby.tv.settings.PosterPreset
import com.remby.tv.settings.SourcePreset
import com.remby.tv.settings.SubtitleColor
import com.remby.tv.settings.SubtitleFont
import com.remby.tv.settings.SubtitleSize
import com.remby.tv.ui.home.HomeActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.Locale

class App : Application(), ImageLoaderFactory {

    companion object {
        lateinit var instance: App
            private set

        lateinit var session: Session
            private set

        lateinit var repo: Repo
            private set

        lateinit var capabilities: DeviceCapabilities
            private set

        lateinit var runtimeProfile: RuntimeProfile
            private set

        var bufferBudgetBytes: Int = 0
            private set

        var displayDensity: Float = 1f
            private set

        private const val LINK_TTL_MS = 10 * 60_000L

        @Volatile
        private var linkValue: Double? = null

        @Volatile
        private var linkAtMs: Long = 0L

        val linkMbps: Double?
            get() = linkValue?.takeIf {
                SystemClock.elapsedRealtime() - linkAtMs < LINK_TTL_MS
            }

        fun setLinkMbps(value: Double) {
            linkValue = value
            linkAtMs = SystemClock.elapsedRealtime()
            CodecLabel.clear()
        }

        fun clearLink() {
            linkValue = null
            linkAtMs = 0L
            CodecLabel.clear()
        }

        val layoutPreset: LayoutPreset get() = LayoutPreset.from(session.layoutPreset)
        val sourcePreset: SourcePreset get() = SourcePreset.from(session.sourcePreset)
        val posterPreset: PosterPreset get() = PosterPreset.from(session.posterPreset)
        val subtitleSize: SubtitleSize get() = SubtitleSize.from(session.subtitleSize)
        val subtitleFont: SubtitleFont get() = SubtitleFont.from(session.subtitleFont)
        val subtitleColor: SubtitleColor get() = SubtitleColor.from(session.subtitleColor)

        val systemLang: String
            get() = Locale.getDefault().language.lowercase(Locale.US).ifEmpty { "en" }

        val audioLang: String get() = session.audioLang ?: systemLang

        val subtitleLang: String get() = session.subtitleLang ?: systemLang

        val audioLangLabel: String
            get() = LanguagePref.describe(session.audioLang, systemLang)

        val subtitleLangLabel: String
            get() = LanguagePref.describe(session.subtitleLang, systemLang)

        val subtitleModeLabel: String
            get() = when (session.subtitleMode) {
                1 -> "一直开（${subtitleLangLabel}）"
                2 -> "一直关"
                else -> "自动（外语片开${subtitleLangLabel}）"
            }

        val detailPosterHeightPx: Int
            get() = posterPreset.detailHeight(runtimeProfile.posterMaxHeight(displayDensity))

        val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private const val CRASH_TS = "crash_ts"
        private const val CRASH_COUNT = "crash_count"
        private const val CRASH_LOG = "crash.log"
        private const val MAX_LOG = 96 * 1024
        private const val CRASH_PREFS = "remby_crash"
        private const val CRASH_WINDOW_MS = 120_000L
        private const val BAD_SOURCES = "bad_sources"
        private const val BAD_MAX = 64
        private const val RESTART_DELAY_MS = 700L
        private const val RESTART_WINDOW_MS = 1_500L

        /**
         * 崩溃时正在播的片源。只在本进程内有效 —— 处理器在进程被杀之前读它，
         * 不需要落盘；正常退出播放器时由 PlayerActivity 清空。
         */
        @Volatile
        var playingItem: String? = null
            private set

        @Volatile
        var playingSource: String? = null
            private set

        @Volatile
        private var badList: List<String> = emptyList()

        fun markPlaying(itemId: String?, sourceId: String?) {
            playingItem = itemId
            playingSource = sourceId
        }

        /** 崩过的片源，按条目查。选源时跳过它们，重启才有意义。 */
        fun badSources(itemId: String): Set<String> {
            if (itemId.isEmpty()) return emptySet()
            val prefix = "$itemId|"
            return badList.asSequence()
                .filter { it.startsWith(prefix) }
                .map { it.substring(prefix.length) }
                .filter { it.isNotEmpty() }
                .toSet()
        }

        /** 启动时读一次。海报每次绑定都会问，不能每次都去碰磁盘。 */
        private fun loadBadSources() {
            badList = instance.getSharedPreferences(CRASH_PREFS, MODE_PRIVATE)
                .getString(BAD_SOURCES, null)
                ?.split('\n')
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        }

        private fun rememberBadSource(itemId: String, sourceId: String) {
            if (itemId.isEmpty() || sourceId.isEmpty()) return
            val key = "$itemId|$sourceId"
            if (key in badList) return
            val entries = (listOf(key) + badList).take(BAD_MAX)
            badList = entries
            instance.getSharedPreferences(CRASH_PREFS, MODE_PRIVATE).edit()
                .putString(BAD_SOURCES, entries.joinToString("\n"))
                .commit()
        }

        private fun rememberCrashedSource() {
            val item = playingItem ?: return
            val src = playingSource ?: return
            rememberBadSource(item, src)
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        capabilities = DeviceCapabilities.detect(this)
        runtimeProfile = RuntimeProfile.decide(capabilities)
        bufferBudgetBytes = runtimeProfile.bufferBudgetBytes(capabilities.totalMemMb)
        displayDensity = resources.displayMetrics.density
        session = Session(this)
        repo = Repo(session)
        loadBadSources()
        installCrashGuard()
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient { Net.http }
        .crossfade(false)
        .respectCacheHeaders(false)
        .memoryCache {
            MemoryCache.Builder(this)
                .maxSizePercent(runtimeProfile.imageCachePercent)
                .build()
        }
        .build()

    private fun installCrashGuard() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                dumpCrash(error)
                rememberCrashedSource()
                if (allowRestart()) scheduleRestart()
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun allowRestart(): Boolean {
        val sp = getSharedPreferences(CRASH_PREFS, MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = sp.getLong(CRASH_TS, 0L)
        val count = if (now - last > CRASH_WINDOW_MS) 1 else sp.getInt(CRASH_COUNT, 0) + 1
        // commit 而不是 apply：默认处理器紧接着就杀进程，异步落盘会丢，
        // 计数器永远停在 1，这道闸就形同虚设。
        sp.edit().putLong(CRASH_TS, now).putInt(CRASH_COUNT, count).commit()
        return count <= 1
    }

    private fun scheduleRestart() {
        val intent = Intent(this, HomeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra(HomeActivity.EXTRA_CRASH_RESTART, true)
            putExtra(HomeActivity.EXTRA_CRASH_PLAYBACK, playingItem != null)
        }
        val flags = if (Build.VERSION.SDK_INT >= 23) {
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_CANCEL_CURRENT
        }
        val pi = PendingIntent.getActivity(this, 1001, intent, flags)
        val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        // set() 从 API 19 起就是非精确闹钟，什么时候响完全由系统定。
        // setWindow 至少把推迟的幅度框住，也不用申请精确闹钟权限。
        // 用 ELAPSED_REALTIME 而不是 RTC：开机对时跳一下，RTC 的 700ms 可能变成几分钟。
        am.setWindow(
            AlarmManager.ELAPSED_REALTIME,
            SystemClock.elapsedRealtime() + RESTART_DELAY_MS,
            RESTART_WINDOW_MS,
            pi,
        )
    }

    private fun dumpCrash(error: Throwable) {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        val text = "===== ${System.currentTimeMillis()} =====\n$sw\n"
        val f = File(filesDir, CRASH_LOG)
        try {
            if (f.exists() && f.length() > MAX_LOG) f.delete()
            f.appendText(text)
        } catch (_: Throwable) {
        }
    }
}
