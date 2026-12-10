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
import com.remby.tv.data.LibraryFilter
import java.util.Calendar

class FilterDialog(
    context: Context,
    private val current: LibraryFilter,
    private val genres: List<String>,
    private val onApply: (LibraryFilter) -> Unit,
) : Dialog(context) {

    private class Section(val name: String, val multi: Boolean, val options: List<Option>)

    private class Option(val label: String, val checked: Boolean, val next: LibraryFilter)

    private var draft: LibraryFilter = current

    private var sections: List<Section> = buildSections(draft, genres)
    private var sectionIdx = 0

    private var valueIdx = 0

    private var picked: LibraryFilter? = null

    private lateinit var tvTitle: TextView
    private lateinit var rowTabs: LinearLayout
    private lateinit var listValues: LinearLayout
    private lateinit var svValues: ScrollView

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(LayoutInflater.from(context).inflate(R.layout.dialog_filter, null))

        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setGravity(Gravity.CENTER)
        }

        tvTitle = findViewById(R.id.tvFilterTitle)!!
        rowTabs = findViewById(R.id.rowFilterTabs)!!
        listValues = findViewById(R.id.listFilterValues)!!
        svValues = findViewById(R.id.svFilterValues)!!

        sectionIdx = sections.indexOfFirst { !isDefault(it) }.takeIf { it >= 0 } ?: 0
        valueIdx = currentValueIndex(sections[sectionIdx])
        render()

        setOnDismissListener { picked?.let(onApply) }
    }

    private fun isDefault(s: Section): Boolean = s.options.firstOrNull()?.checked == true

    override fun onBackPressed() {
        picked = draft
        dismiss()
    }

    private fun render(keepFocus: Boolean = false) {
        renderTabs()
        renderValues(keepFocus)
    }

    private fun renderTabs() {
        rowTabs.removeAllViews()
        sections.forEachIndexed { i, s ->
            val tv = TextView(context, null, 0, R.style.FilterTab).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ).apply { rightMargin = dp(8) }
                text = if (s.multi) s.name + context.getString(R.string.filter_multi) else s.name
                isSelected = i == sectionIdx
            }
            rowTabs.addView(tv)
        }
    }

    private fun renderValues(keepFocus: Boolean) {
        val s = sections[sectionIdx]
        tvTitle.text = context.getString(R.string.filter_title_value, s.name, valueSummary(s))

        listValues.removeAllViews()
        val rows = ArrayList<TextView>(s.options.size)
        s.options.forEachIndexed { i, opt ->
            val tv = TextView(context, null, 0, R.style.FilterValue).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(48),
                ).apply { bottomMargin = dp(4) }
                text = if (s.multi) {
                    (if (opt.checked) "● " else "○ ") + opt.label
                } else {
                    (if (opt.checked) "● " else "  ") + opt.label
                }
                isActivated = opt.checked
                setOnClickListener {
                    draft = opt.next
                    sections = buildSections(draft, genres)
                    valueIdx = i
                    render(keepFocus = true)
                }
            }
            rows.add(tv)
            listValues.addView(tv)
        }

        val focusIdx = if (keepFocus) valueIdx else currentValueIndex(s)
        rows.getOrNull(focusIdx.coerceIn(0, rows.lastIndex.coerceAtLeast(0)))?.let { v ->
            v.post {
                v.requestFocus()
                svValues.smoothScrollTo(0, (v.top - dp(80)).coerceAtLeast(0))
            }
        }
    }

    private fun valueSummary(s: Section): String {
        val checked = s.options.filter { it.checked }
        return when {
            checked.isEmpty() -> context.getString(R.string.common_all)
            checked.size <= 3 -> checked.joinToString(" + ") { it.label }
            else -> checked.take(2).joinToString(" + ") { it.label } +
                context.getString(R.string.filter_checked, checked.size)
        }
    }

    private fun currentValueIndex(s: Section): Int {
        val i = s.options.indexOfFirst { it.checked }
        return if (i >= 0) i else 0
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    switchSection(-1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    switchSection(1)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun switchSection(delta: Int) {
        val next = (sectionIdx + delta).mod(sections.size)
        if (next == sectionIdx) return
        sectionIdx = next
        valueIdx = currentValueIndex(sections[sectionIdx])
        render()
    }

    private fun dp(v: Int): Int =
        (v * context.resources.displayMetrics.density + 0.5f).toInt()

    private fun buildSections(f: LibraryFilter, genres: List<String>): List<Section> {
        val now = Calendar.getInstance().get(Calendar.YEAR)

        val playedOpts = listOf(
            "" to context.getString(R.string.common_all),
            "IsUnplayed" to context.getString(R.string.home_filter_unwatched),
            "IsPlayed" to context.getString(R.string.home_filter_watched),
        )

        val played = Section(
            context.getString(R.string.filter_watch_section), multi = false,
            playedOpts.map { (v, label) -> Option(label, f.played == v, f.copy(played = v)) },
        )

        val genreOpts = ArrayList<Option>(genres.size + 1)
        genreOpts.add(Option(context.getString(R.string.common_all), f.genres.isEmpty(), f.copy(genres = emptySet())))
        genres.forEach { g ->
            val has = g in f.genres
            genreOpts.add(
                Option(g, has, f.copy(genres = if (has) f.genres - g else f.genres + g)),
            )
        }
        val genre = Section(context.getString(R.string.filter_genre), multi = true, genreOpts)

        val yearOpts = ArrayList<Option>(YEARS_BACK + 3)
        yearOpts.add(
            Option(
                context.getString(R.string.common_all),
                f.year == 0 && f.beforeYear == 0 && f.recentMonths == 0,
                f.copy(year = 0, beforeYear = 0, recentMonths = 0),
            ),
        )
        yearOpts.add(
            Option(
                context.getString(R.string.filter_recent_12),
                f.recentMonths == 12,
                f.copy(year = 0, beforeYear = 0, recentMonths = 12),
            ),
        )
        for (y in now downTo now - YEARS_BACK + 1) {
            yearOpts.add(
                Option(
                    context.getString(R.string.home_filter_year, y),
                    f.year == y && f.recentMonths == 0,
                    f.copy(year = y, beforeYear = 0, recentMonths = 0),
                ),
            )
        }
        val olderThan = now - YEARS_BACK + 1
        yearOpts.add(
            Option(
                context.getString(R.string.home_filter_before_year, olderThan),
                f.beforeYear == olderThan,
                f.copy(year = 0, beforeYear = olderThan, recentMonths = 0),
            ),
        )
        val year = Section(context.getString(R.string.home_year), multi = false, yearOpts)

        val langs = listOf(
            "" to context.getString(R.string.common_all),
            "chi" to context.getString(R.string.lang_zh),
            "eng" to context.getString(R.string.lang_en),
            "jpn" to context.getString(R.string.lang_ja),
            "kor" to context.getString(R.string.lang_ko),
        )
        val langOpts = ArrayList<Option>(langs.size)
        langs.forEach { (v, label) ->
            if (v.isEmpty()) {
                langOpts.add(Option(label, f.languages.isEmpty(), f.copy(languages = emptySet())))
            } else {
                val has = v in f.languages
                langOpts.add(
                    Option(label, has, f.copy(languages = if (has) f.languages - v else f.languages + v)),
                )
            }
        }
        val lang = Section(context.getString(R.string.filter_language), multi = true, langOpts)

        return listOf(played, genre, year, lang)
    }

    private companion object {
        private const val YEARS_BACK = 20
    }
}
