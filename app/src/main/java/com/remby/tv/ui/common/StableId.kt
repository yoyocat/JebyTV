package com.remby.tv.ui.common

/**
 * 把 Emby 的字符串 id 变成稳定的 Long，给 RecyclerView 的 stable id 用。
 *
 * ## 为什么需要
 *
 * 开了 `setHasStableIds(true)` 之后，RecyclerView 会在布局前后记住"焦点在哪一条"
 * —— 内部 `saveFocusInfo()` 记的是 `hasStableIds() ? itemId : NO_ID`，布局完
 * 按 id 找回那个 holder 再 `requestFocus()`。数据重排、重建之后焦点还能留在
 * 原来那条上，不用我们自己按 id 去 `indexOf` + 手动聚焦。
 *
 * ## 为什么不用 `id.hashCode()`
 *
 * 那是 32 位。片库两万多条时撞车概率约 6%（生日悖论：n²/2·2³²）。
 * 撞了 RecyclerView 会把两条当成同一条 —— 动画错乱、焦点跑到别的卡上，
 * 而且**偶发**，最难查。这里用 64 位 FNV-1a，两万条撞车概率约 1e-11。
 *
 * 另一个好处是不占内存：不用维护 `id → Long` 的映射表（两万条要 1~2MB，
 * 这台电视总共才 128MB 堆），跨进程也稳定。
 *
 * 返回值一定是非负数：`RecyclerView.NO_ID` 是 -1，不能被占用。
 */
fun stableIdOf(id: String?): Long {
    if (id.isNullOrEmpty()) return 0L
    var h = 0L
    for (c in id) {
        // FNV-1a：先乘质数再异或。质数是 FNV 标准的 1099511628211（0x100000001b3）
        h = (h * 1099511628211L) xor c.code.toLong()
    }
    return h and Long.MAX_VALUE
}
