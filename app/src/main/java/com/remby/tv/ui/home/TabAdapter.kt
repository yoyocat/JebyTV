package com.remby.tv.ui.home

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.remby.tv.R

/**
 * 顶部的一个标签。
 *
 * 标签内容来自服务器的媒体库列表（`/Users/{id}/Views`），不是写死的：
 * 服务商加一个库，重启应用就能多一个标签。
 *
 * @param key     唯一标识，用来记住"当前在哪一页"
 * @param label   显示的文字
 * @param parentId 媒体库 id；首页 / 搜索为 null
 * @param types   这个库里该取什么类型（movies → Movie，tvshows → Series）
 */
data class TabItem(
    val key: String,
    val label: String,
    val parentId: String?,
    val types: String,
) {
    val isLibrary: Boolean get() = parentId != null
}

class TabAdapter(
    private val onFocus: (Int) -> Unit,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<TabAdapter.VH>() {

    private val data = ArrayList<TabItem>()
    private var selected = 0

    fun submit(list: List<TabItem>, selectedIndex: Int) {
        data.clear()
        data.addAll(list)
        selected = selectedIndex
        notifyDataSetChanged()
    }

    fun setSelected(index: Int) {
        if (index == selected) return
        val old = selected
        selected = index
        if (old in data.indices) notifyItemChanged(old)
        if (index in data.indices) notifyItemChanged(index)
    }

    fun indexOfKey(key: String): Int = data.indexOfFirst { it.key == key }

    fun keyAt(index: Int): String? = data.getOrNull(index)?.key

    override fun getItemCount(): Int = data.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_tab, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(data[position], position == selected, position)
    }

    inner class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val tv = view as TextView

        fun bind(item: TabItem, isSelected: Boolean, position: Int) {
            tv.text = item.label
            tv.isSelected = isSelected
            tv.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) onFocus(position)
            }
            tv.setOnClickListener { onClick(position) }
        }
    }
}
