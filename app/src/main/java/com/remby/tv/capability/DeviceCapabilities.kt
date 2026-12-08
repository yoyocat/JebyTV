package com.remby.tv.capability

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.util.Log
import java.util.Locale

class DeviceCapabilities(
    val apiLevel: Int,
    val is64Bit: Boolean,
    val memoryClassMb: Int,
    val totalMemMb: Int = 0,
    val largeMemoryClassMb: Int = 0,
    val runtimeMaxMb: Int = 0,
    private val codecsProvider: () -> Set<String> = { emptySet() },
) {
    val heapLimitMb: Int
        get() {
            if (runtimeMaxMb <= 0) return memoryClassMb
            val declared = if (largeMemoryClassMb > memoryClassMb) {
                largeMemoryClassMb
            } else {
                memoryClassMb
            }
            return minOf(declared, runtimeMaxMb)
        }

    val codecs: Set<String> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        runCatching { codecsProvider() }.getOrDefault(emptySet())
    }

    val videoCodecs: Set<String> by lazy { codecs.filter { it.startsWith("video/") }.toSet() }

    val audioCodecs: Set<String> by lazy { codecs.filter { it.startsWith("audio/") }.toSet() }

    val supportsHdr: Boolean by lazy {
        videoCodecs.any { it.contains("hevc") || it.contains("h265") } && memoryClassMb >= 128
    }

    companion object {
        private const val TAG = "JebyTV"

        fun detect(context: Context): DeviceCapabilities {
            val api = Build.VERSION.SDK_INT
            val abis = runCatching { Build.SUPPORTED_ABIS }.getOrElse { emptyArray() }
            val is64Bit = abis.any { it.contains("64", ignoreCase = true) }
            val am = runCatching {
                context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            }.getOrNull()
            val memory = runCatching { am?.memoryClass ?: 96 }.getOrDefault(96)
            val largeMemory = runCatching { am?.largeMemoryClass ?: 0 }.getOrDefault(0)
            val runtimeMax = runCatching {
                (Runtime.getRuntime().maxMemory() / (1024L * 1024L)).toInt()
            }.getOrDefault(0)
            val totalMem = runCatching {
                val info = ActivityManager.MemoryInfo()
                am?.getMemoryInfo(info)
                (info.totalMem / (1024L * 1024L)).toInt()
            }.getOrDefault(0)

            val caps = DeviceCapabilities(
                apiLevel = api,
                is64Bit = is64Bit,
                memoryClassMb = memory,
                totalMemMb = totalMem,
                largeMemoryClassMb = largeMemory,
                runtimeMaxMb = runtimeMax,
                codecsProvider = ::readCodecs,
            )
            Log.i(
                TAG,
                "device caps api=$api abi64=$is64Bit heap=$memory/$largeMemory " +
                    "runtime=$runtimeMax limit=${caps.heapLimitMb} totalRam=${totalMem}MB",
            )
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
