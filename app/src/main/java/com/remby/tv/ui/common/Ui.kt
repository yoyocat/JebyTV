package com.remby.tv.ui.common

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Toast

fun Context.dp(value: Int): Int =
    (value * resources.displayMetrics.density + 0.5f).toInt()

fun View.show() {
    if (visibility != View.VISIBLE) visibility = View.VISIBLE
}

fun View.hide() {
    if (visibility != View.GONE) visibility = View.GONE
}

fun Context.toast(msg: String) {
    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}

/**
 * 遥控器焦点反馈：放大 + 描边（描边在 drawable 里）。
 * 90ms 足够快，不会有"卡一下"的感觉。
 */
fun View.tvFocusScale(scale: Float = 1.06f) {
    setOnFocusChangeListener { v, hasFocus ->
        v.animate().cancel()
        v.animate()
            .scaleX(if (hasFocus) scale else 1f)
            .scaleY(if (hasFocus) scale else 1f)
            .setDuration(90L)
            .start()
        v.setSelected(hasFocus)
    }
}

/** RecyclerView 的父层要允许子项放大后溢出显示 */
fun ViewGroup.allowOverflow() {
    clipChildren = false
    clipToPadding = false
}
