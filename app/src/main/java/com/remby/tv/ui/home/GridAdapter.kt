package com.remby.tv.ui.home

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.api.model.BaseItem
import com.remby.tv.data.CodecLabel
import com.remby.tv.ui.common.displayProfile
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.setCardSize
import com.remby.tv.ui.common.setScaledTextSize
import com.remby.tv.ui.common.setWidthDp
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.stableIdOf
import com.remby.tv.ui.common.tvFocusScale

/**
 * 网格：电影 / 剧集 / 动漫 / 搜索结果都用它。
 *
 * 分页不靠"滚到底"监听，而是绑到倒数第 [LOAD_MORE_AHEAD] 个就开始要下一页 ——
 * 电视上滚到底再等加载会卡一下，提前取就不会。
 */
class GridAdapter(
    private val onClick: (BaseItem) -> Unit,
    private val onLoadMore: () -> Unit,
) : RecyclerView.Adapter<GridAdapter.VH>() {

    companion object {
        private const val LOAD_MORE_AHEAD = 12
    }

    private val data = ArrayList<BaseItem>()

    init {
        // 开 stable id：分页 append 之后、或者整批重拉之后，
        // RecyclerView 能按 id 把焦点留在原来那张卡上（见 stableIdOf 的注释）
        setHasStableIds(true)
        // 数据是异步来的：别在列表还空着的时候恢复滚动位置，
        // 否则重建后会先滚到第 0 张、数据到了再跳回去
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun getItemId(position: Int): Long = stableIdOf(data.getOrNull(position)?.id)

    /**
     * 卡片上显示什么字。
     *
     * 分集列表要换掉：Emby 给的 `displayName` 是"剧名 第 3 集"，
     * 在 104dp 宽的卡片里会被截成"《假如我是真的》 第…" —— 全剧 31 集长得一模一样，
     * 老人根本分不清哪集是哪集。所以进剧集里的时候只显示"第 3 集"。
     */
    var nameFormatter: (BaseItem) -> String = { it.displayName }

    fun submit(list: List<BaseItem>) {
        data.clear()
        data.addAll(list)
        notifyDataSetChanged()
    }

    fun append(list: List<BaseItem>) {
        if (list.isEmpty()) return
        val start = data.size
        data.addAll(list)
        notifyItemRangeInserted(start, list.size)
    }

    fun clear() {
        if (data.isEmpty()) return
        data.clear()
        notifyDataSetChanged()
    }

    fun itemAt(pos: Int): BaseItem? = data.getOrNull(pos)

    /** 某个条目在第几个位置；没有返回 -1。从下一层返回时用来把焦点摆回原来那张卡 */
    fun indexOfId(id: String?): Int {
        if (id.isNullOrEmpty()) return -1
        return data.indexOfFirst { it.id == id }
    }

    fun isEmpty(): Boolean = data.isEmpty()

    override fun getItemCount(): Int = data.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_grid, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = data[position]
        holder.bind(item, nameFormatter(item), onClick)
        if (position >= data.size - LOAD_MORE_AHEAD) onLoadMore()
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val ivPoster: ImageView = view.findViewById(R.id.ivPoster)
        private val tvName: TextView = view.findViewById(R.id.tvName)
        private val tvBadge: TextView = view.findViewById(R.id.tvBadge)
        private val scale = view.context.displayProfile().scale

        init {
            view.findViewById<View>(R.id.posterFrame).setCardSize(104, 156, scale)
            tvName.setWidthDp(104, scale)
            tvName.setScaledTextSize(15f, scale)
            tvBadge.setScaledTextSize(11f, scale)
            view.tvFocusScale(1.06f)
        }

        fun bind(item: BaseItem, title: String, onClick: (BaseItem) -> Unit) {
            val url = App.repo.server.posterUrl(item, App.posterPreset.gridHeight())
            if (url != null) {
                ivPoster.load(url) { crossfade(false) }
            } else {
                ivPoster.setImageDrawable(null)
            }

            tvName.text = title

            val badge = CodecLabel.badge(item, App.sourcePreset.policy, App.linkMbps)
            if (badge != null) {
                tvBadge.text = badge
                tvBadge.show()
            } else {
                tvBadge.hide()
            }

            itemView.setOnClickListener { onClick(item) }
        }
    }
}
