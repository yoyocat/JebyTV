package com.remby.tv.ui.home

import android.content.Context
import android.widget.TextView
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.ui.common.Version

class SettingsDialog(
    context: Context,
    startIndex: Int,
    private val onSkipOutro: () -> Unit,
    private val onSubtitles: () -> Unit,
    private val onAudioLang: () -> Unit,
    private val onTabs: () -> Unit,
    private val onLibraryDefaults: () -> Unit,
    private val onAdvanced: () -> Unit,
) : SettingsPanelDialog(context, R.layout.dialog_settings, R.id.listSettings, startIndex) {

    private lateinit var tvAutoplay: TextView
    private lateinit var tvSkip: TextView
    private lateinit var tvSubtitle: TextView
    private lateinit var tvAudio: TextView
    private lateinit var tvTabs: TextView
    private lateinit var tvLibrary: TextView

    init {
        findViewById<TextView>(R.id.tvSettingsTitle).text =
            context.getString(R.string.home_settings_title, Version.label)

        section(R.string.settings_section_play)
        tvAutoplay = cycleRow(R.string.settings_autoplay) {
            App.session.autoPlayNext = !App.session.autoPlayNext
        }
        tvSkip = navRow(R.string.settings_skip, onClick = onSkipOutro)

        section(R.string.settings_section_subtitle)
        tvSubtitle = navRow(R.string.settings_subtitle, onClick = onSubtitles)
        tvAudio = navRow(R.string.settings_audio_lang, onClick = onAudioLang)

        section(R.string.settings_section_ui)
        tvTabs = navRow(R.string.settings_tabs, onClick = onTabs)
        tvLibrary = navRow(R.string.settings_library, onClick = onLibraryDefaults)

        section(R.string.settings_section_system)
        navRow(R.string.settings_advanced, onClick = onAdvanced)

        refresh()
        focusCurrentRow()
    }

    override fun refresh() {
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
}
