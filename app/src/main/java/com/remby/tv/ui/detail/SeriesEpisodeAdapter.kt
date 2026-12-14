package com.remby.tv.ui.detail

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.remby.tv.R
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.UserData
import com.remby.tv.ui.common.dp
import com.remby.tv.ui.common.displayProfile
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.setScaledTextSize
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.stableIdOf
import com.remby.tv.ui.common.tvFocusScale
import com.remby.tv.util.episodeNumberLabel

class SeriesEpisodeAdapter(
    private val onClick: (BaseItem) -> Unit,
    private val onFocus: (String) -> Unit = {},
) : RecyclerView.Adapter<SeriesEpisodeAdapter.VH>() {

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

    fun indexOfId(id: String?): Int {
        if (id.isNullOrEmpty()) return -1
        return data.indexOfFirst { it.id == id }
    }

    fun applyPosition(id: String, ticks: Long, durationTicks: Long) {
        val i = indexOfId(id)
        if (i < 0) return
        val old = data[i]
        val runtime = (old.runTimeTicks ?: 0L).takeIf { it > 0L }
            ?: durationTicks.takeIf { it > 0L }
            ?: old.runTimeTicks
        if (old.userData?.playbackPositionTicks == ticks && old.runTimeTicks == runtime) return
        data[i] = old.copy(
            runTimeTicks = runtime,
            userData = (old.userData ?: UserData()).copy(playbackPositionTicks = ticks),
        )
        notifyItemChanged(i)
    }

    override fun getItemCount(): Int = data.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_series_episode, parent, false)
        return VH(v, onFocus)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(data[position], onClick)
    }

    class VH(view: View, private val onFocus: (String) -> Unit) : RecyclerView.ViewHolder(view) {
        private val tvNumber: TextView = view.findViewById(R.id.tvEpNumber)
        private val pbWatch: ProgressBar = view.findViewById(R.id.pbWatch)
        private val scale = view.context.displayProfile().scale
        private var itemId: String? = null

        init {
            view.layoutParams.height = view.context.dp((64 * scale).toInt())
            tvNumber.setScaledTextSize(16f, scale)
            view.tvFocusScale(1.04f) { hasFocus -> if (hasFocus) itemId?.let(onFocus) }
        }

        fun bind(item: BaseItem, onClick: (BaseItem) -> Unit) {
            itemId = item.id
            tvNumber.text = episodeNumberLabel(item).ifEmpty {
                item.name.ifEmpty { itemView.context.getString(R.string.detail_episode_unknown) }
            }

            val pos = item.userData?.playbackPositionTicks ?: 0L
            val total = item.runTimeTicks ?: 0L
            val pct = item.userData?.playedPercentage ?: 0.0
            val fraction = when {
                pos > 0L && total > 0L -> pos.toDouble() / total
                pct > 0.0 -> pct / 100.0
                else -> 0.0
            }
            if (fraction > 0.0) {
                pbWatch.progress = (fraction * 1000).toInt().coerceIn(0, 1000)
                pbWatch.show()
            } else {
                pbWatch.hide()
            }

            itemView.setOnClickListener { onClick(item) }
        }
    }
}
