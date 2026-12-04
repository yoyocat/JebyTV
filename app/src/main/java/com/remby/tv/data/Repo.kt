package com.remby.tv.data

import com.remby.tv.api.EmbyApi
import com.remby.tv.api.EmbyClient
import com.remby.tv.api.model.BaseItem

/**
 * 业务数据入口。Session 变了（换服务器 / 换设备 id / 重新登录）就重建 client。
 */
class Repo(private val session: Session) {

    private var cached: Pair<EmbyClient, EmbyApi>? = null

    private fun ensure(): Pair<EmbyClient, EmbyApi> = synchronized(this) {
        val c = cached
        if (c != null && c.first.token == session.token &&
            c.first.baseUrl == session.server &&
            c.first.deviceId == session.deviceId
        ) {
            return c
        }
        val client = EmbyClient(
            baseUrl = session.server,
            token = session.token,
            deviceId = session.deviceId,
            deviceName = "remby",
        )
        val api = EmbyApi(client)
        return Pair(client, api).also { cached = it }
    }

    val client: EmbyClient get() = ensure().first
    val api: EmbyApi get() = ensure().second

    fun invalidate() = synchronized(this) { cached = null }

    // ------------------------------------------------------------ 首页

    data class HomeData(
        val resume: List<BaseItem>,
        val recent: List<BaseItem>,
    )

    suspend fun loadHome(): HomeData {
        val uid = session.userId ?: return HomeData(emptyList(), emptyList())
        val api = this.api

        // 继续观看失败不能拖垮首页 —— 老人至少还能看到"最近添加"
        val resume = runCatching { api.resume(uid, 12) }.getOrDefault(emptyList())
        val recent = runCatching { api.latest(uid, 60) }.getOrElse {
            // 两个都挂了才向上抛，让 UI 显示错误
            if (resume.isEmpty()) throw it else emptyList()
        }

        val resumeIds = resume.map { it.id }.toHashSet()
        val showAll = session.showAll

        val resumeFiltered = resume
            .filter { (it.userData?.playbackPositionTicks ?: 0L) > 0L }
            .filter { showAll || SourcePicker.likelyPlayable(it) }
            .take(12)

        val recentFiltered = recent
            .filter { it.isPlayableType }
            .filter { showAll || SourcePicker.likelyPlayable(it) }
            .filterNot { resumeIds.contains(it.id) }
            .take(60)

        return HomeData(resumeFiltered, recentFiltered)
    }

    suspend fun loadItem(itemId: String): BaseItem {
        val uid = session.userId ?: throw IllegalStateException("未登录")
        return api.item(uid, itemId)
    }
}
