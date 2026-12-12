package com.remby.tv.ui.home

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
import com.remby.tv.R
import com.remby.tv.ui.common.dp

class RuntimeInfoDialog(
    context: Context,
    sections: List<Section>,
    onExport: () -> Unit,
) : Dialog(context) {

    data class Section(val title: String, val rows: List<Pair<String, String>>)

    private lateinit var list: LinearLayout

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(LayoutInflater.from(context).inflate(R.layout.dialog_runtime_info, null))

        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(context.dp(600), ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }

        list = findViewById(R.id.listRuntime)!!

        for (section in sections) {
            header(section.title)
            for ((label, value) in section.rows) row(label, value)
        }

        findViewById<View>(R.id.btnExport).setOnClickListener { onExport() }
        findViewById<View>(R.id.btnClose).setOnClickListener { dismiss() }

        list.post {
            for (i in 0 until list.childCount) {
                if (list.getChildAt(i).requestFocus()) return@post
            }
        }
    }

    private fun header(title: String) {
        val tv = TextView(context).apply {
            text = title
            setTextColor(context.resources.getColor(R.color.text_dim, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(context.dp(14), context.dp(10), context.dp(14), context.dp(4))
        }
        list.addView(tv)
    }

    private fun row(label: String, value: String) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = context.dp(2) }
            background = resources.getDrawable(R.drawable.info_row_bg, null)
            isFocusable = true
            setPadding(context.dp(14), context.dp(8), context.dp(14), context.dp(8))
        }

        val name = TextView(context).apply {
            text = label
            setTextColor(context.resources.getColor(R.color.text_secondary, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val detail = TextView(context).apply {
            text = value
            setTextColor(context.resources.getColor(R.color.text_primary, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            gravity = Gravity.END
            maxLines = 3
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = context.dp(16) }
        }

        row.addView(name)
        row.addView(detail)
        list.addView(row)
    }

}
