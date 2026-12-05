package com.remby.tv.data

/**
 * 顶部标签的顺序。
 *
 * 用户排过就按用户排的来；没排过（或者后来才加进来的库）保持服务端顺序排在后面。
 * 这条规则单独拎出来是为了能写单测 —— 它决定了"新加一个库之后，用户排好的
 * 顺序会不会乱"这种不常发生、但一发生就很难解释的问题。
 */
object TabOrder {

    /**
     * @param ids   当前所有要显示的库 id（服务端顺序）
     * @param order 用户排过的顺序（可能含已隐藏/已删除的 id）
     */
    fun apply(ids: List<String>, order: List<String>): List<String> {
        if (order.isEmpty()) return ids
        val rank = HashMap<String, Int>(order.size * 2)
        order.forEachIndexed { i, id -> rank[id] = i }
        // sortedBy 是稳定排序：没上榜的 id 名次相同，彼此保持传入时的顺序
        return ids.sortedBy { rank[it] ?: Int.MAX_VALUE }
    }
}
