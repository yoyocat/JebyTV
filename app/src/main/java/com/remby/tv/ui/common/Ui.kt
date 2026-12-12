package com.remby.tv.ui.common

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.Gravity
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

fun View.doOnceAfterLayout(action: () -> Unit) {
    val observer = viewTreeObserver
    if (!observer.isAlive) {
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

fun Dialog.panelWindow(widthDp: Int = 480, heightDp: Int? = null) {
    window?.apply {
        val height = heightDp?.let { context.dp(it) } ?: ViewGroup.LayoutParams.WRAP_CONTENT
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setLayout(context.dp(widthDp), height)
        setGravity(Gravity.CENTER)
    }
}

fun View.tvFocusScale(scale: Float = 1.06f, onFocus: (Boolean) -> Unit = {}) {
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
        onFocus(hasFocus)
    }
}

fun ViewGroup.allowOverflow() {
    clipChildren = false
    clipToPadding = false
}

fun View.showIme(delayMs: Long = 120L) {
    postDelayed({ requestIme(3) }, delayMs)
}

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

fun EditText.autoIme() {
    setOnFocusChangeListener { v, hasFocus ->
        if (hasFocus) v.showIme() else v.hideIme()
    }
    setOnClickListener { it.showIme(0L) }
}
