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
import com.remby.tv.ui.common.dp
import com.remby.tv.api.model.BaseItem
import com.remby.tv.data.TabOrder
import com.remby.tv.ui.common.tvFocusScale

class TabSettingsDialog(
    context: Context,
    libraries: List<BaseItem>,
    order: List<String>,
    hidden: (String) -> Boolean,
    private val onApply: (List<String>, Set<String>) -> Unit,
) : Dialog(context) {

    private val ids = ArrayList<String>(libraries.size)

    private val names = HashMap<String, String>(libraries.size * 2)

    private val shown = HashMap<String, Boolean>(libraries.size * 2)

    private var index = 0

    private var saved = false

    private lateinit var list: LinearLayout
    private lateinit var sv: ScrollView
    private lateinit var btnSave: TextView

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(LayoutInflater.from(context).inflate(R.layout.dialog_tab_settings, null))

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
        btnSave = findViewById(R.id.btnSaveTabs)!!
        btnSave.tvFocusScale(1.02f)
        btnSave.setOnClickListener { save() }

        libraries.forEach {
            names[it.id] = it.name
            shown[it.id] = !hidden(it.id)
        }
        ids.addAll(TabOrder.apply(libraries.map { it.id }, order))

        render()
        setOnDismissListener {
            if (saved) {
                onApply(ids.toList(), ids.filter { shown[it] == true }.toSet())
            }
        }
    }

    private fun save() {
        saved = true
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

                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (currentFocus !== btnSave) return super.dispatchKeyEvent(event)
                    list.getChildAt(ids.lastIndex)?.requestFocus()
                    return true
                }

                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (currentFocus === btnSave) return true
                    if (list.indexOfChild(currentFocus) != ids.lastIndex) return super.dispatchKeyEvent(event)
                    btnSave.requestFocus()
                    return true
                }

                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (currentFocus === btnSave) save() else toggle()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun move(delta: Int) {
        if (currentFocus === btnSave) return
        val from = focusedIndex()
        val to = from + delta
        if (from !in ids.indices || to !in ids.indices) return
        val id = ids.removeAt(from)
        ids.add(to, id)
        index = to
        render(focusId = id)
    }

    private fun toggle() {
        val id = ids.getOrNull(focusedIndex()) ?: return
        shown[id] = shown[id] != true
        render(focusId = id)
    }

    private fun focusedIndex(): Int {
        val child = list.indexOfChild(currentFocus)
        return if (child in ids.indices) child else index
    }

    private fun render(focusId: String? = null) {
        list.removeAllViews()
        if (ids.isEmpty()) {
            saved = false
            return
        }

        ids.forEachIndexed { i, id ->
            val mark = if (shown[id] == true) "" else context.getString(R.string.tab_settings_hidden_mark)
            val tv = row("${i + 1}.  ${names[id].orEmpty()}$mark")
            tv.setOnFocusChangeListener { _, has -> if (has) index = i }
            list.addView(tv)
        }

        val target = (focusId ?: ids.getOrNull(index)) ?: ids.first()
        index = ids.indexOf(target).coerceAtLeast(0)
        list.getChildAt(index)?.let { v ->
            v.post {
                v.requestFocus()
                sv.smoothScrollTo(0, (v.top - context.dp(60)).coerceAtLeast(0))
            }
        }
    }

    private fun row(label: String): TextView =
        TextView(context, null, 0, R.style.FilterValue).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, context.dp(48),
            ).apply { bottomMargin = context.dp(4) }
            text = label
        }

}
