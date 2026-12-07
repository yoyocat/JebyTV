package com.remby.tv.data

import com.remby.tv.App
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.videoStream
import com.remby.tv.settings.SourcePolicy

object CodecLabel {

    private val cache = object : LinkedHashMap<String, String>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean =
            size > 400
    }

    fun badge(
        item: BaseItem,
        policy: SourcePolicy = SourcePolicy.BALANCED,
        linkMbps: Double? = null,
    ): String? {
        val id = item.id
        if (id.isEmpty()) return compute(item, policy, linkMbps)
        cache[id]?.let { return it.ifEmpty { null } }
        val v = compute(item, policy, linkMbps)
        cache[id] = v ?: ""
        return v
    }

    fun clear() {
        cache.clear()
    }

    private fun compute(item: BaseItem, policy: SourcePolicy, linkMbps: Double?): String? {
        val src = SourcePicker.pick(
            sources = item.mediaSources,
            runtimeTicks = item.runTimeTicks ?: 0L,
            linkMbps = linkMbps,
            policy = policy,
            // 角标要和实际会播的那个片源一致，否则崩过一次之后角标还写着 4K。
            exclude = App.badSources(item.id),
        ) ?: return null
        val v = src.videoStream ?: return null
        if (v.height <= 0) return null
        val h = v.effectiveHeight
        return when {
            h >= 2000 -> "4K"
            h >= 1000 -> "高清"
            h >= 500 -> "标清"
            else -> null
        }
    }

    fun metaLine(
        item: BaseItem,
        durationMs: Long,
        policy: SourcePolicy = SourcePolicy.BALANCED,
        linkMbps: Double? = null,
    ): String {
        val parts = ArrayList<String>(4)
        item.productionYear?.takeIf { it > 1900 }?.let { parts.add("$it") }
        if (durationMs > 0) parts.add(minutesLabel(durationMs))
        badge(item, policy, linkMbps)?.let { parts.add(it) }
        return parts.joinToString(" · ")
    }

    private fun minutesLabel(ms: Long): String {
        val min = ms / 60_000L
        if (min <= 0) return ""
        return if (min >= 60) "${min / 60} 小时 ${min % 60} 分" else "$min 分钟"
    }
}
