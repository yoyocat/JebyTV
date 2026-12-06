package com.remby.tv.ui.home

import com.remby.tv.api.model.BaseItem
import kotlinx.coroutines.Job

internal class PageState {
    val items = ArrayList<BaseItem>()

    val ids = HashSet<String>()
    var next = 0
    var total = 0
    var done = false
    var loading = false

    var job: Job? = null

    var token: Any? = null

    var scrollFirst = NO_POSITION
    var scrollOffset = 0

    var openedId: String? = null

    companion object {
        const val NO_POSITION = -1
    }
}

internal object PageStore {

    private const val MAX_PAGES = 14

    private val pages = object : LinkedHashMap<String, PageState>(16, 0.75f, true) {}

    fun get(key: String): PageState? = pages[key]

    fun pageFor(key: String, keepKey: String?): PageState {
        pages[key]?.let { return it }
        val st = PageState()
        pages[key] = st
        trim(keepKey)
        return st
    }

    fun dropWhere(predicate: (String) -> Boolean) {
        for (k in pages.keys.toList()) {
            if (predicate(k)) pages.remove(k)?.job?.cancel()
        }
    }

    fun clear() {
        pages.values.forEach { it.job?.cancel() }
        pages.clear()
    }

    fun resetTransient() {
        for (st in pages.values) {
            st.job = null
            st.loading = false
            st.token = null
        }
    }

    private fun trim(keepKey: String?) {
        if (pages.size <= MAX_PAGES) return
        for (k in pages.keys.toList()) {
            if (pages.size <= MAX_PAGES) return
            if (k == keepKey || !k.startsWith("drill:")) continue
            pages.remove(k)?.job?.cancel()
        }
        for (k in pages.keys.toList()) {
            if (pages.size <= MAX_PAGES) return
            if (k == keepKey) continue
            pages.remove(k)?.job?.cancel()
        }
    }
}
