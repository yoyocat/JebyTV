package com.remby.tv.ui.home

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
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
import com.remby.tv.settings.SubtitleColor
import com.remby.tv.settings.SubtitleFont
import com.remby.tv.settings.SubtitleSize

class SubtitleSettingsDialog(
    context: Context,
    private val onPickLanguage: () -> Unit,
) : Dialog(context) {

    private lateinit var preview: TextView
    private lateinit var list: LinearLayout
    private lateinit var tvMode: TextView
    private lateinit var tvSize: TextView
    private lateinit var tvFont: TextView
    private lateinit var tvColor: TextView
    private lateinit var tvLang: TextView
    private lateinit var tvOnline: TextView

    private val cycles = HashMap<View, () -> Unit>()

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(LayoutInflater.from(context).inflate(R.layout.dialog_subtitle_settings, null))

        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setGravity(Gravity.CENTER)
        }

        preview = findViewById(R.id.tvPreview)!!
        list = findViewById(R.id.listSubtitle)!!
        tvMode = addRow(R.string.sub_settings_mode, cyclesSubtitleMode())
        tvSize = addRow(R.string.sub_settings_size, cyclesSize())
        tvFont = addRow(R.string.sub_settings_font, cyclesFont())
        tvColor = addRow(R.string.sub_settings_color, cyclesColor())
        tvLang = addRow(R.string.sub_settings_lang, null) { onPickLanguage() }
        tvOnline = addRow(R.string.sub_settings_online, cyclesOnline())
        addRow(R.string.sub_settings_sources, null) { SubtitleOnlineDialog(context).show() }

        refresh()

        list.getChildAt(0).post { list.getChildAt(0).requestFocus() }
    }

    fun refresh() {
        tvMode.text = App.subtitleModeLabel
        tvSize.text = App.subtitleSize.label
        tvFont.text = App.subtitleFont.label
        tvColor.text = App.subtitleColor.label
        tvLang.text = App.subtitleLangLabel
        tvOnline.text = if (App.session.subtitleOnline) {
            context.getString(R.string.common_on)
        } else {
            context.getString(R.string.common_off)
        }

        preview.apply {
            typeface = App.subtitleFont.typeface ?: Typeface.DEFAULT
            setTextColor(App.subtitleColor.color)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, App.subtitleSize.fraction * 450f)
        }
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

    private fun addRow(
        titleRes: Int,
        cycle: (() -> Unit)?,
        onClick: (() -> Unit)? = null,
    ): TextView {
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
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val value = TextView(context).apply {
            setTextColor(resources.getColorStateList(R.color.filter_value_text, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            isDuplicateParentStateEnabled = true
            maxLines = 1
        }

        row.addView(name)
        row.addView(value)

        if (cycle != null) {
            cycles[row] = cycle
        }
        if (cycle != null || onClick != null) {
            row.setOnClickListener {
                cycle?.invoke()
                onClick?.invoke()
                refresh()
            }
        }

        list.addView(row)
        return value
    }

    private fun cyclesSubtitleMode(): () -> Unit = {
        App.session.subtitleMode = (App.session.subtitleMode + 1) % MODE_COUNT
    }

    private fun cyclesSize(): () -> Unit = {
        App.session.subtitleSize = nextOf(SubtitleSize.entries, App.subtitleSize).name
    }

    private fun cyclesFont(): () -> Unit = {
        App.session.subtitleFont = nextOf(SubtitleFont.entries, App.subtitleFont).name
    }

    private fun cyclesColor(): () -> Unit = {
        App.session.subtitleColor = nextOf(SubtitleColor.entries, App.subtitleColor).name
    }

    private fun cyclesOnline(): () -> Unit = {
        App.session.subtitleOnline = !App.session.subtitleOnline
    }

    private fun <T : Enum<T>> nextOf(values: List<T>, current: T): T =
        values[(current.ordinal + 1) % values.size]

    private companion object {
        const val MODE_COUNT = 3
    }

}
