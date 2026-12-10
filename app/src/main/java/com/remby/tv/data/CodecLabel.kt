package com.remby.tv.data

import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.ui.common.Strings
import com.remby.tv.api.model.BaseItem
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
            exclude = App.badSources(item.id),
        ) ?: return null
        val h = SourcePicker.effectiveHeight(src)
        if (h <= 0) return null
        return when {
            h >= 2000 -> "4K"
            h >= 1000 -> Strings.get(R.string.codec_hd)
            h >= 500 -> Strings.get(R.string.codec_sd)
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
        return if (min >= 60) {
            Strings.get(R.string.runtime_hours_minutes, min / 60, min % 60)
        } else {
            Strings.get(R.string.runtime_minutes, min)
        }
    }
}
