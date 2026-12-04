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
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.tvFocusScale

/** 「继续观看」横排：横版缩略图 + 进度条 */
class ContinueAdapter(
    private val onClick: (BaseItem) -> Unit,
) : RecyclerView.Adapter<ContinueAdapter.VH>() {

    private val data = ArrayList<BaseItem>()

    fun submit(list: List<BaseItem>) {
        data.clear()
        data.addAll(list)
        notifyDataSetChanged()
    }

    fun itemAt(pos: Int): BaseItem? = data.getOrNull(pos)

    override fun getItemCount(): Int = data.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_continue, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(data[position], onClick)
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val ivThumb: ImageView = view.findViewById(R.id.ivThumb)
        private val tvName: TextView = view.findViewById(R.id.tvName)
        private val tvBadge: TextView = view.findViewById(R.id.tvBadge)
        private val pb: ProgressBar = view.findViewById(R.id.pbProgress)

        init {
            view.tvFocusScale(1.05f)
        }

        fun bind(item: BaseItem, onClick: (BaseItem) -> Unit) {
            val url = App.repo.client.thumbUrl(item)
            if (url != null) {
                ivThumb.load(url) { crossfade(false) }
            } else {
                ivThumb.setImageDrawable(null)
            }

            tvName.text = item.displayName

            val badge = CodecLabel.badge(item)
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
        }
    }
}
