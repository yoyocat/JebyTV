package com.remby.tv.subs

import android.util.Log
import com.remby.tv.App
import com.remby.tv.api.model.BaseItem
import com.remby.tv.data.LangPrefs
import com.remby.tv.data.SourcePicker
import com.remby.tv.data.SubtitlePolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object SubtitleFetcher {

    private const val TAG = "JebyTV"
    private const val MIN_SCORE = 0.45
    private const val MAX_TRIES = 3

    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val seriesImdb = ConcurrentHashMap<String, String>()

    private val cache: SubtitleCache by lazy {
        SubtitleCache(File(App.instance.cacheDir, "subs"))
    }

    fun prefetch(item: BaseItem, scope: CoroutineScope) {
        if (!App.session.subtitleOnline) return
        val key = item.id + "|" + App.subtitleLang
        if (!inFlight.add(key)) return
        scope.launch {
            try {
                ensure(item)
            } finally {
                inFlight.remove(key)
            }
        }
    }

    fun hit(itemId: String, lang: String): SubtitleCache.Entry? = cache.hit(itemId, lang)

    fun sizeBytes(): Long = cache.sizeBytes()

    fun clear() = cache.clear()

    suspend fun ensure(item: BaseItem): File? = withContext(Dispatchers.IO) {
        runCatching { fetch(item) }
            .onFailure { Log.w(TAG, "subs: error ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()
    }

    private suspend fun fetch(item: BaseItem): File? {
        val session = App.session
        if (!session.subtitleOnline) return null
        val lang = App.subtitleLang
        if (lang.isEmpty() || lang == LangPrefs.NONE) return null
        if (session.subtitleMode == 2) return null
        if (!item.isPlayableType) return null

        val src = SourcePicker.pick(
            sources = item.mediaSources,
            runtimeTicks = item.runTimeTicks ?: 0L,
            linkMbps = App.linkMbps,
            policy = App.sourcePreset.policy,
        ) ?: return null

        val hasTrack = SourcePicker.subtitleStreams(src).any { LangPrefs.matchesStream(it, lang) }
        val audioLang = SourcePicker.preferredAudioStream(src, App.audioLang)?.language
        if (!SubtitlePolicy.needsRemote(audioLang, lang, hasTrack)) {
            Log.i(TAG, "subs: skip no-audio-match audio=$audioLang want=$lang")
            return null
        }

        cache.hit(item.id, lang)?.let { return it.file }
        if (cache.missFresh(item.id, lang)) {
            Log.i(TAG, "subs: skip recent miss")
            return null
        }

        val providers = providers(lang)
        if (providers.isEmpty()) {
            Log.i(TAG, "subs: skip no provider (key missing)")
            return null
        }

        val query = buildQuery(item, src, lang)
        Log.i(
            TAG,
            "subs: search imdb=${query.imdbId ?: query.tmdbId ?: "name"} " +
                "lang=$lang s=${query.season} e=${query.episode}",
        )

        val found = ArrayList<SubtitleCandidate>(16)
        for (p in providers) {
            val list = runCatching { p.search(query) }.getOrDefault(emptyList())
            Log.i(TAG, "subs: ${p.id} returned ${list.size}")
            found.addAll(list)
        }
        if (found.isEmpty()) {
            cache.markMiss(item.id, lang)
            Log.i(TAG, "subs: miss (0 candidates)")
            return null
        }

        val ranked = SubtitleRanker.rank(query.localFileName, item.name, found)
        val best = ranked.first()
        if (best.score < MIN_SCORE && ranked.size > 1) {
            cache.markMiss(item.id, lang)
            Log.i(TAG, "subs: skip low score ${fmt(best.score)} ${best.releaseName}")
            return null
        }

        val ordered = ranked.sortedBy { if (it.releaseComparable) 0 else 1 }
        for (candidate in ordered.take(MAX_TRIES)) {
            val provider = providers.firstOrNull { it.id == candidate.provider } ?: continue
            val raw = runCatching { provider.download(candidate) }.getOrNull() ?: continue
            val payload = SubtitleText.unwrap(raw, SubtitleRanker.extOf(candidate)) ?: continue
            cache.save(item.id, lang, payload.ext, payload.bytes, meta(candidate, payload))
            Log.i(TAG, "subs: hit score=${fmt(candidate.score)} ${candidate.releaseName}")
            return cache.hit(item.id, lang)?.file
        }

        cache.markMiss(item.id, lang)
        Log.i(TAG, "subs: miss (download failed)")
        return null
    }

    private fun providers(lang: String): List<SubtitleProvider> {
        val session = App.session
        val list = ArrayList<SubtitleProvider>(2)
        if (session.subdlKey.isNotBlank()) list.add(SubdlProvider(session.subdlKey))
        if (LangPrefs.isChinese(lang) && session.assrtToken.isNotBlank()) {
            list.add(AssrtProvider(session.assrtToken))
        }
        return list
    }

    private suspend fun buildQuery(item: BaseItem, src: com.remby.tv.api.model.MediaSource, lang: String): SubtitleQuery {
        val episode = item.isEpisode
        return SubtitleQuery(
            itemId = item.id,
            imdbId = item.providerId("Imdb") ?: seriesId(item),
            tmdbId = item.providerId("Tmdb"),
            name = item.name,
            year = item.productionYear,
            season = if (episode) item.parentIndexNumber else null,
            episode = if (episode) item.indexNumber else null,
            languages = listOfNotNull(SUBDL_LANGS[lang]),
            localFileName = src.path?.substringAfterLast('/')?.substringAfterLast('\\'),
        )
    }

    private suspend fun seriesId(item: BaseItem): String? {
        if (!item.isEpisode) return null
        val sid = item.seriesId?.takeIf { it.isNotBlank() } ?: return null
        seriesImdb[sid]?.let { return it.ifEmpty { null } }
        val series = runCatching { App.repo.loadItem(sid) }.getOrNull()
        val imdb = series?.providerId("Imdb").orEmpty()
        seriesImdb[sid] = imdb
        return imdb.ifEmpty { null }
    }

    private fun meta(c: SubtitleCandidate, p: SubtitleText.Payload): String =
        """{"provider":"${esc(c.provider)}","release":"${esc(c.releaseName)}",""" +
            """"score":${fmt(c.score)},"ext":"${p.ext}","at":${System.currentTimeMillis()}}"""

    private fun esc(v: String): String = v.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun fmt(v: Double): String = "%.2f".format(v)

    private val SUBDL_LANGS = mapOf(
        "zh" to "ZH",
        "en" to "EN",
        "ja" to "JA",
        "ko" to "KO",
        "fr" to "FR",
        "de" to "DE",
        "es" to "ES",
        "it" to "IT",
        "pt" to "PT",
        "ru" to "RU",
    )
}
