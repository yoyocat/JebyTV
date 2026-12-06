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

class GridAdapter(
    private val onClick: (BaseItem) -> Unit,
    private val onLoadMore: () -> Unit,
) : RecyclerView.Adapter<GridAdapter.VH>() {

    companion object {
        private const val LOAD_MORE_AHEAD = 12
    }

    private val data = ArrayList<BaseItem>()

    init {
        setHasStableIds(true)
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun getItemId(position: Int): Long = stableIdOf(data.getOrNull(position)?.id)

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
