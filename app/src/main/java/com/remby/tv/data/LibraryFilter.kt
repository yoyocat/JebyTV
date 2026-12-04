package com.remby.tv.data

import java.util.Calendar
import java.util.Locale

/**
 * 媒体库的筛选条件。
 *
 * 每一项对应一个 Emby 查询参数，空值就不发。**这个面板对不认识的参数是静默忽略**，
 * 发错了不报错、只是"筛了没反应"，所以每个参数都得先在 tools/probe3.py 里验过再用
 * （实测：Genres / GenreIds / Years / MinPremiereDate / MaxPremiereDate /
 *  AudioLanguages / OfficialRatings / Studios 有效；
 *  ProductionLocations、Countries 无效 —— 所以没有"国家"这一项）。
 *
 * 注意 Genres 传多个是用**与**拼的（喜剧,动作 → 0 条），所以类型只能单选。
 */
data class LibraryFilter(
    /** "" | "IsUnplayed" | "IsPlayed" */
    val played: String = "",
    /** 类型名，如"喜剧"。单选。 */
    val genre: String = "",
    /** 发布年份，0 = 不限 */
    val year: Int = 0,
    /** 只看这年之前的（"更早"），0 = 不限。用 MaxPremiereDate 表达 */
    val beforeYear: Int = 0,
    /** 最近 N 个月，>0 时优先于 [year]。用来补"发布年月"里"月"这一维 */
    val recentMonths: Int = 0,
    /** 音轨语言代码，如 "chi"。Emby 按**音轨**语言筛，不是影片语种 */
    val language: String = "",
) {
    val active: Boolean
        get() = played.isNotEmpty() || genre.isNotEmpty() || year != 0 ||
            beforeYear > 0 || recentMonths > 0 || language.isNotEmpty()

    /** 缓存 key 用。顺序固定，同样的条件永远得到同样的 key。 */
    fun key(): String = "$played|$genre|$year|$beforeYear|$recentMonths|$language"

    /** 转成 Emby 的查询参数 */
    fun params(now: Calendar = Calendar.getInstance()): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        if (played.isNotEmpty()) m["Filters"] = played
        if (genre.isNotEmpty()) m["Genres"] = genre
        if (language.isNotEmpty()) m["AudioLanguages"] = language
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
}
