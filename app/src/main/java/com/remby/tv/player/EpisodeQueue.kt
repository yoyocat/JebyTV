package com.remby.tv.player

import com.remby.tv.api.model.BaseItem

object EpisodeQueue {

    fun next(episodes: List<BaseItem>, currentId: String): BaseItem? {
        if (currentId.isEmpty()) return null
        val index = episodes.indexOfFirst { it.id == currentId }
        if (index < 0) return null
        return episodes.getOrNull(index + 1)
    }
}
