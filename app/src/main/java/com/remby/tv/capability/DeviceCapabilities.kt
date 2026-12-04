package com.remby.tv.capability

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.util.Log

/**
 * 设备能力快照。
 *
 * 在 Application 启动时采集一次，后续所有档位决策都只读这份快照。
 * 能力探测本身不允许把 App 带崩：任何异常都降级成保守值。
 */
data class DeviceCapabilities(
    val apiLevel: Int,
    val is64Bit: Boolean,
    val memoryClassMb: Int,
    val videoCodecs: Set<String>,
    val audioCodecs: Set<String>,
    val supportsHdr: Boolean,
) {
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

            val codecs = runCatching { readCodecs() }.getOrElse { emptySet() }
            val video = codecs.filter { it.startsWith("video/") }.toSet()
            val audio = codecs.filter { it.startsWith("audio/") }.toSet()

            // 没有独立的 HDR 探测接口；用 HEVC 解码器 + 内存档位做保守判断。
            val hdr = (video.any { it.contains("hevc") || it.contains("h265") }) && memory >= 128

            val caps = DeviceCapabilities(
                apiLevel = api,
                is64Bit = is64Bit,
                memoryClassMb = memory,
                videoCodecs = video,
                audioCodecs = audio,
                supportsHdr = hdr,
            )
            Log.i(TAG, "device caps api=$api abi64=$is64Bit heap=$memory codecs=${codecs.size} hdr=$hdr")
            return caps
        }

        private fun readCodecs(): Set<String> {
            val result = HashSet<String>()
            val list = MediaCodecList(MediaCodecList.ALL_CODECS)
            for (info in list.codecInfos) {
                if (info.isEncoder) continue
                for (type in info.supportedTypes) {
                    result += type.lowercase(java.util.Locale.US)
                }
            }
            return result
        }
    }
}
