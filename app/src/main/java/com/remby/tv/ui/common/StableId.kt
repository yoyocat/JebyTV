package com.remby.tv.ui.common

fun stableIdOf(id: String?): Long {
    if (id.isNullOrEmpty()) return 0L
    var h = 0L
    for (c in id) {
        h = (h * 1099511628211L) xor c.code.toLong()
    }
    return h and Long.MAX_VALUE
}
