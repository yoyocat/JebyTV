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

/**
 * 筛选面板。
 *
 * 抄的是 remby（PC 端 TUI）的交互：**一屏之内分四区，← → 换区，↑ ↓ 选值**。
 * 原来那版是"总面板 → 子面板 → 又回总面板"的三层弹窗，改两个条件要开关三次窗口，
 * 焦点每换一次窗口就得重摆一回 —— 电视上又慢又容易乱。这版只有一个窗口。
 *
 * 维度名那一排不能聚焦（见 layout 注释），焦点永远只在下面的取值列表里，
 * 所以 ← → 的含义没有歧义：换维度。
 *
 * OK = 选中并关掉（跟排序面板一致，用户按完就知道"改完了"）；
 * 返回 = 什么都不改，直接关。
 */
class FilterDialog(
    context: Context,
    private val current: LibraryFilter,
    genres: List<String>,
    private val onApply: (LibraryFilter) -> Unit,
) : Dialog(context) {

    /** 一个维度：名字 + 每个取值对应的完整筛选条件 */
    private class Section(val name: String, val options: List<Pair<String, LibraryFilter>>)

    private val sections: List<Section> = buildSections(current, genres)
    private var sectionIdx = 0

    /** 点了哪一项。真正应用要等窗口关掉之后，见 setOnDismissListener */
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
            // 电视上 Dialog 默认不占满，靠左上一角看着很别扭，摆到正中间
            setGravity(Gravity.CENTER)
        }

        tvTitle = findViewById(R.id.tvFilterTitle)!!
        rowTabs = findViewById(R.id.rowFilterTabs)!!
        listValues = findViewById(R.id.listFilterValues)!!
        svValues = findViewById(R.id.svFilterValues)!!

        // 打开时停在"第一个还没用默认值"的维度上：用户按 ↑ 进筛选，多半是想改点东西，
        // 一进来就落在"观看状态：全部"上等于让他多按一下
        sectionIdx = sections.indexOfFirst { !isDefault(it) }.takeIf { it >= 0 } ?: 0
        render()

        // 应用条件必须等窗口真的没了再干。
        // 在点击回调里就重取数据的话，重取那边会把焦点摆回标签条，
        // 紧接着窗口销毁，系统又把焦点丢给第一个能聚焦的控件 —— 焦点就跑到"搜索"上了
        // （排序面板踩过一模一样的坑）。
        setOnDismissListener { picked?.let(onApply) }
    }

    private fun isDefault(s: Section): Boolean = s.options.firstOrNull()?.second == current

    // ------------------------------------------------------------ 渲染

    private fun render() {
        renderTabs()
        renderValues()
    }

    private fun renderTabs() {
        rowTabs.removeAllViews()
        sections.forEachIndexed { i, s ->
            // 外观全在 FilterTab 里，这里只管"是不是当前维度"
            val tv = TextView(context, null, 0, R.style.FilterTab).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ).apply { rightMargin = dp(8) }
                text = s.name
                isSelected = i == sectionIdx
            }
            rowTabs.addView(tv)
        }
    }

    private fun renderValues() {
        val s = sections[sectionIdx]
        val curLabel = currentValueLabel(s)
        tvTitle.text = "筛选 · " + s.name + "：" + curLabel

        listValues.removeAllViews()
        val rows = ArrayList<TextView>(s.options.size)
        s.options.forEachIndexed { i, (label, _) ->
            val active = label == curLabel
            // 字色交给 filter_value_text：聚焦时是黄底，字必须转黑，代码里写死颜色会看不见
            val tv = TextView(context, null, 0, R.style.FilterValue).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(48),
                ).apply { bottomMargin = dp(4) }
                text = if (active) "● $label" else "  $label"
                isActivated = active
                setOnClickListener {
                    picked = s.options[i].second
                    dismiss()
                }
            }
            rows.add(tv)
            listValues.addView(tv)
        }

        // 焦点落到"当前值"那一行，不是第一行 —— 一进来就能看见自己现在选的是什么，
        // 上下按两下就能改，不用先找一遍
        val focusIdx = s.options.indexOfFirst { it.first == curLabel }.coerceAtLeast(0)
        rows.getOrNull(focusIdx)?.let { v ->
            v.post {
                v.requestFocus()
                // 取值多的时候（类型 20 多个）焦点可能落在屏幕外，滚一下
                svValues.smoothScrollTo(0, (v.top - dp(80)).coerceAtLeast(0))
            }
        }
    }

    /** 这一维当前选的是哪一项（拿进来时的条件去反查文案） */
    private fun currentValueLabel(s: Section): String =
        s.options.firstOrNull { it.second == current }?.first ?: s.options.first().first

    // ------------------------------------------------------------ 按键

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 左右键永远归"换维度"，不交给焦点系统 —— 取值列表里按左右
        // 默认会把焦点丢到别的控件上，而这里根本没有别的控件可去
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
        render()
    }

    private fun dp(v: Int): Int =
        (v * context.resources.displayMetrics.density + 0.5f).toInt()

    // ------------------------------------------------------------ 选项表

    private companion object {

        val PLAYED = listOf("" to "全部", "IsUnplayed" to "没看过", "IsPlayed" to "看过的")

        val LANGS = listOf(
            "" to "全部",
            "chi" to "中文",
            "eng" to "英语",
            "jpn" to "日语",
            "kor" to "韩语",
        )

        /**
         * 维度顺序就是 ← → 的顺序。
         *
         * 类型排在第二：它是最常用的那一维，一进来按一下右键就到。
         * 年份没做成"一年一行"（那要按十几下），给了三档 ——
         * 面板不认 Years=2020-2025 这种区间写法（实测 500），
         * 只能靠 Min/MaxPremiereDate 表达，所以档位是固定的几段。
         */
        fun buildSections(f: LibraryFilter, genres: List<String>): List<Section> {
            val now = Calendar.getInstance().get(Calendar.YEAR)

            val played = Section(
                "观看",
                PLAYED.map { (v, label) -> label to f.copy(played = v) },
            )

            val genreOpts = ArrayList<Pair<String, LibraryFilter>>(genres.size + 1)
            genreOpts.add("全部" to f.copy(genre = ""))
            genres.forEach { g -> genreOpts.add(g to f.copy(genre = g)) }
            val genre = Section("类型", genreOpts)

            val yearOpts = listOf(
                "全部" to f.copy(year = 0, beforeYear = 0, recentMonths = 0),
                "最近 12 个月" to f.copy(year = 0, beforeYear = 0, recentMonths = 12),
                "$now 年" to f.copy(year = now, beforeYear = 0, recentMonths = 0),
                "${now - 1} 年" to f.copy(year = now - 1, beforeYear = 0, recentMonths = 0),
                "${now - 2} 年" to f.copy(year = now - 2, beforeYear = 0, recentMonths = 0),
                "${now - 5} 年以后" to f.copy(year = now - 5, beforeYear = 0, recentMonths = 0),
                "${now - 10} 年以前" to f.copy(year = 0, beforeYear = now - 10, recentMonths = 0),
            )
            val year = Section("年份", yearOpts)

            val lang = Section(
                "语言",
                LANGS.map { (v, label) -> label to f.copy(language = v) },
            )

            return listOf(played, genre, year, lang)
        }
    }
}
