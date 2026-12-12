package com.remby.tv.ui.home

import android.app.Dialog
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
import com.remby.tv.R
import com.remby.tv.ui.common.dp
import com.remby.tv.ui.common.panelWindow

abstract class SettingsPanelDialog(
    context: Context,
    layoutRes: Int,
    listId: Int,
    startIndex: Int = 0,
) : Dialog(context) {

    private val rows = ArrayList<View>()
    private val cycles = HashMap<View, () -> Unit>()
    private var index = startIndex

    protected lateinit var list: LinearLayout
        private set

    val focusIndex: Int get() = index

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(LayoutInflater.from(context).inflate(layoutRes, null))
        val metrics = context.resources.displayMetrics
        panelWindow(heightDp = (metrics.heightPixels / metrics.density).toInt() - PANEL_MARGIN_DP * 2)
        list = findViewById(listId)!!
    }

    protected abstract fun refresh()

    protected fun section(titleRes: Int) {
        val tv = TextView(context).apply {
            text = context.getString(titleRes)
            setTextColor(context.resources.getColor(R.color.text_dim, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(context.dp(18), context.dp(6), context.dp(18), context.dp(2))
        }
        list.addView(tv)
    }

    protected fun cycleRow(titleRes: Int, onCycle: () -> Unit): TextView {
        val (row, value) = buildRow(titleRes)
        cycles[row] = onCycle
        row.setOnClickListener {
            onCycle()
            refresh()
        }
        return value
    }

    protected fun navRow(titleRes: Int, initial: String? = null, onClick: () -> Unit): TextView {
        val (row, value) = buildRow(titleRes)
        if (initial != null) value.text = initial
        row.setOnClickListener {
            index = rows.indexOf(row)
            dismiss()
            onClick()
        }
        return value
    }

    protected fun focusCurrentRow() {
        list.post {
            val target = rows.getOrNull(index) ?: rows.firstOrNull()
            target?.requestFocus()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        if (event.keyCode != KeyEvent.KEYCODE_DPAD_LEFT && event.keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) {
            return super.dispatchKeyEvent(event)
        }
        val cycle = cycles[currentFocus] ?: return super.dispatchKeyEvent(event)
        cycle()
        refresh()
        return true
    }

    private fun buildRow(titleRes: Int): Pair<LinearLayout, TextView> {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, context.dp(40),
            ).apply { bottomMargin = context.dp(2) }
            background = resources.getDrawable(R.drawable.filter_value_bg, null)
            isFocusable = true
            isClickable = true
            setPadding(context.dp(18), 0, context.dp(18), 0)
        }

        val name = TextView(context).apply {
            text = context.getString(titleRes)
            setTextColor(resources.getColorStateList(R.color.filter_value_text, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            isDuplicateParentStateEnabled = true
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val value = TextView(context).apply {
            setTextColor(resources.getColorStateList(R.color.filter_value_text, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            isDuplicateParentStateEnabled = true
            maxLines = 1
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = context.dp(16) }
        }

        row.addView(name)
        row.addView(value)
        list.addView(row)
        rows.add(row)

        row.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) index = rows.indexOf(row)
        }

        return row to value
    }

    private companion object {
        const val PANEL_MARGIN_DP = 25
    }
}
