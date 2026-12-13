package com.remby.tv.ui.home

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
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

class ContinueAdapter(
    private val onClick: (BaseItem) -> Unit,
    private val onLongClick: (BaseItem) -> Unit = {},
) : RecyclerView.Adapter<ContinueAdapter.VH>() {

    private val data = ArrayList<BaseItem>()

    init {
        setHasStableIds(true)
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun getItemId(position: Int): Long = stableIdOf(data.getOrNull(position)?.id)

    fun submit(list: List<BaseItem>) {
        data.clear()
        data.addAll(list)
        notifyDataSetChanged()
    }

    fun itemAt(pos: Int): BaseItem? = data.getOrNull(pos)

    fun indexOfId(id: String?): Int {
        if (id.isNullOrEmpty()) return -1
        return data.indexOfFirst { it.id == id }
    }

    fun refreshProgress(latest: List<BaseItem>) {
        if (latest.isEmpty()) return
        val byId = latest.associateBy { it.id }
        for (i in data.indices) {
            val fresh = byId[data[i].id] ?: continue
            val oldPos = data[i].userData?.playbackPositionTicks ?: 0L
            val newPos = fresh.userData?.playbackPositionTicks ?: 0L
            if (oldPos != newPos) {
                data[i] = fresh
                notifyItemChanged(i)
            }
        }
    }

    fun syncFrom(latest: List<BaseItem>) {
        val sameShape = latest.size == data.size &&
            latest.indices.all { latest[it].id == data[it].id }
        if (!sameShape) {
            submit(latest)
            return
        }
        refreshProgress(latest)
    }

    override fun getItemCount(): Int = data.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_continue, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(data[position], onClick, onLongClick)
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val ivThumb: ImageView = view.findViewById(R.id.ivThumb)
        private val tvName: TextView = view.findViewById(R.id.tvName)
        private val tvBadge: TextView = view.findViewById(R.id.tvBadge)
        private val pb: ProgressBar = view.findViewById(R.id.pbProgress)
        private val scale = view.context.displayProfile().scale

        init {
            view.findViewById<View>(R.id.thumbFrame).setCardSize(200, 112, scale)
            tvName.setWidthDp(200, scale)
            tvName.setScaledTextSize(18f, scale)
            tvBadge.setScaledTextSize(13f, scale)
            view.tvFocusScale(1.05f)
        }

        fun bind(item: BaseItem, onClick: (BaseItem) -> Unit, onLongClick: (BaseItem) -> Unit) {
            val url = App.repo.server.thumbUrl(item, App.posterPreset.thumbWidth())
            if (url != null) {
                ivThumb.load(url) { crossfade(false) }
            } else {
                ivThumb.setImageDrawable(null)
            }

            tvName.text = item.displayName

            val badge = CodecLabel.badge(item, App.sourcePreset.policy, App.linkMbps)
            if (badge != null) {
                tvBadge.text = badge
                tvBadge.show()
            } else {
                tvBadge.hide()
            }

            val pos = item.userData?.playbackPositionTicks ?: 0L
            val total = item.runTimeTicks ?: 0L
            if (pos > 0L && total > 0L) {
                pb.progress = ((pos.toDouble() / total) * 1000).toInt().coerceIn(0, 1000)
                pb.show()
            } else {
                pb.hide()
            }

            itemView.setOnClickListener { onClick(item) }
            itemView.setOnLongClickListener {
                onLongClick(item)
                true
            }
        }
    }
}
