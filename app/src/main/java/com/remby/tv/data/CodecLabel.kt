package com.remby.tv.data

import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.videoStream

/**
 * 卡片角标。
 *
 * ❌ 不写 "1080p HEVC · DTS 5.1" —— 老人看不懂，而且这本来就不该他关心。
 * ✅ 只写一个友好词：4K / 高清 / 标清。没有信息就不显示，绝不瞎猜。
 */
object CodecLabel {

    fun badge(item: BaseItem): String? {
        val src = SourcePicker.pick(item.mediaSources, item.runTimeTicks ?: 0L) ?: return null
        val v = src.videoStream ?: return null
        if (v.height <= 0) return null
        return when {
            v.height >= 2000 -> "4K"
            v.height >= 1000 -> "高清"
            v.height >= 500 -> "标清"
            else -> null
        }
    }

    /** 详情页的一行说明：年份 · 时长 · 画质 */
    fun metaLine(item: BaseItem, durationMs: Long): String {
        val parts = ArrayList<String>(4)
        item.productionYear?.takeIf { it > 1900 }?.let { parts.add("$it") }
        if (durationMs > 0) parts.add(minutesLabel(durationMs))
        badge(item)?.let { parts.add(it) }
        return parts.joinToString(" · ")
    }

    private fun minutesLabel(ms: Long): String {
        val min = ms / 60_000L
        if (min <= 0) return ""
        return if (min >= 60) "${min / 60} 小时 ${min % 60} 分" else "$min 分钟"
    }
}
