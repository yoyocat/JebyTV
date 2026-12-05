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
import com.remby.tv.settings.LayoutPreset
import com.remby.tv.settings.PosterPreset
import com.remby.tv.settings.SourcePreset
import com.remby.tv.ui.home.HomeActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * 全局兜底。
 *
 * 这台电视（Amlogic S905 / Android 6.0.1）上，硬解在某些片源上会在 native 层崩，
 * 栈是 MediaCodec.native_flush 之类，Java 层 try/catch 抓不到 —— 只能靠这里。
 * 崩了就 0.7 秒后自动回到首页，而不是黑屏或者"应用已停止运行"。
 */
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

        /**
         * 最近一次链路探测结果，供选源与缓冲策略共用。
         *
         * 有有效期：换服务器、换网络之后旧读数没有意义，过期就当没探测过，
         * 退回预设里的固定码率上限。
         */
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
            // 角标是按旧链路算出来的，清掉让它按新读数重算
            CodecLabel.clear()
        }

        /** 换服务器 / 换设备 id / 退出登录时调用：旧链路的读数对新服务器不成立 */
        fun clearLink() {
            linkValue = null
            linkAtMs = 0L
            CodecLabel.clear()
        }

        val layoutPreset: LayoutPreset get() = LayoutPreset.from(session.layoutPreset)
        val sourcePreset: SourcePreset get() = SourcePreset.from(session.sourcePreset)
        val posterPreset: PosterPreset get() = PosterPreset.from(session.posterPreset)

        /** 详情页海报请求高度：AUTO 时沿用 RuntimeProfile 的旧逻辑 */
        val detailPosterHeightPx: Int get() = posterPreset.detailHeight(runtimeProfile.posterMaxHeight)

        /**
         * 后台任务的公共作用域。用于"Activity 已经销毁但请求还要发完"的场景
         * （比如退出播放器时的最后一次进度回报）。刻意不随 Activity 取消。
         */
        val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private const val CRASH_TS = "crash_ts"
        private const val CRASH_COUNT = "crash_count"
        private const val CRASH_LOG = "crash.log"
        private const val MAX_LOG = 96 * 1024
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        capabilities = DeviceCapabilities.detect(this)
        runtimeProfile = RuntimeProfile.decide(capabilities)
        session = Session(this)
        repo = Repo(session)
        installCrashGuard()
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient { Net.http }
        .crossfade(false)
        .respectCacheHeaders(false)
        // 默认内存缓存是 maxMemory 的 25%。这台电视开了 largeHeap，
        // 25% 可能是一百多 MB 的位图 —— 海报不该占这么多
        .memoryCache {
            MemoryCache.Builder(this)
                .maxSizePercent(runtimeProfile.imageCachePercent)
                .build()
        }
        .build()

    // ------------------------------------------------------------ 崩溃兜底

    private fun installCrashGuard() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                dumpCrash(error)
                if (allowRestart()) scheduleRestart()
            } catch (_: Throwable) {
                // 兜底里再出错就放弃，交给系统
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** 2 分钟内崩 3 次就不重启了，否则会变成无限重启 */
    private fun allowRestart(): Boolean {
        val sp = getSharedPreferences("remby_crash", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = sp.getLong(CRASH_TS, 0L)
        var count = sp.getInt(CRASH_COUNT, 0)
        count = if (now - last > 120_000L) 1 else count + 1
        sp.edit().putLong(CRASH_TS, now).putInt(CRASH_COUNT, count).apply()
        return count <= 3
    }

    private fun scheduleRestart() {
        val intent = Intent(this, HomeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra(HomeActivity.EXTRA_CRASH_RESTART, true)
        }
        val flags = if (Build.VERSION.SDK_INT >= 23) {
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_CANCEL_CURRENT
        }
        val pi = PendingIntent.getActivity(this, 1001, intent, flags)
        val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        am.set(AlarmManager.RTC, System.currentTimeMillis() + 700L, pi)
    }

    /** 留一份崩溃栈，方便远程排查是哪个解码器挂的 */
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
