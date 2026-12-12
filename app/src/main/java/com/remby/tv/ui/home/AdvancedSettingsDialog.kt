package com.remby.tv.ui.home

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.ui.common.dp
import com.remby.tv.settings.LayoutPreset
import com.remby.tv.settings.PosterPreset
import com.remby.tv.settings.SourcePreset

class AdvancedSettingsDialog(
    context: Context,
    private val onDeviceId: () -> Unit,
    private val onRuntime: () -> Unit,
    private val onPlaybackLog: () -> Unit,
    private val onRecreate: () -> Unit,
    private val onSourceChanged: () -> Unit,
    private val onShowAllChanged: () -> Unit,
) : Dialog(context) {

    private lateinit var list: LinearLayout
    private lateinit var vShowAll: TextView
    private lateinit var vSource: TextView
    private lateinit var vDensity: TextView
    private lateinit var vPoster: TextView
    private lateinit var vDevice: TextView

    private val cycles = HashMap<View, () -> Unit>()

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(LayoutInflater.from(context).inflate(R.layout.dialog_advanced_settings, null))

        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(context.dp(660), ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }

        list = findViewById(R.id.listAdvanced)!!

        section(R.string.adv_section_play)
        vShowAll = toggleRow(R.string.adv_row_show_all) {
            App.session.showAll = !App.session.showAll
            onShowAllChanged()
        }
        vSource = cycleRow(R.string.adv_row_source) {
            App.session.sourcePreset = SourcePreset.next(App.sourcePreset).name
            onSourceChanged()
        }

        section(R.string.adv_section_ui)
        vDensity = cycleRow(R.string.adv_row_density) {
            App.session.layoutPreset = LayoutPreset.next(App.layoutPreset).name
            dismiss()
            onRecreate()
        }
        vPoster = cycleRow(R.string.adv_row_poster) {
            App.session.posterPreset = PosterPreset.next(App.posterPreset).name
            dismiss()
            onRecreate()
        }

        section(R.string.adv_section_device)
        vDevice = navRow(R.string.adv_row_device_id, App.session.deviceId, onDeviceId)
        navRow(R.string.adv_row_runtime, context.getString(R.string.adv_value_view), onRuntime)
        navRow(R.string.adv_row_log, context.getString(R.string.adv_value_view), onPlaybackLog)

        refresh()

        list.post {
            for (i in 0 until list.childCount) {
                if (list.getChildAt(i).requestFocus()) return@post
            }
        }
    }

    private fun refresh() {
        vShowAll.text = context.getString(
            if (App.session.showAll) R.string.adv_value_on else R.string.adv_value_off,
        )
        vSource.text = App.sourcePreset.label
        vDensity.text = App.layoutPreset.label
        vPoster.text = App.posterPreset.label
        vDevice.text = App.session.deviceId
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val cycle = cycles[currentFocus] ?: return super.dispatchKeyEvent(event)
                    cycle()
                    refresh()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun section(titleRes: Int) {
        val tv = TextView(context).apply {
            text = context.getString(titleRes)
            setTextColor(context.resources.getColor(R.color.text_dim, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(4))
        }
        list.addView(tv)
    }

    private fun toggleRow(titleRes: Int, onToggle: () -> Unit): TextView {
        val (row, value) = buildRow(titleRes)
        row.setOnClickListener {
            onToggle()
            refresh()
        }
        return value
    }

    private fun cycleRow(titleRes: Int, onCycle: () -> Unit): TextView {
        val (row, value) = buildRow(titleRes)
        cycles[row] = onCycle
        row.setOnClickListener {
            onCycle()
            refresh()
        }
        return value
    }

    private fun navRow(titleRes: Int, initial: String, onClick: () -> Unit): TextView {
        val (row, value) = buildRow(titleRes)
        value.text = initial
        row.setOnClickListener { onClick() }
        return value
    }

    private fun buildRow(titleRes: Int): Pair<LinearLayout, TextView> {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, context.dp(44),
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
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
        return row to value
    }

}
