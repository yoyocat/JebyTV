package com.remby.tv.ui.home

import com.remby.tv.api.model.BaseItem
import kotlinx.coroutines.Job

/**
 * 一个分页列表的全部状态。切走再切回来直接复用，不用重头请求。
 *
 * 以前它是 HomeActivity 的私有嵌套类、和缓存一起挂在 Activity 实例上 ——
 * 结果 Activity 一被回收（这台电视 heap 只有 128MB，开发者选项里还可能开着
 * "不保留活动"），缓存就跟着没了，返回时整个列表重拉一遍、闪一下"正在加载…"。
 */
internal class PageState {
    val items = ArrayList<BaseItem>()

    /** 已经收进来的 id，用来给服务端重复返回的分页去重 */
    val ids = HashSet<String>()
    var next = 0
    var total = 0
    var done = false
    var loading = false

    /** 当前在跑的那个请求。重新来过时先取消它，免得旧结果覆盖新结果 */
    var job: Job? = null

    /** 每次重新来过换一个令牌，旧协程收尾时不会把新请求的 loading 抹掉 */
    var token: Any? = null

    /**
     * 这一页滚到哪儿了：第一个可见条目的位置，以及它相对内容区顶边被滚上去多少像素。
     *
     * 不记的话，"退回来"只能靠把焦点卡片滚到屏幕中间来收场 ——
     * 用户明明是从第 3 排点进去的，回来却变成第 3 排居中，整页都错位了。
     *
     * 存"位置 + 偏移"而不是绝对像素高度：卡片尺寸跟着显示档位变
     * （[com.remby.tv.ui.common.displayProfile] 的 scale），换一台电视就对不上了。
     * [NO_POSITION] 表示还没记过，下次显示时从头开始。
     */
    var scrollFirst = NO_POSITION
    var scrollOffset = 0

    /**
     * 用户最后**点开**的是这一页上的哪一张卡。
     *
     * 和 `navFocus` 的区别在于它是"事实"而不是"推断"：这里是在 [openItem] 那一刻
     * 写下来的，不经过焦点事件，所以返回的路上谁也改不掉它。
     *
     * `navFocus` 是全局焦点监听推出来的 —— 内容刷新、焦点临时被按到别的卡上，
     * 它都会被改写；一旦改了，返回时焦点就落到"别的卡"上，而用户明明点的是这张。
     */
    var openedId: String? = null

    companion object {
        /** 和 `RecyclerView.NO_POSITION` 同值。这里不 import 那个类：一个常量不值得 */
        const val NO_POSITION = -1
    }
}

/**
 * 分页缓存的**进程级**持有者。
 *
 * 放进程里而不是 Activity 里，是为了让 Activity 被系统回收重建之后列表还在：
 * 返回详情页时不用重拉、不用闪"正在加载…"。
 *
 * 滚动位置也记在这一页上（[PageState.scrollFirst]），因为 RecyclerView 自己
 * 存的那份救不了"钻进剧集再退回来"—— 那中间没有 Activity 重建，
 * 而钻进去时网格被清空并 `scrollToPosition(0)`，位置就没了。
 *
 * **必须有上限**：每钻一次剧集/合集就多一份 PageState，每份几十到几百条
 * BaseItem（还带着 MediaStreams 和简介），逛一晚上能堆出几十 MB。
 * `accessOrder = true`：常用的留着，先淘汰最久没碰过的。
 */
internal object PageStore {

    /**
     * 最多留几份。12 个库各一份 + 当前正在看的合集/剧集，再留一点余量；
     * 超了就先把 drill 淘汰掉（见 [trim]）。
     */
    private const val MAX_PAGES = 14

    private val pages = object : LinkedHashMap<String, PageState>(16, 0.75f, true) {}

    fun get(key: String): PageState? = pages[key]

    /**
     * 取（必要时新建）一页的状态，顺手把缓存裁到上限。
     *
     * @param keepKey 正在显示的那一页，淘汰时绕开它
     */
    fun pageFor(key: String, keepKey: String?): PageState {
        pages[key]?.let { return it }
        val st = PageState()
        pages[key] = st
        trim(keepKey)
        return st
    }

    fun dropWhere(predicate: (String) -> Boolean) {
        for (k in pages.keys.toList()) {
            if (predicate(k)) pages.remove(k)?.job?.cancel()
        }
    }

    fun clear() {
        // 旧请求必须真的取消：只 clear() 的话，同 key 的新 PageState 建好后，
        // 旧协程回来一看 key 又对上了，会把按旧设置取到的列表 submit 进来
        pages.values.forEach { it.job?.cancel() }
        pages.clear()
    }

    /**
     * 新 Activity 接手缓存时调用。
     *
     * 旧 Activity 的 `scope` 已经在 onDestroy 里 cancel 了，那些 Job 都是死的，
     * 但 `loading` / `token` 可能停在半路上 —— 不清掉的话新的 `loadPages`
     * 会因为 `st.loading == true` 直接返回，网格永远是空的。
     */
    fun resetTransient() {
        for (st in pages.values) {
            st.job = null
            st.loading = false
            st.token = null
        }
    }

    /**
     * 缓存超上限时淘汰。先扔 drill（一部剧一份，最容易堆），
     * 正在看的这一页和标签页尽量留着。
     */
    private fun trim(keepKey: String?) {
        if (pages.size <= MAX_PAGES) return
        for (k in pages.keys.toList()) {
            if (pages.size <= MAX_PAGES) return
            if (k == keepKey || !k.startsWith("drill:")) continue
            pages.remove(k)?.job?.cancel()
        }
        for (k in pages.keys.toList()) {
            if (pages.size <= MAX_PAGES) return
            if (k == keepKey) continue
            pages.remove(k)?.job?.cancel()
        }
    }
}
