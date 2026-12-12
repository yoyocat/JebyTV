package com.remby.tv.ui.home

import android.content.Context
import android.widget.TextView
import com.remby.tv.App
import com.remby.tv.R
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
) : SettingsPanelDialog(context, R.layout.dialog_advanced_settings, R.id.listAdvanced) {

    private lateinit var vShowAll: TextView
    private lateinit var vSource: TextView
    private lateinit var vDensity: TextView
    private lateinit var vPoster: TextView
    private lateinit var vDevice: TextView

    init {
        section(R.string.adv_section_play)
        vShowAll = cycleRow(R.string.adv_row_show_all) {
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
        focusCurrentRow()
    }

    override fun refresh() {
        vShowAll.text = context.getString(
            if (App.session.showAll) R.string.adv_value_on else R.string.adv_value_off,
        )
        vSource.text = App.sourcePreset.label
        vDensity.text = App.layoutPreset.label
        vPoster.text = App.posterPreset.label
        vDevice.text = App.session.deviceId
    }
}
