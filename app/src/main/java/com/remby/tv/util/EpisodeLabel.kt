package com.remby.tv.util

import com.remby.tv.api.model.BaseItem

fun episodeNumberLabel(item: BaseItem): String {
    val ep = item.indexNumber ?: return ""
    val season = item.parentIndexNumber ?: 0
    return if (season > 1) "第${season}季 第${ep}集" else "第${ep}集"
}

fun episodeNameSuffix(item: BaseItem): String {
    val name = item.name.trim()
    if (name.isEmpty()) return ""
    val num = episodeNumberLabel(item)
    if (num.isEmpty()) return name

    val flat = name.filterNot { it.isWhitespace() }
    val flatNum = num.filterNot { it.isWhitespace() }
    return when {
        flat == flatNum -> ""
        flat.contains(flatNum) -> name
        flat.startsWith("第") && flatNum.contains(flat) -> ""
        else -> name
    }
}

fun episodeTitle(item: BaseItem): String {
    val num = episodeNumberLabel(item)
    val name = episodeNameSuffix(item)
    if (num.isEmpty()) return name.ifEmpty { item.displayName }
    if (name.isEmpty()) return num
    return "$num · $name"
}
