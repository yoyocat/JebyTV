package com.remby.tv.data

import android.os.SystemClock
import com.remby.tv.App
import com.remby.tv.api.server.MediaServer
import com.remby.tv.api.server.MediaServerFactory
import com.remby.tv.api.server.ServerProfile
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.QueryResult
import com.remby.tv.api.model.UserData
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * 业务数据入口。Session 变了（换服务器 / 换设备 id / 重新登录）就重建 client。
 *
 * 首页数据在这里做内存缓存：从详情页/播放器返回时直接复用，不再重新请求。
 * 老人按返回看到列表"刷一下"会以为按错了，而且重新加载会丢焦点。
 */
class Repo(private val session: Session) {

    private companion object {
        const val TAG = "RembyTV"
    }

    /**
     * 下面这些缓存都是"IO 线程写、主线程读"，必须 @Volatile。
     * 少了它 JVM 没有可见性保证，主线程可能一直看到旧的 null，表现为
     * "首页明明加载过却还是空白"这种偶发问题。
     */
    @Volatile
    private var cached: MediaServer? = null

    private fun ensure(): MediaServer = synchronized(this) {
        val c = cached
        // serverKind 也要进 key：同一个地址从 Jellyfin 换成 Emby 时，
        // token/deviceId 可能完全一样，漏了它就会继续用旧 adapter
        if (c != null && c.token == session.token &&
            c.baseUrl == session.server &&
            c.deviceId == session.deviceId &&
            c.profile.kind.name == session.serverKind
        ) {
            return c
        }
        val kind = runCatching { ServerProfile.Kind.valueOf(session.serverKind) }
            .getOrDefault(ServerProfile.Kind.EMBY)
        val adapter = MediaServerFactory.create(
            kind = kind,
            baseUrl = session.server,
            token = session.token,
            deviceId = session.deviceId,
            deviceName = "remby",
        )
        cached = adapter
        adapter
    }

    /** 上层统一通过这里访问服务端，不再依赖具体 Emby 实现 */
    val server: MediaServer get() = ensure()

    fun invalidate() = synchronized(this) {
        cached = null
        homeCache = null
        homeAt = 0L
        // 链路探测结果是针对上一台服务器的，不能带到新会话里
        App.clearLink()
    }

    // ------------------------------------------------------------ 首页

    data class HomeData(
        val resume: List<BaseItem>,
        val recent: List<BaseItem>,
    )

    /** 缓存多久算过期。正常在首页和详情之间来回，远到不了这个时间 */
    private val homeTtlMs = 30 * 60_000L

    @Volatile
    private var homeCache: HomeData? = null

    @Volatile
    private var homeAt = 0L

    fun cachedHome(): HomeData? = homeCache

    suspend fun loadHome(force: Boolean = false): HomeData {
        val c = homeCache
        if (!force && c != null && SystemClock.elapsedRealtime() - homeAt < homeTtlMs) return c

        val uid = session.userId ?: return HomeData(emptyList(), emptyList())
        val api = server

        // 两个请求并行发：面板 RTT 205ms，串着发首屏就白多等一个来回
        val (resumeResult, recentResult) = coroutineScope {
            val r = async { runCatching { api.resume(uid, 12) } }
            val l = async { runCatching { api.latest(uid, 60) } }
            r.await() to l.await()
        }
        val resume = resumeResult.getOrElse {
            android.util.Log.w(TAG, "loadHome resume 失败: ${it.javaClass.simpleName}: ${it.message}")
            emptyList()
        }

        // 「最近添加」失败不能直接把整排清空。
        // 以前是 `if (resume.isEmpty()) throw else emptyList()` —— 继续观看能取到，
        // 就说明网络是通的，这时候「最近添加」单独失败会让首页下半屏一片空白，
        // 而且没有任何提示。三级兜底：
        //   1. /Items/Latest（服务端专门的接口，最准）
        //   2. 普通列表按 DateCreated 倒序（同一份数据，走另一条服务端代码路径）
        //   3. 上一次缓存里的内容（宁可看旧的，也不给用户看空白）
        val recent = recentResult.getOrElse { e ->
            android.util.Log.w(TAG, "loadHome latest 失败: ${e.javaClass.simpleName}: ${e.message}")
            val fallback = runCatching {
                api.items(
                    userId = uid,
                    includeTypes = "Movie,Series",
                    recursive = true,
                    sortBy = "DateCreated",
                    sortOrder = "Descending",
                    limit = 60,
                ).items
            }.onFailure {
                android.util.Log.w(TAG, "loadHome 兜底列表也失败: ${it.javaClass.simpleName}: ${it.message}")
            }.getOrDefault(emptyList())

            when {
                fallback.isNotEmpty() -> fallback
                else -> homeCache?.recent.orEmpty()
            }.also {
                if (it.isEmpty() && resume.isEmpty()) throw e
            }
        }

        val resumeIds = resume.map { it.id }.toHashSet()
        val showAll = session.showAll

        val data = HomeData(
            resume = resume
                .filter { (it.userData?.playbackPositionTicks ?: 0L) > 0L }
                .filter { showAll || SourcePicker.likelyPlayable(it) }
                .take(12),
            recent = recent
                .filter { it.isBrowsableType }
                .filter { showAll || SourcePicker.likelyPlayable(it) }
                .filterNot { resumeIds.contains(it.id) }
                .take(60),
        )
        homeCache = data
        homeAt = SystemClock.elapsedRealtime()
        return data
    }

    /**
     * 播放器退出时把进度写进缓存，首页那张卡的进度条立刻就是新的，
     * 但不用重新请求，也不会重排列表、不会丢焦点。
     *
     * 看到 95% 以上就当看完了，直接从"继续观看"里摘掉 ——
     * 老人不会自己去找哪里"标记已看"，留着只会让他以为没看成。
     */
    fun applyLocalProgress(itemId: String, positionTicks: Long) {
        val c = homeCache ?: return
        val idx = c.resume.indexOfFirst { it.id == itemId }
        if (idx < 0) return
        val old = c.resume[idx]
        val total = old.runTimeTicks ?: 0L

        val list = ArrayList(c.resume)
        if (total > 0L && positionTicks >= total * 95 / 100) {
            list.removeAt(idx)
            homeCache = c.copy(resume = list)
            return
        }

        list[idx] = old.copy(
            userData = (old.userData ?: UserData()).copy(playbackPositionTicks = positionTicks),
        )
        homeCache = c.copy(resume = list)
    }

    suspend fun loadItem(itemId: String): BaseItem {
        val uid = session.userId ?: throw IllegalStateException("未登录")
        return server.item(uid, itemId)
    }

    // ------------------------------------------------------------ 媒体库 / 分类

    /**
     * 媒体库列表。顶部那排标签就是它生成的，不是写死的。
     *
     * 先给内存/本地缓存（开机能立刻画出来），再在后台刷一次 ——
     * 服务商加了新库，重启应用就能看到。
     */
    @Volatile
    private var libCache: List<BaseItem>? = null

    fun cachedLibraries(): List<BaseItem>? {
        libCache?.let { return it }
        val raw = session.librariesRaw ?: return null
        val list = raw.lineSequence().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size < 3 || p[0].isEmpty()) {
                null
            } else {
                BaseItem(
                    id = p[0],
                    name = p[1],
                    type = "CollectionFolder",
                    collectionType = p[2].ifEmpty { null },
                )
            }
        }.toList()
        if (list.isEmpty()) return null
        libCache = list
        return list
    }

    suspend fun libraries(force: Boolean = false): List<BaseItem> {
        if (!force) cachedLibraries()?.let { return it }
        val uid = session.userId ?: return emptyList()
        val all = server.views(uid)
        // 音乐 / 电子书 / 照片这些这台电视放不了，别占着标签
        val list = all.filter { playableCollection(it.collectionType) }
        libCache = list
        session.librariesRaw = list.joinToString("\n") { "${it.id}\t${it.name}\t${it.collectionType ?: ""}" }
        return list
    }

    private fun playableCollection(type: String?): Boolean = when (type?.lowercase()) {
        "music", "books", "audiobooks", "podcasts", "photos", "playlists", "livetv" -> false
        else -> true
    }

    /**
     * 浏览一个媒体库 / 一个合集。返回服务端原始结果（含 TotalRecordCount）。
     *
     * 是否过滤"可能播不了"的条目交给调用方：过滤会让每页实际条数变少，
     * 分页游标必须按**服务端返回的条数**推进，不能按过滤后的条数。
     */
    suspend fun browse(
        parentId: String?,
        includeTypes: String,
        recursive: Boolean = true,
        sortBy: String = "SortName",
        sortOrder: String = "Ascending",
        startIndex: Int = 0,
        limit: Int = 60,
        filter: LibraryFilter = LibraryFilter(),
    ): QueryResult {
        val uid = session.userId ?: return QueryResult()
        return server.items(
            userId = uid,
            parentId = parentId,
            includeTypes = includeTypes,
            recursive = recursive,
            sortBy = sortBy,
            sortOrder = sortOrder,
            startIndex = startIndex,
            limit = limit,
            extra = filter.params(),
        )
    }

    /** 这个媒体库里有哪些类型。用来填"筛选 → 类型"那张表。 */
    suspend fun genres(parentId: String): List<String> {
        val uid = session.userId ?: return emptyList()
        val raw = server.genres(uid, parentId)
        // 这个库的类型是混着标的：中文 22 个（动作/喜剧/…）+ 零星几个英文残留
        // （Action / Crime / Adventure，每个只有一两条片子）。中文排前面，
        // 老人不用先翻过一堆看不懂的英文才找到"喜剧"。
        return raw.sortedWith(
            compareBy<String> { g -> if (g.any { it.code in 0x4E00..0x9FFF }) 0 else 1 }
                .thenBy { it },
        )
    }

    suspend fun search(term: String, startIndex: Int = 0, limit: Int = 60): QueryResult {
        val uid = session.userId ?: return QueryResult()
        return server.items(
            userId = uid,
            parentId = null,
            includeTypes = "Movie,Series",
            recursive = true,
            sortBy = "SortName",
            searchTerm = term,
            startIndex = startIndex,
            limit = limit,
        )
    }
}
