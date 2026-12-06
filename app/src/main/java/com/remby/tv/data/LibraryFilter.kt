package com.remby.tv.data

import java.util.Calendar
import java.util.Locale

data class LibraryFilter(
    val played: String = "",
    val genres: Set<String> = emptySet(),
    val year: Int = 0,
    val beforeYear: Int = 0,
    val recentMonths: Int = 0,
    val languages: Set<String> = emptySet(),
) {
    val active: Boolean
        get() = played.isNotEmpty() || genres.isNotEmpty() || year != 0 ||
            beforeYear > 0 || recentMonths > 0 || languages.isNotEmpty()

    fun key(): String = "$played|${genres.sorted().joinToString(",")}|$year|" +
        "$beforeYear|$recentMonths|${languages.sorted().joinToString(",")}"

    fun params(now: Calendar = Calendar.getInstance()): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        if (played.isNotEmpty()) m["Filters"] = played
        if (genres.isNotEmpty()) m["Genres"] = genres.sorted().joinToString("|")
        if (languages.isNotEmpty()) m["AudioLanguages"] = languages.sorted().joinToString(",")
        when {
            recentMonths > 0 -> {
                val from = now.clone() as Calendar
                from.add(Calendar.MONTH, -recentMonths)
                m["MinPremiereDate"] = date(from)
            }
            year > 0 -> {
                m["MinPremiereDate"] = "$year-01-01"
                m["MaxPremiereDate"] = "$year-12-31"
            }
            beforeYear > 0 -> m["MaxPremiereDate"] = "${beforeYear}-01-01"
        }
        return m
    }

    private fun date(c: Calendar): String = String.format(
        Locale.US, "%04d-%02d-%02d",
        c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
    )

    fun encode(): String = listOf(
        played,
        genres.sorted().joinToString(","),
        languages.sorted().joinToString(","),
        year.toString(),
        beforeYear.toString(),
        recentMonths.toString(),
    ).joinToString("~")

    companion object {
        val NONE = LibraryFilter()

        fun decode(raw: String?): LibraryFilter? {
            if (raw.isNullOrBlank()) return null
            val p = raw.split('~')
            if (p.size < 6) return null
            fun set(s: String): Set<String> =
                s.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            return runCatching {
                LibraryFilter(
                    played = p[0],
                    genres = set(p[1]),
                    languages = set(p[2]),
                    year = p[3].toInt(),
                    beforeYear = p[4].toInt(),
                    recentMonths = p[5].toInt(),
                )
            }.getOrNull()
        }
    }
}
