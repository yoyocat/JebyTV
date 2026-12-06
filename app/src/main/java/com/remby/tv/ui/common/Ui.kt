package com.remby.tv.ui.common

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import com.remby.tv.App
import com.remby.tv.settings.DisplayProfile

fun Context.dp(value: Int): Int =
    (value * resources.displayMetrics.density + 0.5f).toInt()

fun Context.displayProfile(): DisplayProfile = DisplayProfile.from(this, App.layoutPreset)

/** 低密度大屏上把卡片从 dp 基准值等比放大；AUTO/COMPACT 时 scale = 1，像素不变。 */
fun View.setCardSize(widthDp: Int, heightDp: Int, scale: Float) {
    layoutParams.width = context.dp((widthDp * scale).toInt())
    layoutParams.height = context.dp((heightDp * scale).toInt())
    layoutParams = layoutParams
}

fun View.setWidthDp(widthDp: Int, scale: Float) {
    layoutParams.width = context.dp((widthDp * scale).toInt())
    layoutParams = layoutParams
}

fun TextView.setScaledTextSize(baseSp: Float, scale: Float) {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * scale)
}

fun View.setHorizontalMarginDp(marginDp: Int, scale: Float) {
    val lp = layoutParams as? ViewGroup.MarginLayoutParams ?: return
    val v = context.dp((marginDp * scale).toInt())
    lp.leftMargin = v
    lp.rightMargin = v
    layoutParams = lp
}

fun View.show() {
    if (visibility != View.VISIBLE) visibility = View.VISIBLE
}

fun View.hide() {
    if (visibility != View.GONE) visibility = View.GONE
}

/**
 * 等这一帧布局跑完，再执行一次 [action]。
 *
 * 专门用来"布局好了再把焦点放上去"。不能用 `post`：`post` 只是把 Runnable
 * 排进消息队列，完全可能跑在 measure/layout 之前 —— 那时子 View 还没 attach，
 * `requestFocus()` 会**静默返回 false**，焦点看着就是"丢了"。
 * 也别用 `postDelayed(32)` 去猜，那是在赌帧率。
 *
 * OnPreDraw 的回调时机是"测量、布局都做完、马上要绘制"，这时子 View 一定在。
 */
fun View.doOnceAfterLayout(action: () -> Unit) {
    val observer = viewTreeObserver
    if (!observer.isAlive) {
        // 还没挂到窗口上（或已经 detach），没有下一帧可等，直接执行
        action()
        return
    }
    observer.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            val live = viewTreeObserver
            if (live.isAlive) live.removeOnPreDrawListener(this)
            action()
            return true
        }
    })
}

fun Context.toast(msg: String) {
    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}

/**
 * 遥控器焦点反馈：放大 + 描边（描边在 drawable 里）。
 * 90ms 足够快，不会有"卡一下"的感觉。
 */
fun View.tvFocusScale(scale: Float = 1.06f) {
    val profile = App.runtimeProfile
    val effectiveScale = profile.focusScale(scale)
    val duration = profile.focusDurationMs
    setOnFocusChangeListener { v, hasFocus ->
        v.animate().cancel()
        v.animate()
            .scaleX(if (hasFocus) effectiveScale else 1f)
            .scaleY(if (hasFocus) effectiveScale else 1f)
            .setDuration(duration)
            .start()
        v.setSelected(hasFocus)
    }
}

/** RecyclerView 的父层要允许子项放大后溢出显示 */
fun ViewGroup.allowOverflow() {
    clipChildren = false
    clipToPadding = false
}

// ------------------------------------------------------------ 软键盘

/**
 * 弹出系统输入法。
 *
 * ★ 电视上聚焦输入框**不会**自动弹键盘 —— 触摸屏是"手指点一下"触发的，
 *   遥控器没有"点"这个动作。必须显式要一次，否则用户就卡在一个空输入框前面，
 *   完全不知道下一步该干什么（第一次登录时尤其致命）。
 *
 * 延一点再弹：刚 requestFocus 的时候窗口可能还没拿到输入法焦点，直接调会被忽略。
 */
fun View.showIme(delayMs: Long = 120L) {
    postDelayed({ requestIme(3) }, delayMs)
}

/**
 * 真正去要键盘。两种失败要分开处理：
 *  - 还没挂到窗口上（onCreate 里刚 requestFocus）：等下一轮再来；
 *  - showSoftInput 返回 false，说明窗口还没拿到输入焦点：也再来一次。
 * 不重试的话，冷启动第一次登录经常"按了没反应"。
 */
private fun View.requestIme(retries: Int) {
    if (!isFocused) return
    if (!isAttachedToWindow) {
        if (retries > 0) postDelayed({ requestIme(retries - 1) }, 200L)
        return
    }
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        ?: return
    if (imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)) return
    if (retries <= 0) return
    postDelayed({ requestIme(retries - 1) }, 200L)
}

fun View.hideIme() {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    imm?.hideSoftInputFromWindow(windowToken, 0)
}

/** 输入框：拿到焦点就弹，按 OK 也弹；焦点走了就收起来，别挡着后面的列表 */
fun EditText.autoIme() {
    setOnFocusChangeListener { v, hasFocus ->
        if (hasFocus) v.showIme() else v.hideIme()
    }
    setOnClickListener { it.showIme(0L) }
}
