package com.remby.tv.data

import android.os.SystemClock
import com.remby.tv.App
import com.remby.tv.api.server.MediaServer
import com.remby.tv.api.server.MediaServerFactory
import com.remby.tv.api.server.ServerProfile
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.MediaSource
import com.remby.tv.api.model.QueryResult
import com.remby.tv.api.model.UserData
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

class Repo(private val session: Session) {

    private companion object {
        const val TAG = "JebyTV"
        const val LOCAL_TRUST_MS = 30_000L
        const val ITEM_CACHE_MAX = 8
        const val EPISODE_LIMIT = 500
        const val EPISODE_CACHE_MAX = 3
        const val RESUME_MAX = 20
        const val RESUME_FETCH = 24
    }

    @Volatile
    private var cached: MediaServer? = null

    private fun ensure(): MediaServer = synchronized(this) {
        val c = cached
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

    val server: MediaServer get() = ensure()

    fun invalidate() = synchronized(this) {
        cached = null
        homeCache = null
        homeAt = 0L
        libCache = null
        itemCache.clear()
        episodeCache.clear()
        detailEpisode.clear()
        localPositions.clear()
        App.clearLink()
    }

    data class HomeData(
        val resume: List<BaseItem>,
        val recent: List<BaseItem>,
    )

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

        val (resumeResult, recentResult) = coroutineScope {
            val r = async { runCatching { api.resume(uid, RESUME_FETCH) } }
            val l = async { runCatching { api.latest(uid, 60) } }
            r.await() to l.await()
        }
        val resume = resumeResult.getOrElse {
            android.util.Log.w(TAG, "loadHome resume 失败: ${it.javaClass.simpleName}: ${it.message}")
            emptyList()
        }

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
                .filter { it.userData?.played != true }
                .filter { showAll || SourcePicker.likelyPlayable(it) }
                .filterNot { session.isResumeHidden(it.id) }
                .take(RESUME_MAX),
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

    fun hideResume(itemId: String): HomeData? {
        if (itemId.isEmpty()) return homeCache
        session.hideResume(itemId)
        val c = homeCache ?: return null
        homeCache = c.copy(resume = c.resume.filterNot { it.id == itemId })
        return homeCache
    }

    fun applyLocalProgress(itemId: String, positionTicks: Long) {
        if (positionTicks <= 0L) return
        if (session.isResumeHidden(itemId)) session.unhideResume(itemId)
        patchEpisodeCache(itemId, positionTicks)
        val c = homeCache ?: return
        val idx = c.resume.indexOfFirst { it.id == itemId }
        if (idx < 0) {
            val item = knownItem(itemId) ?: return
            val entry = item.copy(
                userData = (item.userData ?: UserData()).copy(playbackPositionTicks = positionTicks),
            )
            homeCache = c.copy(resume = (listOf(entry) + c.resume).take(RESUME_MAX))
            return
        }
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

    private fun patchEpisodeCache(itemId: String, positionTicks: Long) {
        episodeCache.keys.toList().forEach { sid ->
            val list = episodeCache[sid] ?: return@forEach
            val idx = list.indexOfFirst { it.id == itemId }
            if (idx < 0) return@forEach
            val old = list[idx]
            val updated = ArrayList(list)
            updated[idx] = old.copy(
                userData = (old.userData ?: UserData()).copy(playbackPositionTicks = positionTicks),
            )
            episodeCache[sid] = updated
        }
    }

    private fun knownItem(itemId: String): BaseItem? {
        itemCache[itemId]?.let { return it }
        episodeCache.values.forEach { list ->
            list.firstOrNull { it.id == itemId }?.let { return it }
        }
        return null
    }

    private class LocalPlay(val ticks: Long, val durationTicks: Long, val at: Long)

    private val localPositions = ConcurrentHashMap<String, LocalPlay>()

    fun rememberPosition(itemId: String, positionTicks: Long, durationTicks: Long = 0L) {
        if (itemId.isEmpty()) return
        val keep = durationTicks.takeIf { it > 0L }
            ?: localPositions[itemId]?.durationTicks
            ?: 0L
        localPositions[itemId] = LocalPlay(
            ticks = positionTicks.coerceAtLeast(0L),
            durationTicks = keep,
            at = SystemClock.elapsedRealtime(),
        )
    }

    fun localPlayback(itemId: String): Pair<Long, Long>? {
        val p = localPositions[itemId] ?: return null
        if (SystemClock.elapsedRealtime() - p.at > LOCAL_TRUST_MS) return null
        return p.ticks to p.durationTicks
    }

    fun localPosition(itemId: String): Long? = localPlayback(itemId)?.first

    private val detailEpisode = ConcurrentHashMap<String, String>()

    fun setDetailEpisode(seriesKey: String?, episodeId: String) {
        if (seriesKey.isNullOrEmpty() || episodeId.isEmpty()) return
        detailEpisode[seriesKey] = episodeId
    }

    fun detailEpisode(seriesKey: String?): String? {
        if (seriesKey.isNullOrEmpty()) return null
        return detailEpisode[seriesKey]
    }

    private val itemCache = ConcurrentHashMap<String, BaseItem>()

    private val episodeCache = ConcurrentHashMap<String, List<BaseItem>>()

    fun cachedEpisodes(seriesId: String?): List<BaseItem>? {
        if (seriesId.isNullOrEmpty()) return null
        return episodeCache[seriesId]
    }

    suspend fun episodes(seriesId: String?): List<BaseItem> {
        if (seriesId.isNullOrEmpty()) return emptyList()
        episodeCache[seriesId]?.let { return it }
        val uid = session.userId ?: return emptyList()
        val list = server.items(
            userId = uid,
            parentId = seriesId,
            includeTypes = "Episode",
            recursive = true,
            sortBy = "ParentIndexNumber,IndexNumber",
            limit = EPISODE_LIMIT,
        ).items.filter { it.isEpisode }
        if (list.isNotEmpty()) {
            if (episodeCache.size >= EPISODE_CACHE_MAX) episodeCache.clear()
            episodeCache[seriesId] = list
        }
        return list
    }

    fun cachedItem(itemId: String): BaseItem? = itemCache[itemId]

    fun invalidateItem(itemId: String) {
        itemCache.remove(itemId)
    }

    fun patchSources(itemId: String, sources: List<MediaSource>) {
        val cached = itemCache[itemId] ?: return
        itemCache[itemId] = cached.copy(mediaSources = sources)
    }

    suspend fun loadItem(itemId: String): BaseItem {
        val uid = session.userId ?: throw IllegalStateException("loadItem before sign-in")
        val item = server.item(uid, itemId)
        if (itemCache.size >= ITEM_CACHE_MAX) itemCache.clear()
        itemCache[itemId] = item
        return item
    }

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
        val list = all.filter { playableCollection(it.collectionType) }
        libCache = list
        session.librariesRaw = list.joinToString("\n") { "${it.id}\t${it.name}\t${it.collectionType ?: ""}" }
        return list
    }

    private fun playableCollection(type: String?): Boolean = when (type?.lowercase()) {
        "music", "books", "audiobooks", "podcasts", "photos", "playlists", "livetv" -> false
        else -> true
    }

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

    suspend fun genres(parentId: String): List<String> {
        val uid = session.userId ?: return emptyList()
        val raw = server.genres(uid, parentId)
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
