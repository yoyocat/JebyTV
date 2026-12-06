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

/** 「最近添加」横排：竖版海报 */
class PosterAdapter(
    private val onClick: (BaseItem) -> Unit,
) : RecyclerView.Adapter<PosterAdapter.VH>() {

    private val data = ArrayList<BaseItem>()

    init {
        // 开 stable id：RecyclerView 会在布局前后按 id 记住焦点，
        // 数据重排/重建之后焦点还留在原来那条上，不用我们再按 id 手动聚焦。
        setHasStableIds(true)
        // 数据是异步来的：别在列表还空着的时候恢复滚动位置，
        // 否则会先滚到 0、数据到了再跳回去
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun getItemId(position: Int): Long = stableIdOf(data.getOrNull(position)?.id)

    /**
     * 换一批数据。
     *
     * 内容没变就**什么都不做** —— 这里用的是 notifyDataSetChanged，
     * 一调就会把所有 ViewHolder 重建一遍、焦点掉回 RecyclerView 身上。
     * 从详情页/播放器回来、或者 Activity 重建后补渲染，都会拿同一份缓存
     * 再 submit 一次，靠这个提前返回保住焦点。
     *
     * 以前调用方是靠"keepFocus 时不调 submit"来避免这个问题的，
     * 结果 Activity 重建后列表压根没被填过，整排空着（见 renderHome 的注释）。
     */
    fun submit(list: List<BaseItem>) {
        if (sameAs(list)) return
        data.clear()
        data.addAll(list)
        notifyDataSetChanged()
    }

    /** 按 id 和顺序比。名字/进度变了但 id 没变时也返回 true —— 海报墙不显示进度 */
    private fun sameAs(list: List<BaseItem>): Boolean {
        if (list.size != data.size) return false
        for (i in list.indices) {
            if (list[i].id != data[i].id) return false
        }
        return true
    }

    fun itemAt(pos: Int): BaseItem? = data.getOrNull(pos)

    fun indexOfId(id: String): Int = data.indexOfFirst { it.id == id }

    override fun getItemCount(): Int = data.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_poster, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(data[position], onClick)
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val ivPoster: ImageView = view.findViewById(R.id.ivPoster)
        private val tvName: TextView = view.findViewById(R.id.tvName)
        private val tvBadge: TextView = view.findViewById(R.id.tvBadge)
        private val scale = view.context.displayProfile().scale

        init {
            view.findViewById<View>(R.id.posterFrame).setCardSize(110, 165, scale)
            tvName.setWidthDp(110, scale)
            tvName.setScaledTextSize(15f, scale)
            tvBadge.setScaledTextSize(12f, scale)
            view.tvFocusScale(1.06f)
        }

        fun bind(item: BaseItem, onClick: (BaseItem) -> Unit) {
            val url = App.repo.server.posterUrl(item, App.posterPreset.gridHeight())
            if (url != null) {
                ivPoster.load(url) { crossfade(false) }
            } else {
                ivPoster.setImageDrawable(null)
            }

            tvName.text = item.displayName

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
