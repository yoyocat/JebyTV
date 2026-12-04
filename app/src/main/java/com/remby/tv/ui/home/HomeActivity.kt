package com.remby.tv.ui.home

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.api.EmbyException
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.QueryResult
import com.remby.tv.data.Repo
import com.remby.tv.data.SourcePicker
import com.remby.tv.ui.common.allowOverflow
import com.remby.tv.ui.common.autoIme
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.showIme
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.toast
import com.remby.tv.ui.common.tvFocusScale
import com.remby.tv.ui.detail.DetailActivity
import com.remby.tv.ui.login.LoginActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 首页。
 *
 * 顶上一排标签是**服务器的媒体库**（`/Users/{id}/Views`）生成的，不是写死的：
 * 这台服务器有 12 个库（电影 / 动漫电影 / 国语剧集 / 纪录片 / 进入二次元！/ ...），
 * 标签条横向滚动。服务商加库、改名，重启应用就能看到。
 *
 * 两条原则：
 *  1. 从详情/播放器返回时**不重新加载**，只把进度数字换掉 —— 列表不"刷一下"，焦点也不会丢。
 *  2. 分类和搜索都分页，滚到快见底时提前取下一页，电视上不会卡一下。
 */
class HomeActivity : Activity() {

    companion object {
        const val EXTRA_CRASH_RESTART = "crash_restart"

        private const val BACK_EXIT_WINDOW = 2200L

        /** 一页 60 条。7 列 × 2 行 ≈ 14 张可见，取 4 页才够滚两屏 */
        private const val PAGE_SIZE = 60
        private const val GRID_SPAN = 7

        /** 过滤掉"可能播不了"之后一屏都填不满时，接着再取一页 */
        private const val MIN_FILL = 14

        private const val SEARCH_DEBOUNCE = 450L

        /**
         * 服务端 SearchTerm 的硬上限。实测 Limit=200、加 ParentId、StartIndex=20
         * 都只能拿到 20 条，连搜"的"这种字也是 20 条。
         * 所以结果正好满 20 条时，得告诉用户"不是你搜完了，是它只给这么多"。
         */
        private const val SEARCH_CAP = 20

        private const val TAB_HOME = "home"
        private const val TAB_SEARCH = "search"
    }

    /** 一个分页列表的全部状态。切走再切回来直接复用，不用重头请求 */
    private class PageState {
        val items = ArrayList<BaseItem>()
        var next = 0
        var total = 0
        var done = false
        var loading = false

        /** 当前在跑的那个请求。重新来过时先取消它，免得旧结果覆盖新结果 */
        var job: Job? = null

        /** 每次重新来过换一个令牌，旧协程收尾时不会把新请求的 loading 抹掉 */
        var token: Any? = null
    }

    /** 往里钻的一层：合集里的片子、剧集里的分集 */
    private data class Drill(
        val id: String,
        val title: String,
        val types: String,
        val recursive: Boolean,
        val sortBy: String,
    )

    /** 网格页当前该显示什么 */
    private data class GridSpec(
        val key: String,
        val parentId: String,
        val types: String,
        val recursive: Boolean,
        val sortBy: String,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var topBar: ViewGroup
    private lateinit var tvGreeting: TextView
    private lateinit var tvSettings: TextView
    private lateinit var rvTabs: RecyclerView
    private lateinit var tvContinueTitle: TextView
    private lateinit var rvContinue: RecyclerView
    private lateinit var rvRecent: RecyclerView
    private lateinit var pageHome: View
    private lateinit var pageSearch: View
    private lateinit var rvGrid: RecyclerView
    private lateinit var rvSearch: RecyclerView
    private lateinit var etSearch: EditText
    private lateinit var tvSearchHint: TextView
    private lateinit var tvStatus: TextView

    private lateinit var tabAdapter: TabAdapter
    private var tabs: List<TabItem> = emptyList()
    private var currentTabIndex = 0
    private val drillStack = ArrayList<Drill>()

    private val pages = HashMap<String, PageState>()
    private val searchState = PageState()
    private var gridKey: String? = null

    private lateinit var continueAdapter: ContinueAdapter
    private lateinit var posterAdapter: PosterAdapter
    private lateinit var gridAdapter: GridAdapter
    private lateinit var searchAdapter: GridAdapter

    private var homeShown = false
    private var homeLoading = false
    private var barDimmed = false
    private var wantGridFocus = false

    private var focusedId: String? = null
    private var lastBackAt = 0L

    private var searchTerm = ""
    private var tabSwitchJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!App.session.isLoggedIn) {
            goLogin()
            return
        }

        setContentView(R.layout.activity_home)
        bindViews()
        setupHome()
        setupGrid()
        setupSearch()
        setupTabs()
        setupToolbarDim()

        // 先用本地存的库列表把标签画出来（开机第一帧就有），再去后台刷
        buildTabs(App.repo.cachedLibraries().orEmpty())
        loadLibrariesFromServer()

        if (intent?.getBooleanExtra(EXTRA_CRASH_RESTART, false) == true) {
            toast("刚才播放出了点问题，已经回到首页")
        }
    }

    /**
     * 从详情/播放器回来走这里。
     *
     * ★ 只要缓存还在就绝不重新请求：老人按返回看到列表"刷一下"会以为自己按错了，
     *   而且重新加载会把焦点重置到第一张卡上。
     */
    override fun onResume() {
        super.onResume()
        if (!App.session.isLoggedIn) return

        val cached = App.repo.cachedHome()
        if (homeShown && cached != null) {
            renderHome(cached, keepFocus = true)
        } else {
            loadHome(force = false)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            // 进了合集/剧集里 → 先退一层
            if (popDrill()) return true
            // 在分类/搜索页 → 回首页，而不是直接退出应用
            if (currentTab.key != TAB_HOME) {
                switchTab(0)
                focusTab(0)
                return true
            }
            val now = System.currentTimeMillis()
            if (now - lastBackAt < BACK_EXIT_WINDOW) {
                finish()
            } else {
                lastBackAt = now
                toast("再按一次返回键退出")
            }
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP && handleUpFromContent()) return true
        return super.onKeyDown(keyCode, event)
    }

    /**
     * 内容区第一行按 ↑ 时，焦点必须回到**当前这一页**的标签上。
     *
     * 交给系统自己找的话，是按几何位置就近取的 —— 在"剧集"页按 ↑ 很可能落到
     * "电影"标签上，焦点一过去页面就被切走了。老人只会觉得"按错了键，东西全变了"。
     */
    private fun handleUpFromContent(): Boolean {
        val f = currentFocus ?: return false
        when {
            drillStack.isNotEmpty() -> {
                if (!isInside(f, rvGrid)) return false
                val pos = rvGrid.getChildAdapterPosition(f)
                if (pos !in 0 until GRID_SPAN) return false
            }

            currentTab.key == TAB_HOME -> {
                // 「最近添加」在「继续观看」下面，从它按 ↑ 应该回到上面那排，不是跳到标签
                val inTopRow = isInside(f, rvContinue) ||
                    (rvContinue.visibility != View.VISIBLE && isInside(f, rvRecent))
                if (!inTopRow) return false
            }

            currentTab.key == TAB_SEARCH -> {
                if (!isInside(f, rvSearch)) return false
                val pos = rvSearch.getChildAdapterPosition(f)
                if (pos !in 0 until GRID_SPAN) return false
                etSearch.requestFocus()
                return true
            }

            else -> {
                if (!isInside(f, rvGrid)) return false
                val pos = rvGrid.getChildAdapterPosition(f)
                if (pos !in 0 until GRID_SPAN) return false
            }
        }
        focusTab(currentTabIndex)
        return true
    }

    // ------------------------------------------------------------ 绑定

    private fun bindViews() {
        topBar = findViewById(R.id.topBar)
        tvGreeting = findViewById(R.id.tvGreeting)
        tvSettings = findViewById(R.id.tvSettings)
        rvTabs = findViewById(R.id.rvTabs)
        tvContinueTitle = findViewById(R.id.tvContinueTitle)
        rvContinue = findViewById(R.id.rvContinue)
        rvRecent = findViewById(R.id.rvRecent)
        pageHome = findViewById(R.id.pageHome)
        pageSearch = findViewById(R.id.pageSearch)
        rvGrid = findViewById(R.id.rvGrid)
        rvSearch = findViewById(R.id.rvSearch)
        etSearch = findViewById(R.id.etSearch)
        tvSearchHint = findViewById(R.id.tvSearchHint)
        tvStatus = findViewById(R.id.tvStatus)
    }

    private fun setupHome() {
        continueAdapter = ContinueAdapter { openItem(it) }
        posterAdapter = PosterAdapter { openItem(it) }

        rvContinue.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvRecent.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvContinue.adapter = continueAdapter
        rvRecent.adapter = posterAdapter
        rvContinue.itemAnimator = null
        rvRecent.itemAnimator = null
        rvContinue.allowOverflow()
        rvRecent.allowOverflow()
    }

    private fun setupGrid() {
        gridAdapter = GridAdapter(
            onClick = { openItem(it) },
            onLoadMore = { loadMoreGrid() },
        )
        rvGrid.layoutManager = GridLayoutManager(this, GRID_SPAN)
        rvGrid.adapter = gridAdapter
        rvGrid.itemAnimator = null
        rvGrid.setHasFixedSize(true)
        rvGrid.allowOverflow()
    }

    private fun setupSearch() {
        searchAdapter = GridAdapter(
            onClick = { openItem(it) },
            onLoadMore = { if (currentTab.key == TAB_SEARCH) loadSearchPage(reset = false) },
        )
        rvSearch.layoutManager = GridLayoutManager(this, GRID_SPAN)
        rvSearch.adapter = searchAdapter
        rvSearch.itemAnimator = null
        rvSearch.setHasFixedSize(true)
        rvSearch.allowOverflow()

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val term = s?.toString()?.trim().orEmpty()
                etSearch.removeCallbacks(searchTick)
                if (term.isEmpty()) {
                    resetSearch()
                    searchAdapter.clear()
                    showStatus("输入片名，拼音也行\n打完字按【返回】收起键盘，再选片")
                    return
                }
                etSearch.postDelayed(searchTick, SEARCH_DEBOUNCE)
            }
        })

        etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_UNSPECIFIED
            ) {
                etSearch.removeCallbacks(searchTick)
                val term = etSearch.text.toString().trim()
                if (term.isNotEmpty()) startSearch(term)
                true
            } else {
                false
            }
        }

        // 遥控器选中搜索框不会自动弹键盘，得自己叫一下
        etSearch.autoIme()
    }

    /** 打字防抖：老人一个字一个字按，每按一下都发请求会白跑十几次 */
    private val searchTick = Runnable {
        val term = etSearch.text.toString().trim()
        if (term.isNotEmpty()) startSearch(term)
    }

    private fun setupTabs() {
        tabAdapter = TabAdapter(
            onFocus = { scheduleTabSync() },
            onClick = { switchTab(it) },
        )
        rvTabs.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvTabs.adapter = tabAdapter
        rvTabs.itemAnimator = null
        rvTabs.isFocusable = false

        tvSettings.tvFocusScale(1.05f)
        tvSettings.setOnClickListener { openSettings() }
    }

    /**
     * 焦点在标签条上移动时同步页面。
     *
     * 必须 post 一帧：焦点回调可能发生在布局过程中，这时候改适配器
     * 会撞上 RecyclerView 的 "Cannot call this method while computing a layout"。
     *
     * 再压 160ms：这台服务器有 12 个库，按住 → 划过 5 个标签就发 5 次请求，
     * 每个请求 60 条带流信息的 JSON。停稳了再取。
     */
    private fun scheduleTabSync() {
        rvTabs.post {
            val f = currentFocus ?: return@post
            val idx = rvTabs.getChildAdapterPosition(f)
            if (idx < 0) return@post
            if (idx == currentTabIndex) {
                tabSwitchJob?.cancel()
                return@post
            }
            tabSwitchJob?.cancel()
            tabSwitchJob = scope.launch {
                delay(160)
                switchTab(idx)
            }
        }
    }

    private fun switchTab(index: Int) {
        if (index !in tabs.indices) return
        tabSwitchJob?.cancel()
        if (index == currentTabIndex && drillStack.isEmpty()) return
        currentTabIndex = index
        drillStack.clear()
        tabAdapter.setSelected(index)
        showCurrentPage()
    }

    private fun focusTab(index: Int) {
        if (index !in tabs.indices) return
        rvTabs.post {
            rvTabs.scrollToPosition(index)
            rvTabs.post {
                val vh = rvTabs.findViewHolderForAdapterPosition(index)
                vh?.itemView?.requestFocus()
            }
        }
    }

    /**
     * 内容区拿到焦点时把顶部工具条淡下去。
     *
     * 不做"整条滑走"：滑走之后焦点在哪儿、怎么回去都会让人发懵。
     * 淡到 42% 既让内容显眼，又一眼能看到"上面还有东西"。
     */
    private fun setupToolbarDim() {
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
            val inBar = newFocus != null && isInside(newFocus, topBar)
            setBarDim(!inBar)
        }
    }

    private fun isInside(v: View, container: View): Boolean {
        var p: ViewParent? = v.parent
        while (p != null) {
            if (p === container) return true
            p = (p as? View)?.parent
        }
        return v === container
    }

    private fun setBarDim(dim: Boolean) {
        if (barDimmed == dim) return
        barDimmed = dim
        topBar.animate().cancel()
        topBar.animate().alpha(if (dim) 0.42f else 1f).setDuration(180L).start()
    }

    // ------------------------------------------------------------ 标签

    private val currentTab: TabItem
        get() = tabs.getOrNull(currentTabIndex) ?: TabItem(TAB_HOME, "首页", null, "")

    private fun buildTabs(libs: List<BaseItem>) {
        val list = ArrayList<TabItem>()
        // 首页和搜索固定在左边 —— 这台服务器有 12 个库，标签条要横向滚，
        // 把搜索甩到最右边等于藏起来了，找不到片子的时候正是最需要它的时候。
        list.add(TabItem(TAB_HOME, "首页", null, ""))
        list.add(TabItem(TAB_SEARCH, "搜索", null, ""))
        for (l in libs) {
            // 设置里勾掉的库不上标签条
            if (App.session.isLibraryHidden(l.id)) continue
            list.add(TabItem("lib:${l.id}", l.name, l.id, typesFor(l.collectionType)))
        }

        val same = list.size == tabs.size && list.indices.all { list[it].key == tabs[it].key }
        if (same) return

        val keepKey = currentTab.key
        tabs = list
        var idx = list.indexOfFirst { it.key == keepKey }
        if (idx < 0) {
            // 当前这一页被藏掉了 —— 退回首页，别留在一个不存在的页面上
            idx = 0
            drillStack.clear()
        }
        currentTabIndex = idx
        tabAdapter.submit(list, idx)
        showCurrentPage()
    }

    /**
     * 库里该取什么类型。实测这个面板每个库都是"纯"的：
     * movies 里 Series 为 0，tvshows 里 Movie 为 0。
     */
    private fun typesFor(collectionType: String?): String = when (collectionType?.lowercase()) {
        "movies" -> "Movie"
        "tvshows" -> "Series"
        "boxsets" -> ""                       // 合集里本身就是 BoxSet，不用筛
        "homevideos" -> "Video,MusicVideo"
        "musicvideos" -> "MusicVideo"
        else -> "Movie,Series,Video"
    }

    private fun loadLibrariesFromServer() {
        scope.launch {
            val libs = try {
                withContext(Dispatchers.IO) { App.repo.libraries(force = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // 拉不到就用本地缓存，不打扰用户
                return@launch
            }
            if (libs.isNotEmpty()) buildTabs(libs)
        }
    }

    // ------------------------------------------------------------ 页面切换

    private fun isHomeTab(): Boolean = drillStack.isEmpty() && currentTab.key == TAB_HOME

    private fun showCurrentPage() {
        val drill = drillStack.lastOrNull()
        tvGreeting.text = drill?.let { "‹ ${it.title}" } ?: greeting()

        if (drill == null) {
            when (currentTab.key) {
                TAB_HOME -> {
                    pageHome.show()
                    pageSearch.hide()
                    rvGrid.hide()
                    hideStatus()
                    App.repo.cachedHome()?.let { renderHome(it, keepFocus = true) }
                    return
                }

                TAB_SEARCH -> {
                    pageHome.hide()
                    rvGrid.hide()
                    pageSearch.show()
                    if (searchAdapter.isEmpty()) {
                        showStatus("输入片名，拼音也行\n打完字按【返回】收起键盘，再选片")
                    } else {
                        hideStatus()
                    }
                    return
                }
            }
        }

        pageHome.hide()
        pageSearch.hide()
        rvGrid.show()
        showGridPage()
    }

    private fun gridSpec(): GridSpec? {
        drillStack.lastOrNull()?.let {
            return GridSpec("drill:${it.id}", it.id, it.types, it.recursive, it.sortBy)
        }
        val tab = tabs.getOrNull(currentTabIndex) ?: return null
        val pid = tab.parentId ?: return null
        return GridSpec("tab:${tab.key}", pid, tab.types, true, "SortName")
    }

    private fun showGridPage() {
        val spec = gridSpec() ?: return
        val st = pages.getOrPut(spec.key) { PageState() }
        val switched = gridKey != spec.key
        gridKey = spec.key

        // 分集列表只写"第 3 集"，不然 31 张卡片的标题全被截成一样
        gridAdapter.nameFormatter = if (spec.types == "Episode") episodeTitle else displayTitle

        if (st.items.isEmpty() && !st.done) {
            gridAdapter.clear()
            if (switched) rvGrid.scrollToPosition(0)
            loadGrid(spec, reset = true)
        } else {
            gridAdapter.submit(st.items)
            if (switched) rvGrid.scrollToPosition(0)
            showGridStatus(st)
            maybeFocusGrid()
        }
    }

    private fun loadMoreGrid() {
        val spec = gridSpec() ?: return
        if (gridKey != spec.key) return
        val st = pages[spec.key] ?: return
        if (st.loading || st.done || st.items.isEmpty()) return
        loadGrid(spec, reset = false)
    }

    private fun loadGrid(spec: GridSpec, reset: Boolean) {
        val st = pages.getOrPut(spec.key) { PageState() }
        loadPages(
            st = st,
            reset = reset,
            fetch = { start ->
                App.repo.browse(
                    parentId = spec.parentId,
                    includeTypes = spec.types,
                    recursive = spec.recursive,
                    sortBy = spec.sortBy,
                    startIndex = start,
                    limit = PAGE_SIZE,
                )
            },
            apply = { added, wasReset ->
                if (gridKey != spec.key) return@loadPages
                if (wasReset) gridAdapter.submit(st.items) else gridAdapter.append(added)
                showGridStatus(st)
                maybeFocusGrid()
            },
            onError = { e ->
                if (gridKey == spec.key) {
                    // 第一页失败要写在屏幕中间；翻页失败别盖住已经看到的内容
                    if (reset) showStatus(friendly(e)) else toast("加载更多失败，稍后再试")
                }
            },
        )
    }

    private fun maybeFocusGrid() {
        if (!wantGridFocus) return
        wantGridFocus = false
        rvGrid.post {
            rvGrid.scrollToPosition(0)
            rvGrid.post {
                val vh = rvGrid.findViewHolderForAdapterPosition(0)
                if (vh != null) vh.itemView.requestFocus() else rvGrid.requestFocus()
            }
        }
    }

    // ------------------------------------------------------------ 钻进合集 / 剧集

    private val displayTitle: (BaseItem) -> String = { it.displayName }

    /** 分集卡片上的标题。多季剧集带上季号，否则"第 3 集"会出现好几次 */
    private val episodeTitle: (BaseItem) -> String = { item ->
        val season = item.parentIndexNumber ?: 0
        val episode = item.indexNumber ?: 0
        when {
            season > 1 && episode > 0 -> "第 $season 季 第 $episode 集"
            episode > 0 -> "第 $episode 集"
            else -> item.name
        }
    }

    private fun openItem(item: BaseItem) {
        when {
            item.type.equals("Series", true) -> pushDrill(
                Drill(item.id, item.name, "Episode", true, "ParentIndexNumber,IndexNumber"),
            )

            isContainer(item) -> pushDrill(
                Drill(item.id, item.name, "", false, "SortName"),
            )

            else -> {
                focusedId = item.id
                App.session.lastItemId = item.id
                startActivity(DetailActivity.intentFor(this, item))
            }
        }
    }

    private fun isContainer(item: BaseItem): Boolean = when (item.type.lowercase()) {
        "boxset", "folder", "collectionfolder" -> true
        else -> false
    }

    private fun pushDrill(drill: Drill) {
        drillStack.add(drill)
        wantGridFocus = true
        showCurrentPage()
    }

    private fun popDrill(): Boolean {
        if (drillStack.isEmpty()) return false
        drillStack.removeAt(drillStack.size - 1)
        wantGridFocus = true
        showCurrentPage()
        return true
    }

    // ------------------------------------------------------------ 搜索

    private fun startSearch(term: String) {
        if (currentTab.key != TAB_SEARCH) return
        searchTerm = term
        searchAdapter.clear()
        tvSearchHint.hide()
        loadSearchPage(reset = true)
    }

    private fun resetSearch() {
        searchState.job?.cancel()
        searchState.loading = false
        searchState.items.clear()
        searchState.next = 0
        searchState.total = 0
        searchState.done = false
        searchTerm = ""
        tvSearchHint.hide()
    }

    private fun loadSearchPage(reset: Boolean) {
        if (currentTab.key != TAB_SEARCH || searchTerm.isEmpty()) return
        loadPages(
            st = searchState,
            reset = reset,
            loadingText = "正在搜索…",
            fetch = { start -> App.repo.search(searchTerm, start, PAGE_SIZE) },
            apply = { added, wasReset ->
                if (currentTab.key != TAB_SEARCH) return@loadPages
                if (wasReset) searchAdapter.submit(searchState.items)
                else searchAdapter.append(added)
                // 正好顶到服务端的 20 条上限 —— 说清楚，别让老人以为"就这些了"
                if (searchState.total >= SEARCH_CAP) tvSearchHint.show() else tvSearchHint.hide()
                if (searchState.items.isEmpty()) {
                    showStatus("没有找到「$searchTerm」")
                } else {
                    hideStatus()
                }
            },
            onError = { e ->
                if (currentTab.key == TAB_SEARCH) {
                    if (reset) showStatus(friendly(e)) else toast("加载更多失败，稍后再试")
                }
            },
        )
    }

    // ------------------------------------------------------------ 分页引擎

    /**
     * 取一页或多页。
     *
     * [reset] = true 表示"重新来过"：取消在跑的请求、清空状态、从第 0 条开始。
     *
     * 过滤"可能播不了"的条目会让每页实际条数变少，所以游标 [PageState.next]
     * 一律按**服务端返回的原始条数**推进，不能按过滤后的条数 —— 否则会重复/跳过。
     */
    private fun loadPages(
        st: PageState,
        reset: Boolean,
        loadingText: String = "正在加载…",
        fetch: suspend (start: Int) -> QueryResult,
        apply: (added: List<BaseItem>, reset: Boolean) -> Unit,
        onError: (Throwable) -> Unit,
    ): Job? {
        if (reset) {
            st.job?.cancel()
            st.items.clear()
            st.next = 0
            st.total = 0
            st.done = false
            showStatus(loadingText)
        } else {
            if (st.loading || st.done) return null
        }

        st.loading = true
        val token = Any()
        st.token = token

        val job = scope.launch {
            val added = ArrayList<BaseItem>()
            try {
                var rounds = 0
                while (true) {
                    val res = withContext(Dispatchers.IO) { fetch(st.next) }
                    val raw = res.items
                    st.total = res.totalRecordCount
                    st.next += raw.size
                    if (raw.isEmpty() || (st.total > 0 && st.next >= st.total)) st.done = true

                    val keep =
                        if (App.session.showAll) raw else raw.filter { SourcePicker.likelyPlayable(it) }
                    st.items.addAll(keep)
                    added.addAll(keep)

                    rounds++
                    if (st.done || st.items.size >= MIN_FILL || rounds >= 3) break
                }
                apply(added, reset)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onError(e)
            } finally {
                if (st.token === token) st.loading = false
            }
        }
        st.job = job
        return job
    }

    /** 注意：这个方法在请求的 apply 里被调用，那时 loading 还没复位，不能拿它判断 */
    private fun showGridStatus(st: PageState) {
        if (st.items.isEmpty()) showStatus("这里还没有能播放的内容") else hideStatus()
    }

    // ------------------------------------------------------------ 首页数据

    private fun loadHome(force: Boolean) {
        if (homeLoading) return
        homeLoading = true
        if (!homeShown) showStatus("正在加载…")

        scope.launch {
            try {
                val data = withContext(Dispatchers.IO) { App.repo.loadHome(force) }
                renderHome(data, keepFocus = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showStatus(friendly(e))
            } finally {
                homeLoading = false
            }
        }
    }

    private fun renderHome(data: Repo.HomeData, keepFocus: Boolean) {
        val hasResume = data.resume.isNotEmpty()

        if (keepFocus) {
            continueAdapter.syncFrom(data.resume)
            // 看完的那张卡被摘掉后焦点会落到 RecyclerView 自己身上，补一张回去
            if (isHomeTab() && currentFocus === rvContinue && data.resume.isNotEmpty()) {
                focusCard(rvContinue, 0)
            }
        } else {
            continueAdapter.submit(data.resume)
            posterAdapter.submit(data.recent)
        }

        if (hasResume) {
            tvContinueTitle.show()
            rvContinue.show()
        } else {
            tvContinueTitle.hide()
            rvContinue.hide()
        }

        if (isHomeTab()) {
            if (data.recent.isEmpty() && !hasResume) {
                showStatus("片库里还没有可以播放的内容")
            } else {
                hideStatus()
            }
        }

        val firstPaint = !homeShown
        homeShown = true
        // 只在首页确实显示着的时候抢焦点，否则会把焦点从分类页拽走
        if (firstPaint && !keepFocus && isHomeTab()) restoreFocus(hasResume)
    }

    private fun restoreFocus(hasResume: Boolean) {
        val target = focusedId ?: App.session.lastItemId
        if (hasResume) {
            val idx = continueIndexOf(target)
            focusCard(rvContinue, if (idx >= 0) idx else 0)
        } else {
            val idx = if (target != null) posterAdapter.indexOfId(target) else -1
            focusCard(rvRecent, if (idx >= 0) idx else 0)
        }
    }

    private fun continueIndexOf(id: String?): Int {
        if (id == null) return -1
        for (i in 0 until continueAdapter.itemCount) {
            if (continueAdapter.itemAt(i)?.id == id) return i
        }
        return -1
    }

    private fun focusCard(rv: RecyclerView, index: Int) {
        if (index < 0 || index >= (rv.adapter?.itemCount ?: 0)) return
        rv.post {
            val lm = rv.layoutManager as? LinearLayoutManager ?: return@post
            lm.scrollToPositionWithOffset(index, 0)
            rv.post {
                val vh = rv.findViewHolderForAdapterPosition(index)
                if (vh != null) {
                    vh.itemView.requestFocus()
                } else {
                    rv.requestFocus()
                }
            }
        }
    }

    private fun showStatus(msg: String) {
        tvStatus.text = msg
        tvStatus.show()
    }

    private fun hideStatus() {
        tvStatus.hide()
    }

    // ------------------------------------------------------------ 跳转

    private fun goLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    // ------------------------------------------------------------ 设置

    private fun openSettings() {
        val showAllLabel = if (App.session.showAll) "隐藏可能播不了的片" else "显示全部影片"
        val hidden = App.session.hiddenLibraryCount
        val tabLabel = if (hidden > 0) "顶部标签（已隐藏 $hidden 个）" else "顶部标签"
        val labels = arrayOf(
            showAllLabel,
            "字幕：${App.session.subtitleModeLabel}",
            tabLabel,
            "设备 ID：${App.session.deviceId}",
            "重新登录",
        )
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("设置")
            .setItems(labels) { dialog, which ->
                dialog.dismiss()
                when (which) {
                    0 -> {
                        App.session.showAll = !App.session.showAll
                        refreshAll()
                    }

                    1 -> {
                        // 自动 → 一直开 → 一直关 → 自动
                        App.session.subtitleMode = (App.session.subtitleMode + 1) % 3
                        toast("字幕：${App.session.subtitleModeLabel}")
                    }

                    2 -> openTabVisibility()

                    3 -> editDeviceId()

                    4 -> {
                        App.session.logout()
                        App.repo.invalidate()
                        goLogin()
                    }
                }
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    /**
     * 勾选要在顶部显示的媒体库。
     *
     * 首页和搜索是固定的，不在这里面 —— 全都不勾也还能用。
     * 勾选只改草稿，按"完成"才落盘，按返回等于什么都没改。
     */
    private fun openTabVisibility() {
        val libs = App.repo.cachedLibraries().orEmpty()
        if (libs.isEmpty()) {
            toast("还没读到媒体库，等一下再试")
            return
        }
        val names = libs.map { it.name }.toTypedArray()
        val draft = BooleanArray(libs.size) { !App.session.isLibraryHidden(libs[it].id) }

        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("勾选要在顶部显示的")
            .setMultiChoiceItems(names, draft) { _, which, isChecked ->
                draft[which] = isChecked
            }
            .setPositiveButton("完成") { _, _ ->
                for (i in libs.indices) {
                    App.session.setLibraryHidden(libs[i].id, !draft[i])
                }
                // 重建标签条；如果当前这一页正好被藏掉，buildTabs 会退回首页
                buildTabs(libs)
                toast("标签已更新")
            }
            .setNeutralButton("全部显示") { _, _ ->
                for (l in libs) App.session.setLibraryHidden(l.id, false)
                buildTabs(libs)
                toast("已恢复全部标签")
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 改了"显示全部"或设备 id：缓存全部作废，媒体库也重新拉一次 */
    private fun refreshAll() {
        pages.clear()
        gridKey = null
        gridAdapter.clear()
        resetSearch()
        searchAdapter.clear()
        homeShown = false
        loadHome(force = true)
        showCurrentPage()
        loadLibrariesFromServer()
    }

    private fun editDeviceId() {
        val input = EditText(this).apply {
            setText(App.session.deviceId)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(0xFFEDEDED.toInt())
            setPadding(48, 24, 48, 24)
            setSelection(text.length)
            autoIme()
        }
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("设备 ID（必须已在面板授权）")
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                val v = input.text.toString().trim()
                if (v.isNotEmpty()) {
                    App.session.deviceId = v
                    App.repo.invalidate()
                    toast("设备 ID 已保存")
                    refreshAll()
                }
            }
            .setNegativeButton("取消", null)
            .create()

        // 对话框的窗口是 show() 之后才存在的，键盘只能那时候要
        dialog.setOnShowListener {
            input.requestFocus()
            input.showIme(280L)
        }
        dialog.show()
    }

    // ------------------------------------------------------------ 杂项

    private fun greeting(): String {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return when {
            hour < 6 -> "夜深了"
            hour < 12 -> "早上好"
            hour < 18 -> "下午好"
            else -> "晚上好"
        }
    }

    private fun friendly(e: Throwable): String = when {
        e is EmbyException && e.isDeviceRejected ->
            "这台电视还没开通播放权限\n（设备 ID：${App.session.deviceId}）\n请把这个 ID 发给服务商"

        e is EmbyException -> e.message ?: "服务器返回了错误"
        e is java.net.SocketTimeoutException -> "网络有点慢，连不上服务器"
        e is java.net.UnknownHostException -> "找不到服务器，检查一下网络"
        else -> "加载失败：${e.message ?: e.javaClass.simpleName}"
    }
}
