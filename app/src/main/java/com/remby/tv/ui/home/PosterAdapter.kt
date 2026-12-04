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
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.tvFocusScale

/** 「最近添加」横排：竖版海报 */
class PosterAdapter(
    private val onClick: (BaseItem) -> Unit,
) : RecyclerView.Adapter<PosterAdapter.VH>() {

    private val data = ArrayList<BaseItem>()

    fun submit(list: List<BaseItem>) {
        data.clear()
        data.addAll(list)
        notifyDataSetChanged()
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

        init {
            view.tvFocusScale(1.06f)
        }

        fun bind(item: BaseItem, onClick: (BaseItem) -> Unit) {
            val url = App.repo.client.posterUrl(item)
            if (url != null) {
                ivPoster.load(url) { crossfade(false) }
            } else {
                ivPoster.setImageDrawable(null)
            }

            tvName.text = item.displayName

            val badge = CodecLabel.badge(item)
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
