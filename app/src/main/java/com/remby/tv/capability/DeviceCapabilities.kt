package com.remby.tv.capability

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.util.Log
import java.util.Locale

class DeviceCapabilities(
    val apiLevel: Int,
    val is64Bit: Boolean,
    val memoryClassMb: Int,
    private val codecsProvider: () -> Set<String> = { emptySet() },
) {
    val codecs: Set<String> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        runCatching { codecsProvider() }.getOrDefault(emptySet())
    }

    val videoCodecs: Set<String> by lazy { codecs.filter { it.startsWith("video/") }.toSet() }

    val audioCodecs: Set<String> by lazy { codecs.filter { it.startsWith("audio/") }.toSet() }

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
