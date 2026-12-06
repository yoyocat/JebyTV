package com.remby.tv.ui.home

/**
 * 焦点可以落在哪一块区域。
 *
 * 以前"焦点该在哪"是靠 [com.remby.tv.ui.home.HomeActivity] 里的几个字段表达的
 * （`pendingFocusId` / `pendingHomeFocusId` / `wantGridFocus`），加一种能点进去的
 * 界面就多一个字段。现在换成"区域 + 条目 id"，加页面只是多一个枚举值。
 *
 * 这里**不含标签条**：标签条的焦点是"用户在挑哪个库"，由 [TabInput] 那套管，
 * 跟"上次停在哪张卡"不是一回事。
 */
enum class Slot {
    CONTINUE,
    RECENT,
    GRID,

    /** 搜索结果那一格。它和 [GRID] 是两个不同的 RecyclerView */
    SEARCH,
}

/**
 * "想聚焦哪一条"。
 *
 * [itemId] 为 null 表示"这一块的第一条"，不指向具体某张卡 ——
 * 比如刚钻进一部剧，焦点该落在第 1 集，而不是"上次那集"。
 */
data class FocusTarget(val slot: Slot, val itemId: String? = null)

/** 算出来的落点：哪个区域的第几条 */
data class Hit(val slot: Slot, val index: Int)

/**
 * [resolveFocus] 需要知道的"屏幕上现在有什么"。
 *
 * 抽成接口是为了让 [resolveFocus] 保持纯函数：Activity 拿真实适配器实现，
 * 单测里给个几行的假实现。这样"焦点该落哪儿"这件事终于能测了 ——
 * 以前它散在 Activity 里，一行都测不了。
 */
interface FocusData {
    /** 这一块现在是不是真的显示着（不是 GONE，也不是被别的页盖住） */
    fun isVisible(slot: Slot): Boolean

    fun count(slot: Slot): Int

    /** 这条 id 在这一块里是第几条，不在就 -1 */
    fun indexOf(slot: Slot, id: String): Int
}

/**
 * 候选全落空时的兜底顺序：先上面那排，再下面那排，最后网格 / 搜索。
 *
 * 顺序固定下来是为了"可预期"：同一个场景每次落在同一块区域，
 * 而不是看哪个 View 先被系统量出来。
 */
private val SLOT_FALLBACK_ORDER = listOf(Slot.CONTINUE, Slot.RECENT, Slot.GRID, Slot.SEARCH)

/**
 * 按优先级算出焦点该落在哪一条。
 *
 * 规则（四条，都是为了修掉实际踩过的 bug）：
 *
 * 1. **不可见的区域直接跳过。** 以前从分集网格退回首页时，焦点被要求落在
 *    "网格的第 4 集"上，而网格已经 `hide()` —— 焦点落到一个 GONE 的 View 上，
 *    屏幕上什么焦点框都没有。现在这条规则让那类问题不可能再发生。
 * 2. **id 找不到就试下一个候选，不急着退到第一条。** 看完的那一集会被从
 *    「继续观看」里摘掉，但它还在「最近添加」里 —— 这时候应该落到「最近添加」
 *    那张卡上，而不是"继续观看第一张"。
 * 3. **候选都落空时，退到"候选所在区域的第一条"。** 那一排还在、只是这张卡没了，
 *    留在同一排比跳到别处更不容易让人懵。
 * 4. **连候选的区域都不可见，才按 [SLOT_FALLBACK_ORDER] 找第一个有内容的区域。**
 *    都没有就返回 null，由调用方把焦点按在容器上。
 *
 * @param targets 按优先级排列。可以有 null（表示"这一档没有候选"），
 *                这样调用方不用写一堆 `?:` 拼链子。
 */
fun resolveFocus(targets: List<FocusTarget?>, data: FocusData): Hit? {
    var fallback: Hit? = null
    var sawCandidate = false
    for (t in targets) {
        if (t == null) continue
        sawCandidate = true
        if (!data.isVisible(t.slot)) continue
        if (data.count(t.slot) <= 0) continue
        // 记下"最次也能落在这儿"：这个区域的第一条
        if (fallback == null) fallback = Hit(t.slot, 0)
        val id = t.itemId ?: return Hit(t.slot, 0)
        val i = data.indexOf(t.slot, id)
        if (i >= 0) return Hit(t.slot, i)
        // 这一条不在了（被移除、被筛选掉、还没翻到那一页）：继续试下一档
    }
    if (fallback != null) return fallback
    // 一个候选都没有 = 压根没打算动焦点，别自作主张
    if (!sawCandidate) return null

    // 候选指向的区域整个都不可见（比如焦点目标还在已经藏起来的网格里）：
    // 退到当前页面上第一个有内容的区域
    for (slot in SLOT_FALLBACK_ORDER) {
        if (data.isVisible(slot) && data.count(slot) > 0) return Hit(slot, 0)
    }
    return null
}
