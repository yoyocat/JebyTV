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

class PosterAdapter(
    private val onClick: (BaseItem) -> Unit,
) : RecyclerView.Adapter<PosterAdapter.VH>() {

    private val data = ArrayList<BaseItem>()

    init {
        setHasStableIds(true)
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun getItemId(position: Int): Long = stableIdOf(data.getOrNull(position)?.id)

    fun submit(list: List<BaseItem>) {
        if (sameAs(list)) return
        data.clear()
        data.addAll(list)
        notifyDataSetChanged()
    }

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
