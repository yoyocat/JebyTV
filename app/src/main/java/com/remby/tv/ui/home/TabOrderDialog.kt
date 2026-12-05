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
import com.remby.tv.api.model.BaseItem
import com.remby.tv.data.TabOrder

/**
 * 顶部标签排序。
 *
 * 这台服务器的库有十几个，标签条一屏放不下，常用的（国语剧集、电影）被挤到后面，
 * 每次都要往右按好几下。这里让用户把它们挪到前面。
 *
 * ## 交互
 *
 * 一列库名，焦点所在的那一行：
 *   ← →  挪一格（跟相邻的换位置），焦点跟着这一行走
 *   OK   保存并关闭
 *   返回 取消（改乱了就按返回，等于什么都没动）
 *
 * 没有做"选中 → 移动 → 放下"两步式：电视上多点一下就是多一次迷惑，
 * 而且左右键本来就是"左右挪"的直觉。也没有拖拽 —— 遥控器没有拖拽。
 *
 * 只在窗口真的关掉之后才回调（和筛选面板同一个原因）：
 * 在按键回调里重建标签条会把焦点摆回标签条，紧接着窗口销毁，系统又把焦点
 * 丢给第一个能聚焦的控件，最后焦点跑到"搜索"上。
 */
class TabOrderDialog(
    context: Context,
    libraries: List<BaseItem>,
    order: List<String>,
    private val onApply: (List<String>) -> Unit,
) : Dialog(context) {

    /** 当前顺序（库 id）。初始化时按用户上次排的顺序整理一遍 */
    private val ids = ArrayList<String>(libraries.size)

    private val names = HashMap<String, String>(libraries.size * 2)

    /** 焦点停在第几行。挪动之后跟着那一行走，不是跳回顶部 */
    private var index = 0

    /** 按返回才为 true；直接关掉（比如 Activity 没了）不保存 */
    private var picked = false

    private lateinit var list: LinearLayout
    private lateinit var sv: ScrollView

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(LayoutInflater.from(context).inflate(R.layout.dialog_tab_order, null))

        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setGravity(Gravity.CENTER)
        }

        list = findViewById(R.id.listOrder)!!
        sv = findViewById(R.id.svOrder)!!

        libraries.forEach { names[it.id] = it.name }
        ids.addAll(TabOrder.apply(libraries.map { it.id }, order))

        render()
        setOnDismissListener { if (picked) onApply(ids.toList()) }
    }

    /** 按返回 = 取消。改乱了直接退出去，落盘的是上次的，不是草稿 */
    override fun onBackPressed() {
        picked = false
        dismiss()
    }

    /** 按 OK = 保存 */
    private fun save() {
        picked = true
        dismiss()
    }

    // ------------------------------------------------------------ 按键

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 左右键归"挪位置"，不交给焦点系统 —— 这一列里左右没有别的控件可去，
        // 交给它只会把焦点丢到窗口外面
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    move(-1)
                    return true
                }

                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    move(1)
                    return true
                }

                // OK 现在就是"保存"。行本身不再是按钮（点了也不该改顺序），
                // 所以在这里统一接掉，别让它落到某个 View 的点击上
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    save()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun move(delta: Int) {
        val from = focusedIndex()
        val to = from + delta
        if (from !in ids.indices || to !in ids.indices) return
        val id = ids.removeAt(from)
        ids.add(to, id)
        index = to
        render(focusId = id)
    }

    /**
     * 焦点实际停在第几行。
     *
     * 不能只信 [index]：上下键是交给焦点系统走的，不经过这里，
     * 按 ↓ 之后 [index] 还停在原处，接着按 ← 就会挪错那一行。
     */
    private fun focusedIndex(): Int =
        list.indexOfChild(currentFocus).takeIf { it >= 0 } ?: index

    // ------------------------------------------------------------ 渲染

    private fun render(focusId: String? = null) {
        list.removeAllViews()
        if (ids.isEmpty()) {
            picked = false
            return
        }

        ids.forEachIndexed { i, id ->
            val tv = TextView(context, null, 0, R.style.FilterValue).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(48),
                ).apply { bottomMargin = dp(4) }
                text = "${i + 1}.  ${names[id].orEmpty()}"
                // 行不是按钮：点它不该改变顺序。OK 键由 dispatchKeyEvent 统一接走当"保存"
                isClickable = false
                setOnFocusChangeListener { _, has -> if (has) index = i }
            }
            list.addView(tv)
        }

        val target = (focusId ?: ids.getOrNull(index)) ?: ids.first()
        index = ids.indexOf(target).coerceAtLeast(0)
        list.getChildAt(index)?.let { v ->
            v.post {
                v.requestFocus()
                // 挪到屏幕外了就滚回来。减 60 留一点上下文，不然贴着顶边看不出前后
                sv.smoothScrollTo(0, (v.top - dp(60)).coerceAtLeast(0))
            }
        }
    }

    private fun dp(v: Int): Int =
        (v * context.resources.displayMetrics.density + 0.5f).toInt()
}
