package com.remby.tv.data

import java.util.Calendar
import java.util.Locale

/**
 * 媒体库的筛选条件。
 *
 * 每一项对应一个 Emby 查询参数，空值就不发。**这个面板对不认识的参数是静默忽略**，
 * 发错了不报错、只是"筛了没反应"，所以每个参数都得先验过再用
 * （实测：Genres / GenreIds / Years / MinPremiereDate / MaxPremiereDate /
 *  AudioLanguages / OfficialRatings / Studios 有效；
 *  ProductionLocations、Countries 无效 —— 所以没有"国家"这一项）。
 *
 * ## 多选的坑：两个参数的分隔符是**反的**
 *
 * 同一台面板实测（电影库，23679 部）：
 * ```
 * Genres=动作                 4939
 * Genres=动作|喜剧            10366   ← | 是"或"，能用
 * Genres=动作,喜剧                0   ← , 是"与"，几乎必然 0 条
 *
 * AudioLanguages=chi          1797
 * AudioLanguages=eng          3046
 * AudioLanguages=chi,eng      4202   ← , 是"或"
 * AudioLanguages=chi|eng         0   ← | 不认
 * ```
 * 所以类型用 `|`、语言用 `,`，不能统一。写错的表现是"筛完一条都没有"，
 * 不报错，很难看出来 —— 改这里之前先按上面那张表复测一遍。
 */
data class LibraryFilter(
    /** "" | "IsUnplayed" | "IsPlayed"。多选没有意义（没看过 + 看过 = 全部） */
    val played: String = "",
    /** 类型名，如"喜剧"。多选，之间是**或** */
    val genres: Set<String> = emptySet(),
    /** 发布年份，0 = 不限 */
    val year: Int = 0,
    /** 只看这年之前的（"更早"），0 = 不限。用 MaxPremiereDate 表达 */
    val beforeYear: Int = 0,
    /** 最近 N 个月，>0 时优先于 [year]。用来补"发布年月"里"月"这一维 */
    val recentMonths: Int = 0,
    /** 音轨语言代码，如 "chi"。多选，之间是**或** */
    val languages: Set<String> = emptySet(),
) {
    val active: Boolean
        get() = played.isNotEmpty() || genres.isNotEmpty() || year != 0 ||
            beforeYear > 0 || recentMonths > 0 || languages.isNotEmpty()

    /** 缓存 key 用。顺序固定，同样的条件永远得到同样的 key。 */
    fun key(): String = "$played|${genres.sorted().joinToString(",")}|$year|" +
        "$beforeYear|$recentMonths|${languages.sorted().joinToString(",")}"

    /** 转成 Emby 的查询参数 */
    fun params(now: Calendar = Calendar.getInstance()): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        if (played.isNotEmpty()) m["Filters"] = played
        // 分隔符：类型用 |（或），语言用 ,（或）—— 见类注释里的实测表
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
                // 上限写 12-31 而不是次年 1-1：Emby 的 MaxPremiereDate 是**闭区间**，
                // 写次年 1-1 会把次年元旦首播的片子也带进来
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

    // ------------------------------------------------------------ 持久化

    /**
     * 存进 SharedPreferences 用。给"每个媒体库的默认筛选"。
     *
     * 字段用 `~` 隔开、集合内部用 `,` —— 类型名和语言代码里都不会出现这两个字符。
     * 解析失败一律当"没有默认值"，不要因为一条脏数据让首页打不开。
     */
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
