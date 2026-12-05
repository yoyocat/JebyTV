package com.remby.tv.capability

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.util.Log
import java.util.Locale

/**
 * 设备能力快照。
 *
 * 在 Application 启动时采集一次，后续所有档位决策都只读这份快照。
 * 能力探测本身不允许把 App 带崩：任何异常都降级成保守值。
 *
 * ★ 编解码器列表是**懒**的。
 *   `MediaCodecList(ALL_CODECS)` 在 API 23 的老盒子上要几十到几百毫秒，
 *   而它只被诊断页和 HDR 判断用到 —— 放在 onCreate 里等于白吃一段冷启动预算。
 */
class DeviceCapabilities(
    val apiLevel: Int,
    val is64Bit: Boolean,
    val memoryClassMb: Int,
    private val codecsProvider: () -> Set<String> = { emptySet() },
) {
    /** 所有解码器支持的 MIME（小写）。第一次访问时才枚举 */
    val codecs: Set<String> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        runCatching { codecsProvider() }.getOrDefault(emptySet())
    }

    val videoCodecs: Set<String> by lazy { codecs.filter { it.startsWith("video/") }.toSet() }

    val audioCodecs: Set<String> by lazy { codecs.filter { it.startsWith("audio/") }.toSet() }

    /**
     * 没有独立的 HDR 探测接口；用 HEVC 解码器 + 内存档位做保守判断。
     * 只用于诊断展示，不参与档位决策。
     */
    val supportsHdr: Boolean by lazy {
        videoCodecs.any { it.contains("hevc") || it.contains("h265") } && memoryClassMb >= 128
    }

    companion object {
        private const val TAG = "RembyTV"

        fun detect(context: Context): DeviceCapabilities {
            val api = Build.VERSION.SDK_INT
            val abis = runCatching { Build.SUPPORTED_ABIS }.getOrElse { emptyArray() }
            val is64Bit = abis.any { it.contains("64", ignoreCase = true) }
            val memory = runCatching {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE)
                    as? android.app.ActivityManager
                am?.memoryClass ?: 96
            }.getOrDefault(96)

            val caps = DeviceCapabilities(
                apiLevel = api,
                is64Bit = is64Bit,
                memoryClassMb = memory,
                codecsProvider = ::readCodecs,
            )
            Log.i(TAG, "device caps api=$api abi64=$is64Bit heap=$memory")
            return caps
        }

        private fun readCodecs(): Set<String> {
            val result = HashSet<String>()
            val list = MediaCodecList(MediaCodecList.ALL_CODECS)
            for (info in list.codecInfos) {
                if (info.isEncoder) continue
                for (type in info.supportedTypes) {
                    result += type.lowercase(Locale.US)
                }
            }
            return result
        }
    }
}
