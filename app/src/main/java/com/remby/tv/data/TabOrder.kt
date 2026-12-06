package com.remby.tv.data

object TabOrder {

    fun apply(ids: List<String>, order: List<String>): List<String> {
        if (order.isEmpty()) return ids
        val rank = HashMap<String, Int>(order.size * 2)
        order.forEachIndexed { i, id -> rank[id] = i }
        return ids.sortedBy { rank[it] ?: Int.MAX_VALUE }
    }
}
