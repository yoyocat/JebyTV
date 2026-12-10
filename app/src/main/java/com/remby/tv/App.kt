package com.remby.tv

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.imageLoader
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
import com.remby.tv.settings.SkipOutro
import com.remby.tv.settings.SourcePreset
import com.remby.tv.settings.SubtitleColor
import com.remby.tv.settings.SubtitleFont
import com.remby.tv.settings.SubtitleSize
import com.remby.tv.ui.common.Strings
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
                1 -> Strings.get(R.string.subtitle_mode_always)
                2 -> Strings.get(R.string.subtitle_mode_off)
                else -> Strings.get(R.string.subtitle_mode_auto)
            }

        val autoPlayNextLabel: String
            get() = if (session.autoPlayNext) {
                Strings.get(R.string.common_on)
            } else {
                Strings.get(R.string.common_off)
            }

        val skipOutroLabel: String
            get() = SkipOutro.label(session.skipOutroSec)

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

        fun badSources(itemId: String): Set<String> {
            if (itemId.isEmpty()) return emptySet()
            val prefix = "$itemId|"
            return badList.asSequence()
                .filter { it.startsWith(prefix) }
                .map { it.substring(prefix.length) }
                .filter { it.isNotEmpty() }
                .toSet()
        }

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
        bufferBudgetBytes = runtimeProfile.bufferBudgetBytes(
            capabilities.totalMemMb,
            capabilities.heapLimitMb,
        )
        displayDensity = resources.displayMetrics.density
        session = Session(this)
        repo = Repo(session)
        loadBadSources()
        installCrashGuard()
    }

    private var imageLoaderCreated = false

    override fun newImageLoader(): ImageLoader {
        val loader = ImageLoader.Builder(this)
            .okHttpClient { Net.http }
            .crossfade(false)
            .respectCacheHeaders(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizeBytes(runtimeProfile.imageCacheBytes)
                    .build()
            }
            .build()
        imageLoaderCreated = true
        return loader
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!imageLoaderCreated) return
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW &&
            level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            imageLoader.memoryCache?.clear()
        }
    }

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
