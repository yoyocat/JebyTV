package com.remby.tv.ui.common

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.remby.tv.R
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.UserData
import com.remby.tv.util.episodeNameSuffix
import com.remby.tv.util.episodeNumberLabel

class EpisodeAdapter(
    private val onClick: (BaseItem) -> Unit,
    private val onFocus: (BaseItem) -> Unit = {},
) : RecyclerView.Adapter<EpisodeAdapter.VH>() {

    private val data = ArrayList<BaseItem>()

    private var currentId: String? = null

    init {
        setHasStableIds(true)
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun getItemId(position: Int): Long = stableIdOf(data.getOrNull(position)?.id)

    fun submit(list: List<BaseItem>, current: String?) {
        data.clear()
        data.addAll(list)
        currentId = current
        notifyDataSetChanged()
    }

    fun setCurrent(id: String?) {
        if (id == currentId) return
        val old = currentId
        currentId = id
        indexOfId(old).takeIf { it >= 0 }?.let { notifyItemChanged(it) }
        indexOfId(id).takeIf { it >= 0 }?.let { notifyItemChanged(it) }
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

    fun indexOfId(id: String?): Int {
        if (id.isNullOrEmpty()) return -1
        return data.indexOfFirst { it.id == id }
    }

    fun itemAt(pos: Int): BaseItem? = data.getOrNull(pos)

    override fun getItemCount(): Int = data.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_episode, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(data[position], data[position].id == currentId, onClick, onFocus)
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvNumber: TextView = view.findViewById(R.id.tvEpNumber)
        private val tvName: TextView = view.findViewById(R.id.tvEpName)
        private val pbWatch: ProgressBar = view.findViewById(R.id.pbWatch)
        private val scale = view.context.displayProfile().scale

        private var onFocusHolder: () -> Unit = {}

        init {
            view.setCardSize(240, 96, scale)
            tvNumber.setScaledTextSize(14f, scale)
            tvName.setScaledTextSize(17f, scale)
            view.tvFocusScale(1.05f) { hasFocus -> if (hasFocus) onFocusHolder() }
        }

        fun bind(
            item: BaseItem,
            current: Boolean,
            onClick: (BaseItem) -> Unit,
            onFocus: (BaseItem) -> Unit,
        ) {
            onFocusHolder = { onFocus(item) }

            tvNumber.text = episodeNumberLabel(item).ifEmpty { "第 ? 集" }
            tvNumber.setTextColor(
                itemView.context.getColor(if (current) R.color.accent else R.color.text_secondary),
            )
            val suffix = episodeNameSuffix(item)
            tvName.text = suffix
            if (suffix.isEmpty()) tvName.hide() else tvName.show()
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
