package com.remby.tv.util

import com.remby.tv.api.model.BaseItem

fun episodeNumberLabel(item: BaseItem): String {
    val ep = item.indexNumber ?: return ""
    val season = item.parentIndexNumber ?: 0
    return if (season > 1) "第${season}季 第${ep}集" else "第${ep}集"
}

fun episodeTitle(item: BaseItem): String {
    val num = episodeNumberLabel(item)
    if (num.isEmpty()) return item.displayName
    val name = item.name.trim()
    return when {
        name.isEmpty() -> num
        name.contains(num) -> name
        else -> "$num · $name"
    }
}
