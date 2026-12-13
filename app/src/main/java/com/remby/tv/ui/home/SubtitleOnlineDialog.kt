package com.remby.tv.ui.home

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.subs.SubtitleFetcher
import com.remby.tv.ui.common.TextInputDialog
import com.remby.tv.ui.common.dp

class SubtitleOnlineDialog(context: Context) : Dialog(context) {

    private lateinit var tvSubdl: TextView
    private lateinit var tvAssrt: TextView
    private lateinit var tvClear: TextView
    private lateinit var tvSync: TextView
    private lateinit var list: LinearLayout

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = resources.getDrawable(R.drawable.menu_panel_bg, null)
            setPadding(context.dp(20), context.dp(14), context.dp(20), context.dp(12))
        }

        root.addView(TextView(context).apply {
            text = context.getString(R.string.sub_settings_sources)
            setTextColor(resources.getColor(R.color.text_primary, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dp(10), 0, 0)
        }
        root.addView(list)

        root.addView(TextView(context).apply {
            text = context.getString(R.string.sub_sources_hint)
            setTextColor(resources.getColor(R.color.text_dim, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, context.dp(8), 0, 0)
        })

        tvSync = addRow(R.string.sub_settings_sync) {
            App.session.subtitleSync = !App.session.subtitleSync
        }
        tvSubdl = addRow(R.string.sub_settings_subdl) { editSubdl() }
        tvAssrt = addRow(R.string.sub_settings_assrt) { editAssrt() }
        tvClear = addRow(R.string.sub_settings_clear) { clearCache() }

        setContentView(
            root,
            ViewGroup.LayoutParams(context.dp(480), ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
        }

        refresh()
        list.getChildAt(0).post { list.getChildAt(0).requestFocus() }
    }

    private fun refresh() {
        tvSubdl.text = if (App.session.subdlKey.isBlank()) {
            getContext().getString(R.string.sub_settings_unset)
        } else {
            getContext().getString(R.string.sub_settings_set)
        }
        tvAssrt.text = if (App.session.assrtToken.isBlank()) {
            getContext().getString(R.string.sub_settings_unset)
        } else {
            getContext().getString(R.string.sub_settings_set)
        }
        val mb = SubtitleFetcher.sizeBytes() / 1048576.0
        tvClear.text = "%.1f MB".format(mb)
        tvSync.text = if (App.session.subtitleSync) {
            getContext().getString(R.string.common_on)
        } else {
            getContext().getString(R.string.common_off)
        }
    }

    private fun editSubdl() {
        TextInputDialog(
            context = context,
            heading = context.getString(R.string.sub_settings_subdl),
            initial = App.session.subdlKey,
            note = context.getString(R.string.sub_settings_subdl_hint),
        ) { value ->
            App.session.subdlKey = value
            refresh()
        }.show()
    }

    private fun editAssrt() {
        TextInputDialog(
            context = context,
            heading = context.getString(R.string.sub_settings_assrt),
            initial = App.session.assrtToken,
            note = context.getString(R.string.sub_settings_assrt_hint),
        ) { value ->
            App.session.assrtToken = value
            refresh()
        }.show()
    }

    private fun clearCache() {
        SubtitleFetcher.clear()
        refresh()
    }

    private fun addRow(titleRes: Int, onClick: () -> Unit): TextView {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                context.dp(40),
            ).apply { bottomMargin = context.dp(2) }
            background = resources.getDrawable(R.drawable.filter_value_bg, null)
            isFocusable = true
            isClickable = true
            setPadding(context.dp(18), 0, context.dp(18), 0)
        }

        row.addView(TextView(context).apply {
            text = context.getString(titleRes)
            setTextColor(resources.getColorStateList(R.color.filter_value_text, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            isDuplicateParentStateEnabled = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })

        val value = TextView(context).apply {
            setTextColor(resources.getColorStateList(R.color.filter_value_text, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            isDuplicateParentStateEnabled = true
            maxLines = 1
        }
        row.addView(value)

        row.setOnClickListener { onClick() }
        list.addView(row)
        return value
    }
}
