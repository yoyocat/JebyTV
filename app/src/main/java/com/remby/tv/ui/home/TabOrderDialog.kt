package com.remby.tv.ui.home

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.remby.tv.R
import com.remby.tv.api.model.BaseItem
import com.remby.tv.data.TabOrder

class TabOrderDialog(
    context: Context,
    libraries: List<BaseItem>,
    order: List<String>,
    private val onApply: (List<String>) -> Unit,
) : Dialog(context) {

    private val ids = ArrayList<String>(libraries.size)

    private val names = HashMap<String, String>(libraries.size * 2)

    private var index = 0

    private var picked = false

    private lateinit var list: LinearLayout
    private lateinit var sv: ScrollView

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(LayoutInflater.from(context).inflate(R.layout.dialog_tab_order, null))

        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setGravity(Gravity.CENTER)
        }

        list = findViewById(R.id.listOrder)!!
        sv = findViewById(R.id.svOrder)!!

        libraries.forEach { names[it.id] = it.name }
        ids.addAll(TabOrder.apply(libraries.map { it.id }, order))

        render()
        setOnDismissListener { if (picked) onApply(ids.toList()) }
    }

    override fun onBackPressed() {
        picked = false
        dismiss()
    }

    private fun save() {
        picked = true
        dismiss()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    move(-1)
                    return true
                }

                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    move(1)
                    return true
                }

                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    save()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun move(delta: Int) {
        val from = focusedIndex()
        val to = from + delta
        if (from !in ids.indices || to !in ids.indices) return
        val id = ids.removeAt(from)
        ids.add(to, id)
        index = to
        render(focusId = id)
    }

    private fun focusedIndex(): Int =
        list.indexOfChild(currentFocus).takeIf { it >= 0 } ?: index

    private fun render(focusId: String? = null) {
        list.removeAllViews()
        if (ids.isEmpty()) {
            picked = false
            return
        }

        ids.forEachIndexed { i, id ->
            val tv = TextView(context, null, 0, R.style.FilterValue).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(48),
                ).apply { bottomMargin = dp(4) }
                text = "${i + 1}.  ${names[id].orEmpty()}"
                isClickable = false
                setOnFocusChangeListener { _, has -> if (has) index = i }
            }
            list.addView(tv)
        }

        val target = (focusId ?: ids.getOrNull(index)) ?: ids.first()
        index = ids.indexOf(target).coerceAtLeast(0)
        list.getChildAt(index)?.let { v ->
            v.post {
                v.requestFocus()
                sv.smoothScrollTo(0, (v.top - dp(60)).coerceAtLeast(0))
            }
        }
    }

    private fun dp(v: Int): Int =
        (v * context.resources.displayMetrics.density + 0.5f).toInt()
}
