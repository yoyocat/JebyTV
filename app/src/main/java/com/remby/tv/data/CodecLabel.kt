package com.remby.tv.data

import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.videoStream
import com.remby.tv.settings.SourcePolicy

/**
 * 卡片角标。
 *
 * ❌ 不写 "1080p HEVC · DTS 5.1" —— 老人看不懂，而且这本来就不该他关心。
 * ✅ 只写一个友好词：4K / 高清 / 标清。没有信息就不显示，绝不瞎猜。
 */
object CodecLabel {

    /**
     * 角标结果缓存。
     *
     * 每张卡片每次 bind 都会问一次，而 [SourcePicker.pick] 要遍历所有片源打分
     * （每条都要算码率、分配临时 list）。列表滚动时这活儿一帧要做好几次，
     * 在 S905 上足够拖出掉帧。条目本身不可变，按 id 存一份就够了。
     * 用 "" 表示"算过，但没有角标"，跟"没算过"区分开。
     */
    private val cache = object : LinkedHashMap<String, String>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean =
            size > 400
    }

    fun badge(item: BaseItem, policy: SourcePolicy = SourcePolicy.BALANCED): String? {
        val id = item.id
        if (id.isEmpty()) return compute(item, policy)
        cache[id]?.let { return it.ifEmpty { null } }
        val v = compute(item, policy)
        cache[id] = v ?: ""
        return v
    }

    fun clear() {
        cache.clear()
    }

    private fun compute(item: BaseItem, policy: SourcePolicy): String? {
        val src = SourcePicker.pick(
            sources = item.mediaSources,
            runtimeTicks = item.runTimeTicks ?: 0L,
            policy = policy,
        ) ?: return null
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
    fun metaLine(
        item: BaseItem,
        durationMs: Long,
        policy: SourcePolicy = SourcePolicy.BALANCED,
    ): String {
        val parts = ArrayList<String>(4)
        item.productionYear?.takeIf { it > 1900 }?.let { parts.add("$it") }
        if (durationMs > 0) parts.add(minutesLabel(durationMs))
        badge(item, policy)?.let { parts.add(it) }
        return parts.joinToString(" · ")
    }

    private fun minutesLabel(ms: Long): String {
        val min = ms / 60_000L
        if (min <= 0) return ""
        return if (min >= 60) "${min / 60} 小时 ${min % 60} 分" else "$min 分钟"
    }
}
