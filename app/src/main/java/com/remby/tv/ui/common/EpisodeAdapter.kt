package com.remby.tv.ui.common

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.remby.tv.R
import com.remby.tv.api.model.BaseItem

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

    fun applyProgress(list: List<BaseItem>) {
        val byId = list.associateBy { it.id }
        for (i in data.indices) {
            val fresh = byId[data[i].id] ?: continue
            if (fresh.userData?.playbackPositionTicks == data[i].userData?.playbackPositionTicks) continue
            data[i] = fresh
            notifyItemChanged(i)
        }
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

            tvNumber.text = numberLabel(item)
            tvNumber.setTextColor(
                itemView.context.getColor(if (current) R.color.accent else R.color.text_secondary),
            )
            tvName.text = item.name.takeIf { it.isNotBlank() } ?: numberLabel(item)

            val pos = item.userData?.playbackPositionTicks ?: 0L
            val total = item.runTimeTicks ?: 0L
            if (pos > 0L && total > 0L) {
                pbWatch.progress = ((pos.toDouble() / total) * 1000).toInt().coerceIn(0, 1000)
                pbWatch.show()
            } else {
                pbWatch.hide()
            }

            itemView.setOnClickListener { onClick(item) }
        }

        private fun numberLabel(item: BaseItem): String {
            val ep = item.indexNumber
            val season = item.parentIndexNumber ?: 0
            return when {
                ep == null -> "第 ? 集"
                season > 1 -> "第${season}季 第${ep}集"
                else -> "第${ep}集"
            }
        }
    }
}
