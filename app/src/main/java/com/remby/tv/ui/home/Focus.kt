package com.remby.tv.ui.home

enum class Slot {
    CONTINUE,
    RECENT,
    GRID,

    SEARCH,
}

data class FocusTarget(val slot: Slot, val itemId: String? = null)

data class Hit(val slot: Slot, val index: Int)

interface FocusData {
    fun isVisible(slot: Slot): Boolean

    fun count(slot: Slot): Int

    fun indexOf(slot: Slot, id: String): Int
}

private val SLOT_FALLBACK_ORDER = listOf(Slot.CONTINUE, Slot.RECENT, Slot.GRID, Slot.SEARCH)

fun resolveFocus(targets: List<FocusTarget?>, data: FocusData): Hit? {
    var fallback: Hit? = null
    var sawCandidate = false
    for (t in targets) {
        if (t == null) continue
        sawCandidate = true
        if (!data.isVisible(t.slot)) continue
        if (data.count(t.slot) <= 0) continue
        if (fallback == null) fallback = Hit(t.slot, 0)
        val id = t.itemId ?: return Hit(t.slot, 0)
        val i = data.indexOf(t.slot, id)
        if (i >= 0) return Hit(t.slot, i)
    }
    if (fallback != null) return fallback
    if (!sawCandidate) return null

    for (slot in SLOT_FALLBACK_ORDER) {
        if (data.isVisible(slot) && data.count(slot) > 0) return Hit(slot, 0)
    }
    return null
}
