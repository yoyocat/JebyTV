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
 * ## 为什么改成"点一下不关窗"
 *
 * 以前点一个值就直接应用并关窗，所以每个维度只能选一个 —— 想同时看"动作"和"喜剧"
 * 就得来回开两次窗口，第二次还会把第一次的选择覆盖掉。
 *
 * 现在 OK 只是改草稿（[draft]），窗口留着，可以接着改别的维度；
 * **按返回才应用并关闭**。草稿一进来就等于当前条件，所以没改动时按返回什么都不会变，
 * 不会出现"我只是打开看一眼，结果筛选变了"。
 */
class FilterDialog(
    context: Context,
    private val current: LibraryFilter,
    private val genres: List<String>,
    private val onApply: (LibraryFilter) -> Unit,
) : Dialog(context) {

    /** 一个维度。multi=true 时取值之间是"或"，可以同时选好几个 */
    private class Section(val name: String, val multi: Boolean, val options: List<Option>)

    /** 一个取值：[next] 是"选中它之后的条件"，[checked] 是当前选没选 */
    private class Option(val label: String, val checked: Boolean, val next: LibraryFilter)

    /** 编辑中的条件。点取值只改它，按返回才真正应用 */
    private var draft: LibraryFilter = current

    private var sections: List<Section> = buildSections(draft, genres)
    private var sectionIdx = 0

    /** 当前维度里焦点停在第几行。重新渲染（点了一下之后）要保持住 */
    private var valueIdx = 0

    /** 按返回时才赋值；为 null 表示用户直接关掉、什么都没改 */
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
        valueIdx = currentValueIndex(sections[sectionIdx])
        render()

        // 应用条件必须等窗口真的没了再干。
        // 在点击回调里就重取数据的话，重取那边会把焦点摆回标签条，
        // 紧接着窗口销毁，系统又把焦点丢给第一个能聚焦的控件 —— 焦点就跑到"搜索"上了
        // （排序面板踩过一模一样的坑）。
        setOnDismissListener { picked?.let(onApply) }
    }

    /**
     * 这一维是不是还停在"不限"上。
     *
     * 每个维度第一项都是"全部"，它选中就等于这一维没筛 —— 单选多选都适用。
     */
    private fun isDefault(s: Section): Boolean = s.options.firstOrNull()?.checked == true

    /** 按返回 = 应用并关闭。草稿等于原条件时等于没改（picked 仍是原值，onApply 里会短路） */
    override fun onBackPressed() {
        picked = draft
        dismiss()
    }

    // ------------------------------------------------------------ 渲染

    private fun render(keepFocus: Boolean = false) {
        renderTabs()
        renderValues(keepFocus)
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
                text = if (s.multi) s.name + "·多选" else s.name
                isSelected = i == sectionIdx
            }
            rowTabs.addView(tv)
        }
    }

    private fun renderValues(keepFocus: Boolean) {
        val s = sections[sectionIdx]
        tvTitle.text = "筛选 · " + s.name + "：" + valueSummary(s)

        listValues.removeAllViews()
        val rows = ArrayList<TextView>(s.options.size)
        s.options.forEachIndexed { i, opt ->
            // 字色交给 filter_value_text：聚焦时是黄底，字必须转黑，代码里写死颜色会看不见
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
                    // 点完不关窗：留着接着选别的维度/别的取值。焦点停在原地，
                    // 不然每点一次就跳回顶部，多选就没法用了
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
                // 取值多的时候（类型 20 多个）焦点可能落在屏幕外，滚一下
                svValues.smoothScrollTo(0, (v.top - dp(80)).coerceAtLeast(0))
            }
        }
    }

    /** 这一维现在选中了哪些（标题栏用） */
    private fun valueSummary(s: Section): String {
        val checked = s.options.filter { it.checked }
        return when {
            checked.isEmpty() -> "全部"
            checked.size <= 3 -> checked.joinToString(" + ") { it.label }
            else -> checked.take(2).joinToString(" + ") { it.label } + " 等 ${checked.size} 项"
        }
    }

    /** 焦点默认落在"当前值"那一行，不是第一行 —— 一进来就能看见自己现在选的是什么 */
    private fun currentValueIndex(s: Section): Int {
        val i = s.options.indexOfFirst { it.checked }
        return if (i >= 0) i else 0
    }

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
        valueIdx = currentValueIndex(sections[sectionIdx])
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
         * 年份往回列多少年。再往前的合成一档"XX 年以前"。
         *
         * 这个库最老的片子是 1915 年的，逐年列出来要 110 多行，翻都翻不动。
         * 20 年覆盖到 2007，日常够用；真要找老片用最后那一档再自己缩小范围。
         */
        private const val YEARS_BACK = 20

        /**
         * 维度顺序就是 ← → 的顺序。
         *
         * 类型排在第二：它是最常用的那一维，一进来按一下右键就到。
         *
         * 年份是逐年列出来的（不是"今年/去年/前年"那种相对档）：
         * 相对档选不到"2022 年"这种具体年份，而这恰恰是最常要的。
         * 面板不认 Years=2020-2025 这种区间写法（实测 500），
         * 只能靠 Min/MaxPremiereDate 表达，所以一年就是一条。
         */
        fun buildSections(f: LibraryFilter, genres: List<String>): List<Section> {
            val now = Calendar.getInstance().get(Calendar.YEAR)

            val played = Section(
                "观看", multi = false,
                PLAYED.map { (v, label) -> Option(label, f.played == v, f.copy(played = v)) },
            )

            val genreOpts = ArrayList<Option>(genres.size + 1)
            genreOpts.add(Option("全部", f.genres.isEmpty(), f.copy(genres = emptySet())))
            genres.forEach { g ->
                val has = g in f.genres
                genreOpts.add(
                    Option(g, has, f.copy(genres = if (has) f.genres - g else f.genres + g)),
                )
            }
            val genre = Section("类型", multi = true, genreOpts)

            // 逐年列。以前是"今年/去年/前年/5 年以后/10 年以前"几个固定档，
            // 想要 2022 这种具体年份根本选不到；而且"5 年以后"那一档的 next 其实
            // 只筛了那一年，标签跟行为对不上，顺手一起去掉了。
            val yearOpts = ArrayList<Option>(YEARS_BACK + 3)
            yearOpts.add(
                Option(
                    "全部",
                    f.year == 0 && f.beforeYear == 0 && f.recentMonths == 0,
                    f.copy(year = 0, beforeYear = 0, recentMonths = 0),
                ),
            )
            yearOpts.add(
                Option(
                    "最近 12 个月",
                    f.recentMonths == 12,
                    f.copy(year = 0, beforeYear = 0, recentMonths = 12),
                ),
            )
            for (y in now downTo now - YEARS_BACK + 1) {
                yearOpts.add(
                    Option(
                        "$y 年",
                        f.year == y && f.recentMonths == 0,
                        f.copy(year = y, beforeYear = 0, recentMonths = 0),
                    ),
                )
            }
            // 这一档是"不含列表里最早那一年"，所以取 now-YEARS_BACK+1：
            // 列表最低是 2007，这一档就是"2007 年以前"。取 now-YEARS_BACK 的话
            // 2006 年既不在列表里、也不在"以前"里，正好漏掉一整年。
            val olderThan = now - YEARS_BACK + 1
            yearOpts.add(
                Option(
                    "$olderThan 年以前",
                    f.beforeYear == olderThan,
                    f.copy(year = 0, beforeYear = olderThan, recentMonths = 0),
                ),
            )
            val year = Section("年份", multi = false, yearOpts)

            val langOpts = ArrayList<Option>(LANGS.size)
            LANGS.forEach { (v, label) ->
                if (v.isEmpty()) {
                    langOpts.add(Option(label, f.languages.isEmpty(), f.copy(languages = emptySet())))
                } else {
                    val has = v in f.languages
                    langOpts.add(
                        Option(label, has, f.copy(languages = if (has) f.languages - v else f.languages + v)),
                    )
                }
            }
            val lang = Section("语言", multi = true, langOpts)

            return listOf(played, genre, year, lang)
        }
    }
}
