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
import com.remby.tv.ui.common.Version
import com.remby.tv.ui.common.dp

class SettingsDialog(
    context: Context,
    startIndex: Int,
    private val onSkipOutro: () -> Unit,
    private val onSubtitles: () -> Unit,
    private val onAudioLang: () -> Unit,
    private val onTabs: () -> Unit,
    private val onLibraryDefaults: () -> Unit,
    private val onAdvanced: () -> Unit,
) : Dialog(context) {

    private lateinit var list: LinearLayout
    private lateinit var tvAutoplay: TextView
    private lateinit var tvSkip: TextView
    private lateinit var tvSubtitle: TextView
    private lateinit var tvAudio: TextView
    private lateinit var tvTabs: TextView
    private lateinit var tvLibrary: TextView

    private val cycles = HashMap<View, () -> Unit>()
    private val rows = ArrayList<View>()
    private var index = startIndex

    val focusIndex: Int get() = index

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(LayoutInflater.from(context).inflate(R.layout.dialog_settings, null))

        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(context.dp(600), ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }

        list = findViewById(R.id.listSettings)!!
        findViewById<TextView>(R.id.tvSettingsTitle).text =
            context.getString(R.string.home_settings_title, Version.label)

        section(R.string.settings_section_play)
        tvAutoplay = cycleRow(R.string.settings_autoplay) {
            App.session.autoPlayNext = !App.session.autoPlayNext
        }
        tvSkip = navRow(R.string.settings_skip, onSkipOutro)

        section(R.string.settings_section_subtitle)
        tvSubtitle = navRow(R.string.settings_subtitle, onSubtitles)
        tvAudio = navRow(R.string.settings_audio_lang, onAudioLang)

        section(R.string.settings_section_ui)
        tvTabs = navRow(R.string.settings_tabs, onTabs)
        tvLibrary = navRow(R.string.settings_library, onLibraryDefaults)

        section(R.string.settings_section_system)
        navRow(R.string.settings_advanced, onAdvanced)

        refresh()

        list.post {
            rows.getOrNull(index)?.requestFocus() ?: rows.firstOrNull()?.requestFocus()
        }
    }

    private fun refresh() {
        tvAutoplay.text = value(R.string.settings_value_cycle, App.autoPlayNextLabel)
        tvSkip.text = value(R.string.settings_value_nav, App.skipOutroLabel)
        tvSubtitle.text = value(
            R.string.settings_value_nav,
            context.getString(
                R.string.settings_value_subtitle,
                App.subtitleModeLabel,
                App.subtitleSize.label,
                App.subtitleColor.label,
            ),
        )
        tvAudio.text = value(R.string.settings_value_nav, App.audioLangLabel)

        val hidden = App.session.hiddenLibraryCount
        tvTabs.text = value(
            R.string.settings_value_nav,
            if (hidden > 0) {
                context.getString(R.string.settings_value_tabs_hidden, hidden)
            } else {
                context.getString(R.string.settings_value_tabs_all)
            },
        )

        val visible = App.repo.cachedLibraries().orEmpty()
            .count { !App.session.isLibraryHidden(it.id) }
        tvLibrary.text = value(
            R.string.settings_value_nav,
            context.getString(R.string.settings_value_libraries, visible),
        )
    }

    private fun value(res: Int, vararg args: Any): String =
        context.getString(res, *args)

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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(4))
        }
        list.addView(tv)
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

    private fun navRow(titleRes: Int, action: () -> Unit): TextView {
        val (row, value) = buildRow(titleRes)
        row.setOnClickListener {
            index = rows.indexOf(row)
            dismiss()
            action()
        }
        return value
    }

    private fun buildRow(titleRes: Int): Pair<LinearLayout, TextView> {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, context.dp(48),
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
}
