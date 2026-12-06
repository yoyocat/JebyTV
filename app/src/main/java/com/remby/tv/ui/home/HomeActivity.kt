package com.remby.tv.ui.home

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.api.EmbyException
import com.remby.tv.player.Diagnostics
import com.remby.tv.api.model.BaseItem
import com.remby.tv.api.model.QueryResult
import com.remby.tv.data.CodecLabel
import com.remby.tv.data.LibraryFilter
import com.remby.tv.data.Repo
import com.remby.tv.data.SourcePicker
import com.remby.tv.data.TabOrder
import com.remby.tv.net.LanBridge
import com.remby.tv.settings.LayoutPreset
import com.remby.tv.settings.PosterPreset
import com.remby.tv.settings.SourcePreset
import com.remby.tv.ui.common.allowOverflow
import com.remby.tv.ui.common.autoIme
import com.remby.tv.ui.common.displayProfile
import com.remby.tv.ui.common.doOnceAfterLayout
import com.remby.tv.ui.common.dp
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.qrBitmap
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
 * 标签条横向滚动。服务商加库、改名，下次拉媒体库列表就能看到。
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

        // ---- 导航状态存档。整个快照塞进一个 key，见 [NavSnapshot] ----
        private const val SS_NAV = "ui.nav"

        private const val TAG = "RembyTV"

        /**
         * 焦点停在媒体库标签上多久才真的切过去（见 scheduleTabSync）。
         * 2 秒太久了，等得人以为没反应；700ms 已经够挡住"一路划过去"的连按。
         */
        private const val TAB_DWELL_MS = 700L

        /**
         * 按过 ←/→ 之后多久之内的焦点变化，才算"用户在挑标签"。
         *
         * 只为了排除"焦点被系统丢到标签条上"那种被动变化。真正的按键 → 焦点
         * 变化是同一帧或下一帧发生的，500ms 绰绰有余；给太长反而会把
         * 一次误落的焦点也算进去。
         */
        private const val TAB_MOVE_WINDOW_MS = 500L

        /** 标签条让位/归位的滑动时长。和它自己淡入淡出用同一个值，看着是一个动作 */
        private const val BAR_ANIM_MS = 140L
    }

    /**
     * 低密度 4K 会自动增加列数；COMPACT 预设下恒为 7。
     *
     * lazy 而不是 get()：方向键每按一次都会读它，而每次求值要走
     * SharedPreferences + DisplayProfile 解析。档位只有 recreate() 才会变。
     */
    private val gridSpan: Int by lazy { displayProfile().gridSpan }

    /**
     * 往里钻的一层：合集里的片子、剧集里的分集。
     *
     * [anchorId] / [anchorSlot] 是"点进这一层时点的那张卡"和它在哪一排。
     * 返回上一层时焦点要回到它身上 —— 一部剧几十集、一个库几百部，
     * 退回第一张等于让老人从头再找一遍。
     *
     * 存槽位而不是"回来的时候猜"：首页那两排和网格都是焦点目标，
     * 光有 id 不知道往哪个列表里找。
     */
    private data class Drill(
        val id: String,
        val title: String,
        val types: String,
        val recursive: Boolean,
        val sortBy: String,
        val anchorId: String = "",
        val anchorSlot: Slot? = null,
    )

    /**
     * 焦点是怎么进到标签条上的。
     *
     * 以前这是两个字段（一个时间戳 + 一个布尔）：
     *  - 按 ←/→ = 用户真的在挑标签，要跟着切页面；
     *  - 我们自己摆进去的（按 ↑、切完标签还回去）= 别切页面；
     *  - 剩下的都是系统丢过去的（网格清空重建、被点的海报随首页一起 hide、
     *    弹窗刚关掉……）= 既别切页面，还得把焦点送回内容区。
     *
     * 三种情况互斥，所以用一个三态表达，而不是两个能组合出无效状态的布尔。
     */
    private sealed interface TabInput {
        /** 焦点不在标签条上，或者状态已经用掉了 */
        data object None : TabInput

        /** 用户在标签条上按了 ←/→，[at] 是那一刻的 elapsedRealtime */
        data class Picking(val at: Long) : TabInput

        /** 焦点是我们自己摆进标签条的，不是用户走过来的 */
        data object PlacedByUs : TabInput
    }

    /**
     * 导航状态的可序列化快照 —— `onSaveInstanceState` 里唯一的那个对象。
     *
     * 只放"重建之后靠它才能接着走"的东西，**不放数据**：分页缓存一页 60 条、
     * 带简介和媒体流，塞进 Bundle 会撞上 Binder 的 1MB 事务上限。
     */
    private data class NavSnapshot(
        val tabKey: String,
        val levels: List<Drill>,
        val focus: FocusTarget?,
        val searchTerm: String,
        val sort: Map<String, Int>,
        val filter: Map<String, LibraryFilter>,
    ) {
        fun toBundle(): Bundle = Bundle().apply {
            putString(K_TAB, tabKey)
            putParcelableArrayList(
                K_LEVELS,
                ArrayList(
                    levels.map { d ->
                        Bundle().apply {
                            putString(K_ID, d.id)
                            putString(K_TITLE, d.title)
                            putString(K_TYPES, d.types)
                            putBoolean(K_RECURSIVE, d.recursive)
                            putString(K_SORT_BY, d.sortBy)
                            putString(K_ANCHOR, d.anchorId)
                            putString(K_ANCHOR_SLOT, d.anchorSlot?.name)
                        }
                    },
                ),
            )
            focus?.let {
                putString(K_FOCUS_SLOT, it.slot.name)
                putString(K_FOCUS_ID, it.itemId)
            }
            putString(K_SEARCH_TERM, searchTerm)
            putBundle(K_SORT, Bundle().apply { sort.forEach { (k, v) -> putInt(k, v) } })
            putBundle(K_FILTER, Bundle().apply { filter.forEach { (k, v) -> putString(k, v.encode()) } })
        }

        companion object {
            private const val K_TAB = "tab"
            private const val K_LEVELS = "levels"
            private const val K_ID = "id"
            private const val K_TITLE = "title"
            private const val K_TYPES = "types"
            private const val K_RECURSIVE = "recursive"
            private const val K_SORT_BY = "sortBy"
            private const val K_ANCHOR = "anchor"
            private const val K_ANCHOR_SLOT = "anchorSlot"
            private const val K_FOCUS_SLOT = "focus.slot"
            private const val K_FOCUS_ID = "focus.id"
            private const val K_SEARCH_TERM = "search"
            private const val K_SORT = "sort"
            private const val K_FILTER = "filter"

            @Suppress("DEPRECATION")
            fun fromBundle(b: Bundle): NavSnapshot {
                val levels = b.getParcelableArrayList<Bundle>(K_LEVELS).orEmpty().map { d ->
                    Drill(
                        id = d.getString(K_ID).orEmpty(),
                        title = d.getString(K_TITLE).orEmpty(),
                        types = d.getString(K_TYPES).orEmpty(),
                        recursive = d.getBoolean(K_RECURSIVE),
                        sortBy = d.getString(K_SORT_BY).orEmpty(),
                        anchorId = d.getString(K_ANCHOR).orEmpty(),
                        // 槽位名认不出来就当没有：焦点会退到"当前页第一张"，
                        // 总比抛异常崩在启动路径上强
                        anchorSlot = d.getString(K_ANCHOR_SLOT)
                            ?.let { name -> Slot.entries.firstOrNull { it.name == name } },
                    )
                }
                val sort = HashMap<String, Int>()
                b.getBundle(K_SORT)?.let { m -> for (k in m.keySet()) sort[k] = m.getInt(k) }
                val filter = HashMap<String, LibraryFilter>()
                b.getBundle(K_FILTER)?.let { m ->
                    for (k in m.keySet()) LibraryFilter.decode(m.getString(k))?.let { filter[k] = it }
                }
                val slot = b.getString(K_FOCUS_SLOT)
                    ?.let { name -> Slot.entries.firstOrNull { it.name == name } }
                return NavSnapshot(
                    tabKey = b.getString(K_TAB) ?: TAB_HOME,
                    levels = levels,
                    focus = slot?.let { FocusTarget(it, b.getString(K_FOCUS_ID)) },
                    searchTerm = b.getString(K_SEARCH_TERM).orEmpty(),
                    sort = sort,
                    filter = filter,
                )
            }
        }
    }

    /** 网格页当前该显示什么 */
    private data class GridSpec(
        val key: String,
        val parentId: String,
        val types: String,
        val recursive: Boolean,
        val sortBy: String,
        val sortOrder: String = "Ascending",
        val filter: LibraryFilter = LibraryFilter(),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var topBar: ViewGroup
    private lateinit var content: View
    private lateinit var tvGreeting: TextView
    private lateinit var rvTabs: RecyclerView
    private lateinit var menuPanel: ViewGroup
    private lateinit var miSort: TextView
    private lateinit var miFilter: TextView
    private lateinit var miSettings: TextView
    private lateinit var tvContinueTitle: TextView
    private lateinit var tvRecentTitle: TextView
    private lateinit var rvContinue: RecyclerView
    private lateinit var rvRecent: RecyclerView
    private lateinit var pageHome: View
    private lateinit var pageSearch: View
    private lateinit var rvGrid: RecyclerView
    private lateinit var rvSearch: RecyclerView
    private lateinit var etSearch: EditText
    private lateinit var tvSearchHint: TextView
    private lateinit var tvStatus: TextView
    private lateinit var searchIdle: View
    private lateinit var searchQrBlock: View
    private lateinit var ivSearchQr: ImageView
    private lateinit var tvSearchQrUrl: TextView

    /** 搜索页的手机输入通道：进搜索页起服务，离开就关 */
    private val searchBridge = LanBridge()
    private var searchQrJob: Job? = null

    private lateinit var tabAdapter: TabAdapter
    private var tabs: List<TabItem> = emptyList()
    private var currentTabIndex = 0

    private val drillStack = ArrayList<Drill>()

    /**
     * 分页缓存挂在 [PageStore]（进程级），不是 Activity 实例上。
     *
     * 以前是这里的一个字段，Activity 一被系统回收（这台电视 heap 只有 128MB，
     * 开发者选项里还可能开着"不保留活动"），缓存就跟着没了 —— 从详情页返回时
     * 整个列表重拉一遍，闪一下"正在加载…"，滚动位置也回到顶部。
     */
    private val searchState = PageState()
    private var gridKey: String? = null

    /** 每个标签各自的排序 / 过滤，切走再回来还记得。key = TabItem.key */
    private val tabSort = HashMap<String, Int>()
    private val tabFilter = HashMap<String, LibraryFilter>()

    /** 媒体库 id → 类型名列表。取一次就够，切标签不重取。 */
    private val genreCache = HashMap<String, List<String>>()
    private val genreLoading = HashSet<String>()

    private lateinit var continueAdapter: ContinueAdapter
    private lateinit var posterAdapter: PosterAdapter
    private lateinit var gridAdapter: GridAdapter
    private lateinit var searchAdapter: GridAdapter

    private var homeShown = false
    private var homeLoading = false
    private var homeJob: Job? = null
    private var homeToken: Any? = null
    private var barDimmed = false

    /**
     * 标签条是不是已经让位给内容了（见 [setBarHidden]）。
     *
     * 只表示"滚下去了、该让位"，不表示 topBar 的 visibility ——
     * 隐藏是带动画的，动画结束前 visibility 还是 VISIBLE。
     */
    private var barHidden = false
    private var lastBackAt = 0L

    private var searchTerm = ""
    private var tabSwitchJob: Job? = null

    /**
     * 焦点是怎么进到标签条上的。见 [TabInput] 的注释。
     *
     * 历史：这里原来是 `tabStripTouched`（布尔，按过一次永远为 true），
     * 于是后来任何原因让焦点落到标签条上都会被当成"用户在挑标签"直接切页 ——
     * 实测在"国语剧集"里点开一部剧、网格正在加载是空的时，焦点被顶到标签条
     * 第一个格子（搜索），页面就跳去搜索页了，而且只偶尔复现。
     * 之后拆成"时间戳 + 布尔"两个字段，能工作但能组合出无效状态；
     * 现在合成一个三态。
     */
    private var tabInput: TabInput = TabInput.None

    /**
     * 标签条现在允不允许持有焦点。
     *
     * 平时**不允许**。网格清空重建、页面切换、卡片被移除时，系统会重新分配焦点，
     * 挑的是"第一个能聚焦的控件" —— 也就是标签条第 0 格（搜索）。
     * 表现就是"焦点在搜索上闪一下"；更糟的是这一下如果正好落在 ←/→ 的时间窗里，
     * 或者用户这时按了 OK，就真的切到搜索页去了（二维码浮层跟着出来）。
     *
     * 只有用户按 ↑ 主动进标签条（[focusTab]）时才临时放开，焦点一离开就收回。
     */
    private var tabFocusAllowed = true

    /**
     * 焦点现在"应该在哪" —— 唯一的一份。
     *
     * 以前这是三个字段（`pendingFocusId` / `pendingHomeFocusId` / `focusedId`）：
     * 同一个概念按作用域复制了几份，加一种能点进去的界面就多一个，于是"焦点 bug"
     * 越修越多。现在三件事分工明确：
     *  - 导航动作（钻进一层、退回一层、切标签、点开详情）**显式写**它；
     *  - 全局焦点监听 [recordFocus] **随时刷新**它（不再靠 onPause 现取
     *    currentFocus —— 起 Activity 的过程中它可能已经是 null，实测第二次就取不到）；
     *  - [applyFocus] 是唯一读它、并且把焦点落到 View 上的地方。
     *
     * null 表示"没有明确意图"（刚启动，或者焦点本来就不在卡片上）。
     */
    private var navFocus: FocusTarget? = null

    /**
     * 重建后该停在哪个标签（[TabItem.key]）。
     *
     * 不能存下标：标签列表是 `搜索 + 首页 + 库`，用户在设置里藏掉一个库、
     * 或者调整了标签顺序，下标就全错位了。buildTabs 里用一次就清掉。
     */
    private var pendingTabKey: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!App.session.isLoggedIn) {
            goLogin()
            return
        }

        // ★ 系统把 Activity 回收后重建时（这台电视 heap 只有 128MB，开个详情页
        //   就可能把首页挤掉），必须先把"用户走到哪儿了"还原回来再画界面：
        //   buildTabs 要按还原出来的标签定位，showCurrentPage 要按还原出来的
        //   drillStack 决定画网格还是画首页。
        //   不还原的话表现就是：在剧集列表里点开一集 → 详情页 → 返回，
        //   直接掉回首页，用户以为自己按错了。
        savedInstanceState?.let { restoreNav(it) }
        // 分页缓存是进程级的，可能带着上一个（已销毁的）Activity 留下的请求状态：
        // 那些 Job 跟着旧 scope 一起取消了，但 loading 可能停在半路 ——
        // 不清掉的话新的 loadPages 会以为"还在加载"直接返回，网格永远是空的
        PageStore.resetTransient()

        setContentView(R.layout.activity_home)
        bindViews()
        setupHome()
        setupGrid()
        setupSearch()
        setupTabs()
        setupToolbarDim()

        // 先用本地存的库列表把标签画出来（开机第一帧就有），再去后台刷
        buildTabs(App.repo.cachedLibraries().orEmpty())
        // 标签条的第一个格子现在是"搜索"，系统会把焦点先丢给它。
        // 当前页是首页，焦点也得摆在首页上，不然看着像停在搜索页。
        //
        // 但如果已经有明确的焦点目标（首屏渲染刚把焦点落到某张卡上、或者
        // 重建时从 Bundle 里还原出来的），就别再抢回来了 —— 老代码这里
        // 能侥幸赢是因为还原焦点走的是两层 post，比 focusTab 更晚执行。
        // 正钻在剧集/合集里时也不摆：焦点该在网格上。
        if (drillStack.isEmpty() && navFocus == null) focusTab(currentTabIndex)
        loadLibrariesFromServer()

        if (intent?.getBooleanExtra(EXTRA_CRASH_RESTART, false) == true) {
            toast("刚才播放出了点问题，已经回到首页")
        }
    }

    /**
     * 存"用户走到哪儿了"，供系统回收后重建时还原。
     *
     * 存的是**导航状态**，不存数据：分页缓存（[pages]）不进 Bundle ——
     * 一页 60 条、带简介和媒体流，塞进去会撞上 Binder 的 1MB 事务上限。
     * 重建后网格自己重新拉一遍（showGridPage 会先显示"正在加载…"）。
     *
     * 整个快照塞进**一个** key：以前是六个 key 各写各的，加一个状态就得记得
     * 在三个地方（常量、存、取）同时改，漏一个就是"重建后某一项莫名丢了"。
     */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle(SS_NAV, snapshotNav().toBundle())
    }

    /**
     * 把当前导航状态打成快照。`drillStack` 仍然是可变的栈，
     * 快照只是它的一份投影 —— 没必要为了"不可变"把二十多处 add/remove 全改写。
     */
    private fun snapshotNav() = NavSnapshot(
        tabKey = currentTab.key,
        levels = drillStack.toList(),
        focus = navFocus,
        searchTerm = searchTerm,
        sort = HashMap(tabSort),
        filter = HashMap(tabFilter),
    )

    /**
     * 还原 [onSaveInstanceState] 存下来的快照。
     *
     * 必须在 setContentView 之前调用：后面 buildTabs / showCurrentPage 全指望这些字段。
     */
    private fun restoreNav(state: Bundle) {
        val snap = state.getBundle(SS_NAV)?.let { NavSnapshot.fromBundle(it) } ?: return

        // 排序和筛选先回来：buildTabs → showCurrentPage 会立刻拿它们拼查询，
        // 晚一步就是"先按全部拉一遍、再按筛选拉一遍"
        tabSort.clear()
        tabSort.putAll(snap.sort)
        tabFilter.clear()
        tabFilter.putAll(snap.filter)

        drillStack.clear()
        drillStack.addAll(snap.levels)

        // 钻进去了但没记下具体是哪一张（比如重建前焦点正停在网格容器上）：
        // 至少要把焦点放进网格里，否则屏幕上没有任何焦点框，遥控器像失灵一样。
        navFocus = snap.focus
            ?: if (snap.levels.isNotEmpty()) FocusTarget(Slot.GRID) else null
        searchTerm = snap.searchTerm
        // 标签要等 buildTabs 把列表拼出来才能定位，先记着
        pendingTabKey = snap.tabKey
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
        // 从详情/播放器回来：把焦点还给刚才那张卡。
        // 首页在 renderHome 末尾摆过了；分类页/搜索页在这里补一次。
        // 数据可能还没回来（走的是 loadHome），那就在 renderHome 里再试一次。
        if (!isHomeTab()) applyFocus()

        // onPause 把端口关了，回来如果还停在搜索页的空状态，得重新起一个
        // 并换一张新的二维码 —— 旧的那张端口已经不通了
        if (currentTab.key == TAB_SEARCH && searchIdle.visibility == View.VISIBLE) {
            ensureSearchQr()
        }
    }

    /** 去详情页/播放器时把菜单收掉，回来别留一个孤零零的面板挂着 */
    override fun onPause() {
        // 焦点不用在这里记：全局焦点监听（recordFocus）一直在维护 navFocus。
        // 以前是 onPause 现取 currentFocus，但起 Activity 的过程中它可能已经是
        // null，实测第二次就取不到，只好在 openItem 里再补记一份 —— 现在不需要了。

        if (topMenuShowing()) {
            menuPanel.animate().cancel()
            menuPanel.hide()
            menuPanel.alpha = 1f
            menuPanel.translationY = 0f
        }
        // 后台不留监听端口；回来时 showCurrentPage / onResume 会重新起
        searchQrJob?.cancel()
        searchBridge.stop()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // 下拉菜单开着，按键先归它 —— 不然焦点会从菜单溜到下面的网格里，
        // 菜单还挂在那儿没人管
        if (topMenuShowing()) {
            when (keyCode) {
                KeyEvent.KEYCODE_BACK -> {
                    hideTopMenu()
                    return true
                }

                // 菜单是从上面掉下来的：↑ 到顶了才收起，
                // 不然没法从"设置"往上走到"排序"
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (currentFocus === firstMenuItem()) {
                        hideTopMenu()
                        return true
                    }
                    return super.onKeyDown(keyCode, event)
                }

                // ↓ 到底了收起，焦点回到标签条
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (currentFocus === lastMenuItem()) {
                        hideTopMenu()
                        return true
                    }
                    return super.onKeyDown(keyCode, event)
                }

                // 单列菜单，左右没有去处。吃掉，别让焦点溜出去
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                -> return true
            }
            return super.onKeyDown(keyCode, event)
        }

        if (keyCode == KeyEvent.KEYCODE_BACK) {
            // 进了合集/剧集里 → 先退一层
            if (popDrill()) return true
            // 在分类/搜索页 → 回首页，而不是直接退出应用
            if (currentTab.key != TAB_HOME) {
                switchTab(homeTabIndex())
                focusTab(homeTabIndex())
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

        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            // 用户开始按方向键了，之前"我们自己摆的焦点"这件事就不作数了
            tabInput = TabInput.None
            val f = currentFocus
            if (f != null && isInside(f, rvTabs)) {
                // 在标签条上按 ←/→ 才算"用户真的在挑标签"。只认这一种来源，
                // 焦点被系统丢到标签条上的情况不算（见 TabInput）
                tabInput = TabInput.Picking(SystemClock.elapsedRealtime())
            }
            if (f != null && (isInside(f, rvContinue) || isInside(f, rvRecent))) {
                val rv = if (isInside(f, rvContinue)) rvContinue else rvRecent
                val pos = itemPosition(rv, f)
                val last = (rv.adapter?.itemCount ?: 0) - 1
                val left = keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                // 到两端了别让焦点跑到标签栏 —— 老人会以为自己按错了，
                // 而且再想回到原来那张卡片就得重新找
                if (pos >= 0 && ((left && pos <= 0) || (!left && pos >= last))) {
                    toast(if (left) "已经是最左边了" else "已经是最右边了")
                    return true
                }
            }
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            // 焦点已经在标签条上了，再按 ↑ 就掉菜单下来
            val f = currentFocus
            if (f != null && isInside(f, rvTabs)) {
                showTopMenu()
                return true
            }
            if (handleUpFromContent()) return true
        }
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
                val pos = itemPosition(rvGrid, f)
                // pos < 0 = 焦点在网格自己身上（数据还没到），没有"上一行"可退，
                // 直接回标签条
                if (pos >= 0 && pos !in 0 until gridSpan) return false
            }

            currentTab.key == TAB_HOME -> {
                // 「最近添加」在「继续观看」下面，从它按 ↑ 应该回到上面那排，不是跳到标签
                val inTopRow = isInside(f, rvContinue) ||
                    (rvContinue.visibility != View.VISIBLE && isInside(f, rvRecent))
                if (!inTopRow) return false
            }

            currentTab.key == TAB_SEARCH -> {
                if (!isInside(f, rvSearch)) return false
                val pos = itemPosition(rvSearch, f)
                if (pos >= 0 && pos !in 0 until gridSpan) return false
                etSearch.requestFocus()
                return true
            }

            else -> {
                if (!isInside(f, rvGrid)) return false
                val pos = itemPosition(rvGrid, f)
                if (pos >= 0 && pos !in 0 until gridSpan) return false
            }
        }
        focusTab(currentTabIndex)
        return true
    }

    // ------------------------------------------------------------ 绑定

    private fun bindViews() {
        topBar = findViewById(R.id.topBar)
        content = findViewById(R.id.content)
        tvGreeting = findViewById(R.id.tvGreeting)
        rvTabs = findViewById(R.id.rvTabs)
        menuPanel = findViewById(R.id.menuPanel)
        miSort = findViewById(R.id.miSort)
        miFilter = findViewById(R.id.miFilter)
        miSettings = findViewById(R.id.miSettings)
        tvContinueTitle = findViewById(R.id.tvContinueTitle)
        tvRecentTitle = findViewById(R.id.tvRecentTitle)
        rvContinue = findViewById(R.id.rvContinue)
        rvRecent = findViewById(R.id.rvRecent)
        pageHome = findViewById(R.id.pageHome)
        pageSearch = findViewById(R.id.pageSearch)
        rvGrid = findViewById(R.id.rvGrid)
        rvSearch = findViewById(R.id.rvSearch)
        etSearch = findViewById(R.id.etSearch)
        tvSearchHint = findViewById(R.id.tvSearchHint)
        tvStatus = findViewById(R.id.tvStatus)
        searchIdle = findViewById(R.id.searchIdle)
        searchQrBlock = findViewById(R.id.searchQrBlock)
        ivSearchQr = findViewById(R.id.ivSearchQr)
        tvSearchQrUrl = findViewById(R.id.tvSearchQrUrl)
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
        allowScaledOverflow(rvContinue)
        allowScaledOverflow(rvRecent)
    }

    /**
     * 卡片放大后要留溢出余量；低密度大屏上余量也要跟着放大。
     *
     * 用每个列表**自己的** XML padding 乘以缩放系数，而不是套一套写死的值：
     * 四个列表的上下留白本来就不一样（8dp / 6dp），统一覆盖会在 1080p 上
     * 把它们各改掉 2dp —— 那就不是"现有电视一个像素都不变"了。
     */
    private fun allowScaledOverflow(rv: RecyclerView) {
        rv.allowOverflow()
        val s = displayProfile().scale
        if (s == 1f) return
        rv.setPadding(
            (rv.paddingLeft * s).toInt(),
            (rv.paddingTop * s).toInt(),
            (rv.paddingRight * s).toInt(),
            (rv.paddingBottom * s).toInt(),
        )
    }

    private fun setupGrid() {
        gridAdapter = GridAdapter(
            onClick = { openItem(it) },
            onLoadMore = { loadMoreGrid() },
        )
        rvGrid.layoutManager = GridLayoutManager(this, gridSpan)
        rvGrid.adapter = gridAdapter
        rvGrid.itemAnimator = null
        rvGrid.setHasFixedSize(true)
        allowScaledOverflow(rvGrid)
        setupAutoHideBar(rvGrid)
    }

    private fun setupSearch() {
        searchAdapter = GridAdapter(
            onClick = { openItem(it) },
            onLoadMore = { if (currentTab.key == TAB_SEARCH) loadSearchPage(reset = false) },
        )
        rvSearch.layoutManager = GridLayoutManager(this, gridSpan)
        rvSearch.adapter = searchAdapter
        rvSearch.itemAnimator = null
        rvSearch.setHasFixedSize(true)
        allowScaledOverflow(rvSearch)
        setupAutoHideBar(rvSearch)

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val term = s?.toString()?.trim().orEmpty()
                etSearch.removeCallbacks(searchTick)
                if (term.isEmpty()) {
                    resetSearch()
                    searchAdapter.clear()
                    showSearchIdle()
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

        // 手机扫码输入片名。★ 回调在后台线程，改 UI 必须切回主线程
        searchBridge.onSubmit = { form ->
            runOnUiThread {
                val q = form["q"].orEmpty().trim()
                if (q.isNotEmpty() && currentTab.key == TAB_SEARCH) {
                    etSearch.setText(q)
                    etSearch.setSelection(q.length)
                    // setText 已经触发过 TextWatcher 排了一次防抖，这里撤掉，只留下面这一次
                    etSearch.removeCallbacks(searchTick)
                    hideSearchIdle()
                    startSearch(q)
                    toast("手机发来的片名：$q")
                }
            }
        }
    }

    /** 打字防抖：老人一个字一个字按，每按一下都发请求会白跑十几次 */
    private val searchTick = Runnable {
        val term = etSearch.text.toString().trim()
        if (term.isNotEmpty()) startSearch(term)
    }

    // ------------------------------------------------------------ 搜索页：手机扫码

    /**
     * 露出"还没输入"的提示 + 扫码入口。
     *
     * ★ 这块浮层在布局里是 `content` 下和 pageHome **平级**的居中层，不在搜索页里面 ——
     * 只要在别的页面上被 show 一次，就直接叠在首页海报上了。
     *
     * 实测踩过：Activity 重建时 EditText 会从 savedInstanceState 恢复文本，
     * `setText` 会触发 TextWatcher；文本是空的时候那条回调里调了这里，
     * 而此刻页面早已被 onCreate 摆成了首页 —— 于是"输入片名，拼音也行"
     * 压在首页正中间（二维码那半边因为在搜索页外被丢弃，所以只剩文字）。
     *
     * 所以这里必须自己确认"确实停在搜索页"，不能信任调用方。
     */
    private fun showSearchIdle() {
        if (currentTab.key != TAB_SEARCH || drillStack.isNotEmpty()) {
            // 走到这里说明有人在不该露的时候要露（最常见的来源见上面那段注释）。
            // 打一条日志：真再出现叠层，先看这条就知道是哪个时机。
            Log.i(TAG, "不在搜索页，忽略搜索空闲层 tab=${currentTab.key} drill=${drillStack.size}")
            hideSearchIdle()
            return
        }
        hideStatus()
        ensureSearchQr()
        searchIdle.show()
    }

    private fun hideSearchIdle() {
        if (searchIdle.visibility != View.GONE) searchIdle.hide()
    }

    /**
     * 进搜索页才起服务，走了就关 —— 一个只用来收片名的端口没必要一直开着。
     * 已经在跑就直接复用，别每切一次标签换一个二维码。
     */
    private fun ensureSearchQr() {
        if (searchQrJob?.isActive == true) return
        if (searchBridge.active && searchBridge.mode == LanBridge.Mode.SEARCH &&
            searchQrBlock.visibility == View.VISIBLE
        ) return

        // 起服务要枚举网卡（NetworkInterface 是慢调用），生成二维码要跑一遍编码，
        // 都不该压在主线程上 —— 否则进搜索页会肉眼可见地顿一下
        val size = dp(134)
        searchQrJob = scope.launch {
            val url = try {
                withContext(Dispatchers.IO) {
                    if (!searchBridge.active || searchBridge.mode != LanBridge.Mode.SEARCH) {
                        searchBridge.start(LanBridge.Mode.SEARCH)
                    }
                    searchBridge.url
                }
            } catch (e: CancellationException) {
                // 切走的时候 start() 可能已经把端口打开了，补一刀再走
                searchBridge.stop()
                throw e
            }

            if (url == null) {
                // 没有可用内网地址：藏掉二维码那块，提示文字还在，手输照样能用
                searchQrBlock.hide()
                return@launch
            }
            val bmp = withContext(Dispatchers.Default) { qrBitmap(url, size) }
            if (bmp == null) {
                searchQrBlock.hide()
                return@launch
            }
            // 生成二维码要几百毫秒，这期间用户可能已经切走了。
            // 不看这一眼就 show()，那块二维码会留在别的页面上（浮层，和首页平级）。
            if (currentTab.key != TAB_SEARCH) {
                Log.i(TAG, "二维码生成完时已经不在搜索页，丢弃")
                searchBridge.stop()
                return@launch
            }
            ivSearchQr.setImageBitmap(bmp)
            tvSearchQrUrl.text = url
            searchQrBlock.show()
        }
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
        // 默认不让标签条持有焦点，只有按 ↑ 进来时临时放开（见 allowTabFocus）
        allowTabFocus(false)

        miSettings.setOnClickListener {
            hideTopMenu()
            openSettings()
        }
        miSort.tvFocusScale(1.02f)
        miSort.setOnClickListener {
            hideTopMenu()
            openSortPicker()
        }
        miFilter.tvFocusScale(1.02f)
        miFilter.setOnClickListener {
            hideTopMenu()
            openFilterPanel()
        }
    }

    // ------------------------------------------------------------ 顶栏下拉菜单

    /**
     * 设置不常用，不该在顶栏占一个格子 —— 占着还会被滚动的标签压住。
     * 改成焦点在标签条上时按 ↑ 掉下来，标签条那一行就能整条留给媒体库。
     */
    private fun showTopMenu() {
        if (menuPanel.visibility == View.VISIBLE) return

        // 排序 / 过滤只在媒体库上有意义（首页、搜索页没有"列表"可排）
        val forLibrary = currentTab.isLibrary
        if (forLibrary) {
            miSort.show()
            miFilter.show()
        } else {
            miSort.hide()
            miFilter.hide()
        }

        menuPanel.alpha = 0f
        menuPanel.translationY = -dp(10).toFloat()
        menuPanel.show()
        menuPanel.animate().alpha(1f).translationY(0f).setDuration(130L).start()

        // 面板刚从 gone 变 visible，这一帧还没测量，requestFocus 可能落空。
        // 落空的话屏幕上就没有任何焦点，遥控器按什么都没反应 —— 必须补一次，
        // 而且要等布局跑完（post 可能还在布局之前，同样会落空）。
        val first = if (forLibrary) miSort else miSettings
        if (!first.requestFocus()) {
            first.doOnceAfterLayout { first.requestFocus() }
        }
    }

    private fun hideTopMenu() {
        if (menuPanel.visibility != View.VISIBLE) return
        menuPanel.animate().cancel()
        menuPanel.hide()
        menuPanel.alpha = 1f
        menuPanel.translationY = 0f
        // 还回"当前显示的"那个标签，不是"最后一个拿到焦点的"那个 ——
        // 系统在某些时机（弹窗关掉、窗口重建）会自己把焦点丢给标签条第一格，
        // 那一格也会走 onFocus，按最后聚焦来还就会还到"搜索"上去
        focusTab(currentTabIndex)
    }

    private fun topMenuShowing(): Boolean = menuPanel.visibility == View.VISIBLE

    private fun firstMenuItem(): View = if (miSort.visibility == View.VISIBLE) miSort else miSettings

    private fun lastMenuItem(): View = miSettings

    // ------------------------------------------------------------ 排序

    /**
     * 排序选项。
     *
     * order 不能省：DateCreated / CommunityRating 这类指标，用户要的是
     * "最近添加""评分最高"。以前统一拼 Ascending，"最近添加"给出的其实是
     * **最早**加进来的那批，跟标签名正好相反。
     */
    private data class SortOption(val by: String, val order: String, val label: String)

    private val sortOptions = listOf(
        SortOption("SortName", "Ascending", "名称"),
        SortOption("DateCreated", "Descending", "最近添加"),
        SortOption("ProductionYear", "Descending", "年份"),
        SortOption("CommunityRating", "Descending", "评分"),
    )

    /**
     * 媒体库标签的默认排序：**按添加日期倒序**。
     *
     * 以前默认"名称升序"，一进"电影"就是按拼音排的一大片，最新加进来的反而在最后 ——
     * 家里老人只会觉得"新片怎么没有"。片库是持续往里加的，"最近添加"才是他真正想看的。
     *
     * 只影响媒体库标签；首页和搜索不走这里（见 gridSpec 的 parentId 判断）。
     * 单个库可以在设置里覆盖（[Session.librarySort]）。
     */
    private val defaultSortIndex = 1

    /** 标签 key（"lib:30"）里取出媒体库 id */
    private fun libIdOf(tabKey: String): String? =
        tabKey.removePrefix("lib:").takeIf { it != tabKey && it.isNotEmpty() }

    /**
     * 某个标签当前用的排序。优先级：
     *   本次会话里手动改过的 > 设置里给这个库配的默认值 > [defaultSortIndex]
     */
    private fun sortOf(tabKey: String): SortOption {
        val idx = tabSort[tabKey]
            ?: libIdOf(tabKey)?.let { App.session.librarySort(it) }
            ?: defaultSortIndex
        return sortOptions[idx.coerceIn(0, sortOptions.lastIndex)]
    }

    /** 当前排序下标（打开排序面板时用来打勾） */
    private fun sortIndexOf(tabKey: String): Int {
        val idx = tabSort[tabKey]
            ?: libIdOf(tabKey)?.let { App.session.librarySort(it) }
            ?: defaultSortIndex
        return idx.coerceIn(0, sortOptions.lastIndex)
    }

    /**
     * 排序单选弹窗。
     *
     * 重取数据放在 onDismiss 里，不放点击回调里：点击回调跑的时候弹窗窗口还在，
     * 等它真被移除，系统会把焦点还给 Activity 里第一个能聚焦的控件（标签条第一格），
     * 把我们刚摆好的焦点顶掉。上一版就是这样 —— 选完排序，焦点掉到"搜索"上，
     * 看着像自己被切走了。
     */
    private fun openSortPicker() {
        val tab = currentTab
        if (!tab.isLibrary) return
        val checked = sortIndexOf(tab.key)

        var picked = -1
        val dlg = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("排序")
            .setSingleChoiceItems(sortOptions.map { it.label }.toTypedArray(), checked) { d, which ->
                picked = which
                d.dismiss()
            }
            .setNegativeButton("取消", null)
            .create()
        dlg.setOnDismissListener {
            if (picked >= 0) {
                tabSort[tab.key] = picked
                reloadGridForSortFilter()
            } else {
                focusTab(currentTabIndex)
            }
        }
        dlg.show()
    }

    // ------------------------------------------------------------ 筛选面板

    /*
     * 筛选走 [FilterDialog]：一个窗口里分四区，← → 换区，↑ ↓ 选值。
     *
     * 抄的是 remby（PC 端 TUI）的做法。之前那版是"总面板 → 子面板 → 总面板"的
     * 三层弹窗，改两个条件要开关三次窗口，每次换窗口系统都要重摆一次焦点。
     */

    /**
     * 某个标签的筛选条件。优先级：
     *   本次会话里手动改过的 > 设置里给这个库配的默认值 > 不筛
     */
    private fun filterOf(tabKey: String): LibraryFilter {
        tabFilter[tabKey]?.let { return it }
        libIdOf(tabKey)?.let { id ->
            App.session.libraryFilter(id)?.let { return it }
        }
        return LibraryFilter.NONE
    }

    private fun currentFilter(): LibraryFilter = filterOf(currentTab.key)

    private fun openFilterPanel() {
        val tab = currentTab
        if (!tab.isLibrary) return
        val pid = tab.parentId ?: return

        val genres = genreCache[pid]
        if (genres == null) {
            // 类型表还没到：先按"只有观看/年份/语言"开面板，类型那一区会显示"全部"，
            // 同时把请求发出去，下次打开就全了。不拦着用户 —— 少一维总比打不开强
            loadGenres(pid)
        }

        FilterDialog(
            context = this,
            current = currentFilter(),
            genres = genres.orEmpty(),
            onApply = { next ->
                // 条件没变就别重取：面板里点两下又改回来很常见，
                // 白白清一次缓存、重排一次列表、焦点还得再摆一遍
                if (next != currentFilter()) {
                    tabFilter[tab.key] = next
                    reloadGridForSortFilter()
                } else {
                    focusTab(currentTabIndex)
                }
            },
        ).show()
    }

    /** 类型列表按库取一次，之后一直用缓存 */
    private fun loadGenres(pid: String) {
        // 用单独的"正在取"集合占位，不能拿空列表占 ——
        // 空列表本身是个合法结果（这个库真没类型），混在一起会误报"没有类型信息"
        if (genreCache.containsKey(pid) || !genreLoading.add(pid)) return
        scope.launch {
            try {
                genreCache[pid] = withContext(Dispatchers.IO) { App.repo.genres(pid) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // 取不到就不缓存，下次进筛选再试一次
            } finally {
                genreLoading.remove(pid)
            }
        }
    }

    /**
     * 排序 / 过滤变了，等于换了一个列表 —— 把这一页的旧缓存扔掉重取。
     * 只扔当前标签的（key 前缀 "tab:<key>:"），别的标签的缓存还留着。
     */
    private fun reloadGridForSortFilter() {
        val prefix = "tab:${currentTab.key}:"
        // 光从 map 里摘掉不够，还在跑的请求也得取消 —— 否则它回来时
        // 可能正好撞上同 key 的新状态，把旧排序的列表盖上去
        PageStore.dropWhere { it.startsWith(prefix) }
        gridKey = null
        showCurrentPage()
        focusTab(currentTabIndex)
    }

    /** 这个标签当前排序/过滤下，第一页数据是不是已经取过了 */
    private fun hasCachedGrid(tab: TabItem): Boolean {
        if (tab.parentId == null) return false
        return PageStore.get(tabGridKey(tab))?.items?.isNotEmpty() == true
    }

    /** 标签页缓存的 key。gridSpec 和 hasCachedGrid 必须用同一份拼法 */
    private fun tabGridKey(tab: TabItem): String {
        val sort = sortOf(tab.key)
        // 必须和 currentFilter() 取同一个值：缓存 key 和真正发出去的筛选不一致的话，
        // 切回来会命中一份"条件不对"的旧列表
        val filter = filterOf(tab.key)
        return "tab:${tab.key}:${sort.by}:${sort.order}:${filter.key()}"
    }

    /**
     * 焦点在标签条上移动时同步页面。
     *
     * 必须 post 一帧：焦点回调可能发生在布局过程中，这时候改适配器
     * 会撞上 RecyclerView 的 "Cannot call this method while computing a layout"。
     *
     * 媒体库标签要停 [TAB_DWELL_MS] 才发请求。原来只压 160ms，但老人从"电影"
     * 划到"纪录片"往往要连按五六下，每一格都发一次请求、每次 60 条带流信息的
     * JSON，一路按过去就是五六次白跑，电视还会卡一下。
     *
     * 首页 / 搜索是本地页，不花什么钱，还是立刻切 —— 让它们也跟着等 2 秒
     * 只会让人觉得"按了没反应"。
     */
    private fun scheduleTabSync() {
        rvTabs.post {
            val input = tabInput
            tabInput = TabInput.None
            val fromKey = input is TabInput.Picking &&
                SystemClock.elapsedRealtime() - input.at <= TAB_MOVE_WINDOW_MS

            if (!fromKey) {
                // 没按 ←/→，焦点却跑到标签条上了 —— 是系统丢过来的
                // （网格清空重建、被点的海报随首页一起 hide、窗口刚关掉……）。
                // 不处理的话那个标签会一直高亮，看着像用户自己选了它；
                // 更糟的是紧接着按 OK 就真跳过去了。直接送回内容区。
                // 我们自己摆进来的（按 ↑ / 切完标签还回去）不算，那是用户要的。
                if (input !is TabInput.PlacedByUs) applyFocus(force = true)
                return@post
            }

            val f = currentFocus ?: return@post
            val idx = itemPosition(rvTabs, f)
            if (idx < 0) return@post
            if (idx == currentTabIndex) {
                tabSwitchJob?.cancel()
                return@post
            }
            Log.i(TAG, "标签切换 idx=$idx from=$currentTabIndex drill=${drillStack.size}")
            tabSwitchJob?.cancel()
            val tab = tabs.getOrNull(idx)
            // 已经取过数据的标签不用等 —— 等 700ms 是为了省掉"一路划过去"
            // 那几次白跑的请求，有缓存就没有请求，没必要让人干等
            val needFetch = tab?.isLibrary == true && !hasCachedGrid(tab)
            val dwell = if (needFetch) TAB_DWELL_MS else 0L
            tabSwitchJob = scope.launch {
                if (dwell > 0L) delay(dwell)
                switchTab(idx)
            }
        }
    }

    private fun switchTab(index: Int) {
        if (index !in tabs.indices) return
        tabSwitchJob?.cancel()
        if (index == currentTabIndex && drillStack.isEmpty()) return
        // 焦点原来在标签条上，切完还得还回去。
        // 否则页面一换、网格一显示，焦点就掉进海报里了 ——
        // 用户本来是想"再往右看看下一个标签"，结果右键变成在网格里挪，彻底走不动。
        val keepTabFocus = currentFocus?.let { isInside(it, rvTabs) } == true
        currentTabIndex = index
        drillStack.clear()
        // 换了一个标签就是另一份列表，没有"回到原来那张卡"可言：
        // 焦点还在标签条上（用户正在挑标签）就别动它，否则落到这一页第一张
        navFocus = if (keepTabFocus) null else FocusTarget(Slot.GRID)
        tabAdapter.setSelected(index)
        // 焦点还在标签条上时别抢（用户本来就是在挑标签）
        showCurrentPage(forceFocus = !keepTabFocus)
        if (keepTabFocus) focusTab(index) else allowTabFocus(false)
    }

    private fun focusTab(index: Int) {
        if (index !in tabs.indices) return
        // 摆进去这个动作本身不是用户在挑标签，别拿它切页面；
        // 也不能让"焦点被丢了就送回去"那条规则把它顶回来
        tabInput = TabInput.PlacedByUs
        // 用户主动进标签条，这时候允许它持有焦点
        allowTabFocus(true)
        rvTabs.post {
            rvTabs.scrollToPosition(index)
            if (!focusTabAt(index)) rvTabs.doOnceAfterLayout { focusTabAt(index) }
        }
    }

    /**
     * 放开 / 收回标签条的焦点持有权。
     *
     * 收回之后整条标签条对焦点系统是不可见的（rvTabs 自己 isFocusable=false，
     * 子项又被 FOCUS_BLOCK_DESCENDANTS 挡住），系统只能去内容区找焦点 ——
     * 这正是我们要的：卡片被移除时焦点回到网格，而不是闪到"搜索"上。
     */
    private fun allowTabFocus(allow: Boolean) {
        if (tabFocusAllowed == allow) return
        tabFocusAllowed = allow
        rvTabs.descendantFocusability = if (allow) {
            ViewGroup.FOCUS_AFTER_DESCENDANTS
        } else {
            ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
    }

    /**
     * 把焦点落到第 index 个标签上。
     *
     * 只 post 一次不够：submit() 刚做完 notifyDataSetChanged 时这一格往往还没布局出来，
     * findViewHolderForAdapterPosition 返回 null，焦点就悬空了 —— 遥控器按什么都没反应。
     * 以前是隔 32ms 重试四次去赌布局跑完没有，现在交给布局回调（见 doOnceAfterLayout）。
     *
     * @return 真的聚焦上了没有
     */
    private fun focusTabAt(index: Int): Boolean {
        val vh = rvTabs.findViewHolderForAdapterPosition(index) ?: return false
        return vh.itemView.requestFocus()
    }

    /**
     * 内容区拿到焦点时把顶部工具条淡下去。
     *
     * 不做"整条滑走"：滑走之后焦点在哪儿、怎么回去都会让人发懵。
     * 淡到 42% 既让内容显眼，又一眼能看到"上面还有东西"。
     */
    private fun setupToolbarDim() {
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
            // 焦点一变就把"用户现在在哪张卡上"记下来。
            // 放在这里而不是 onPause：起 Activity 的过程中 currentFocus 可能已经是
            // null（实测第二次就取不到），而焦点变化是**一定**会发生的。
            recordFocus(newFocus)

            // 下拉菜单算工具条的一部分：菜单是从这条上掉下来的，
            // 焦点进了菜单就把整条淡下去，看着像两块互不相干的东西
            val inBar = newFocus != null &&
                (isInside(newFocus, topBar) || isInside(newFocus, menuPanel))
            setBarDim(!inBar)

            // 标签条藏着时，焦点一离开那个列表就把它放回来。
            // 否则在搜索页上按 ↑ 从结果回到搜索框，上面已经没有任何能聚焦的
            // 东西了 —— 想回标签条还得先把列表滚回顶上，太绕。
            if (barHidden && newFocus != null &&
                !isInside(newFocus, rvGrid) && !isInside(newFocus, rvSearch)
            ) {
                setBarHidden(false)
            }

            // 焦点离开标签条（按 ↓ 进了内容区、或者开了设置菜单）就别再等了。
            // 否则用户已经在看海报了，两秒后页面在脚下被换掉，焦点还会被重置 ——
            // 按了 ↓ 却没动、结果画面自己变了，比"没反应"更让人懵。
            if (newFocus == null || !isInside(newFocus, rvTabs)) tabSwitchJob?.cancel()

            // 焦点一离开标签条就收回它的焦点持有权。
            // 只在"确实落到了别的控件上"时收回：newFocus 为 null 说明正处在
            // 移除/重建的中间态，这时候收回会把紧接着的 focusTab 也挡掉。
            if (newFocus != null && !isInside(newFocus, rvTabs)) allowTabFocus(false)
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

    /**
     * 焦点在某个 RecyclerView 里是第几项；不在里面（或者焦点就落在 RecyclerView
     * 自己身上）返回 -1。
     *
     * **不能**直接 `rv.getChildAdapterPosition(f)`：那个方法要求传进去的必须是
     * RecyclerView 的**直接子 View**，内部会把它的 LayoutParams 强转成
     * RecyclerView.LayoutParams。焦点落在 rvGrid 自己身上时（筛选刚生效、
     * 卡片还没回来，焦点只能先停在网格上），rvGrid 的 LayoutParams 是外层
     * FrameLayout 的 —— 直接 ClassCastException 崩掉。实测就崩在这里。
     *
     * findContainingItemView 会自己往上找那一项，找不到返回 null，不会抛。
     */
    private fun itemPosition(rv: RecyclerView, f: View): Int {
        val item = rv.findContainingItemView(f) ?: return -1
        return rv.getChildAdapterPosition(item)
    }

    private fun setBarDim(dim: Boolean) {
        if (barDimmed == dim) return
        barDimmed = dim
        updateBarAlpha()
    }

    /**
     * 标签条的透明度只有这一处写。
     *
     * 以前只有"亮/暗"两档，现在多了"藏起来"这一档：藏的时候必须压到 0，
     * 否则 [setBarHidden] 把 topBar 设成 GONE 之前会先露一下。
     */
    private fun updateBarAlpha(duration: Long = 180L) {
        topBar.animate().cancel()
        val target = when {
            barHidden -> 0f
            barDimmed -> 0.42f
            else -> 1f
        }
        if (duration <= 0L) {
            topBar.alpha = target
        } else {
            topBar.animate().alpha(target).setDuration(duration).start()
        }
    }

    /**
     * 浏览时把标签条让位给内容。
     *
     * 只把它淡到 0 是不够的：内容区得**真的**拿到那 48dp，才能多显示一行海报。
     * 但直接改 visibility 会让内容整块往上跳 48dp，看着像画面抖了一下。
     *
     * 所以用 translationY 顶着动画，等动画结束再让布局真的让位：
     * 内容平滑滑上去 → 到位后 topBar 设 GONE、translationY 归零，
     * 两个动作在同一帧抵消，屏幕上没有任何跳动。反过来（要显示时）先让布局
     * 把位置还回来，再用 translationY 顶回去，然后滑下来 —— 顺序反了会看到
     * 内容先跳一下再动。
     *
     * 全程不 requestLayout 每帧重排（这台电视每帧重排会掉帧）。
     */
    private fun setBarHidden(hidden: Boolean) {
        if (barHidden == hidden) return
        barHidden = hidden

        val h = topBar.height
        // 还没量过（第一帧之前）：没有位置可动画，直接切
        if (h <= 0) {
            topBar.visibility = if (hidden) View.GONE else View.VISIBLE
            updateBarAlpha(0L)
            return
        }

        content.animate().cancel()
        if (hidden) {
            updateBarAlpha(BAR_ANIM_MS)
            content.animate()
                .translationY(-h.toFloat())
                .setDuration(BAR_ANIM_MS)
                .withEndAction {
                    topBar.visibility = View.GONE
                    content.translationY = 0f
                }
                .start()
        } else {
            topBar.visibility = View.VISIBLE
            content.translationY = -h.toFloat()
            updateBarAlpha(BAR_ANIM_MS)
            content.animate()
                .translationY(0f)
                .setDuration(BAR_ANIM_MS)
                .start()
        }
    }

    /**
     * 竖直滚动的列表滚出去整整一行之后，把标签条藏起来。
     *
     * 只在**第一行整行都看不见**了才藏：这时候内容往上挪 48dp 也不会把用户
     * 正看着的那张卡顶出屏幕。滚回顶上就还回来 —— 不靠计时器，
     * 所以不会出现"停手两秒画面自己变一下"。
     *
     * 只挂竖直的列表：首页那两排是横向的，滚了也不会有内容被标签条挡住。
     */
    private fun setupAutoHideBar(rv: RecyclerView) {
        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(r: RecyclerView, dx: Int, dy: Int) {
                if (dy == 0) return
                // 钻进合集/剧集时这一条是面包屑（‹ 剧名），不能藏：
                // 老人在一堆海报里，得知道自己是点进了哪一部
                if (drillStack.isNotEmpty()) {
                    setBarHidden(false)
                    return
                }
                // 焦点在标签条上时不动它 —— 用户正在挑标签
                if (topBar.hasFocus()) return
                val first = (rv.layoutManager as? LinearLayoutManager)
                    ?.findFirstVisibleItemPosition() ?: return
                when {
                    first == RecyclerView.NO_POSITION -> Unit
                    first == 0 -> setBarHidden(false)
                    first >= gridSpan -> setBarHidden(true)
                }
            }
        })
    }

    // ------------------------------------------------------------ 标签

    private val currentTab: TabItem
        get() = tabs.getOrNull(currentTabIndex) ?: TabItem(TAB_HOME, "首页", null, "")

    private fun buildTabs(libs: List<BaseItem>) {
        val list = ArrayList<TabItem>()
        // 搜索排最左：原来最左边是一句"下午好"，白占 260dp，标签条本来就不够宽。
        // 撤掉问候语，位置让给搜索 —— 找不到片子的时候正是最需要它的时候。
        list.add(TabItem(TAB_SEARCH, "搜索", null, ""))
        list.add(TabItem(TAB_HOME, "首页", null, ""))

        // 设置里能勾掉不显示的库，也能排顺序（常用放前面）。先筛后排：
        // 排的是"能看到的那些"，隐藏的库留在顺序表里不占位置
        val shown = libs.filterNot { App.session.isLibraryHidden(it.id) }
        val ordered = TabOrder.apply(shown.map { it.id }, App.session.tabOrder())
        val byId = shown.associateBy { it.id }
        for (id in ordered) {
            val l = byId[id] ?: continue
            list.add(TabItem("lib:${l.id}", l.name, l.id, typesFor(l.collectionType)))
        }

        // 名字也要比：只比 key 的话，服务商把"电影"改成"电影频道"这里会判定"没变"，
        // 标签一直显示旧名字，直到重启
        val same = list.size == tabs.size && list.indices.all {
            list[it].key == tabs[it].key && list[it].label == tabs[it].label &&
                list[it].types == tabs[it].types
        }
        if (same) return

        val keepKey = pendingTabKey ?: currentTab.key
        tabs = list
        var idx = list.indexOfFirst { it.key == keepKey }
        pendingTabKey = null
        if (idx < 0) {
            // 当前这一页被藏掉了 —— 退回首页，别留在一个不存在的页面上
            idx = homeTabIndex()
            drillStack.clear()
        }
        currentTabIndex = idx
        tabAdapter.submit(list, idx)
        showCurrentPage()
    }

    /** 首页在标签条里的位置。搜索挪到最左之后，首页不再是 0，别再写死。 */
    private fun homeTabIndex(): Int = tabs.indexOfFirst { it.key == TAB_HOME }.coerceAtLeast(0)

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

    /**
     * 换页面，然后把焦点摆好。
     *
     * 焦点统一在**这里**收口：以前切标签、钻进一层、退回一层、重建各自
     * 调一次 `requestFocus()`，谁最后跑谁赢。现在只负责画页面，
     * 焦点交给 [applyFocus] 一处决定。
     *
     * @param forceFocus 这次换页必须把焦点挪进内容区（钻进/退回一层、点标签进来）。
     *                   改标签顺序、刷新数据这类"页面没真的换"的调用传 false，
     *                   否则会把焦点从标签条上抢走 —— 用户明明还在挑标签。
     */
    private fun showCurrentPage(forceFocus: Boolean = false) {
        renderCurrentPage()
        applyFocus(forceFocus)
    }

    private fun renderCurrentPage() {
        // 换页时标签条一律先回来：新页面是停在顶上的，没有"滚下去了"这回事。
        // 不加这一句，从滚到一半的网格切到首页，标签条会一直藏着 ——
        // 首页是横向的两排，永远不会再触发"滚回顶上"
        setBarHidden(false)

        val drill = drillStack.lastOrNull()
        // 问候语撤了（位置让给"搜索"）。这个 TextView 只在下钻进合集/剧集时
        // 当面包屑用 —— 老人在一堆海报里，得知道自己是点进了哪一部。
        if (drill != null) {
            tvGreeting.text = "‹ ${drill.title}"
            tvGreeting.show()
        } else {
            tvGreeting.hide()
        }

        // 只有停在搜索页时才留着那个收片名的端口。
        // 顺手把还没跑完的二维码任务掐掉：它跑完会 show() 那块二维码，
        // 如果这时已经切走了，就成了一块留在别的页面上的浮层。
        if (drill != null || currentTab.key != TAB_SEARCH) {
            searchQrJob?.cancel()
            searchBridge.stop()
            hideSearchIdle()
        }

        if (drill == null) {
            when (currentTab.key) {
                TAB_HOME -> {
                    pageHome.show()
                    pageSearch.hide()
                    rvGrid.hide()
                    hideStatus()
                    // 兜底不变量：searchIdle 是 content 里和 pageHome 平级的浮层
                    // （居中显示），一旦漏显就直接叠在首页上。实测出现过
                    // "二维码压在主页上"，所以这里无条件再收一次。
                    if (searchIdle.visibility == View.VISIBLE) {
                        Log.w(TAG, "首页上还挂着搜索空闲层，强制收起")
                        hideSearchIdle()
                    }
                    App.repo.cachedHome()?.let { renderHome(it, keepFocus = true) }
                        // 缓存没有（开机第一次、或者上次请求失败）：真正把首页显示出来
                        // 的这一刻才去要数据。loadHome 自己会去重，重复调用无副作用。
                        // 以前这里什么都不做，等于"切回首页是一片空白，也没有任何提示"。
                        ?: loadHome(force = false)
                    return
                }

                TAB_SEARCH -> {
                    pageHome.hide()
                    rvGrid.hide()
                    pageSearch.show()
                    if (searchAdapter.isEmpty()) {
                        showSearchIdle()
                    } else {
                        hideStatus()
                        hideSearchIdle()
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
        val sort = sortOf(tab.key)
        // 排序/筛选进 key：换一种组合就是另一份列表，缓存互不干扰
        return GridSpec(
            key = tabGridKey(tab),
            parentId = pid,
            types = tab.types,
            recursive = true,
            sortBy = sort.by,
            sortOrder = sort.order,
            filter = currentFilter(),
        )
    }

    private fun showGridPage() {
        val spec = gridSpec() ?: return
        // keepKey 传 spec.key：淘汰时不能把刚要用到的这一页扔了
        val st = PageStore.pageFor(spec.key, spec.key)
        val switched = gridKey != spec.key
        gridKey = spec.key

        // 类型表顺手取好，等用户按 ↑ → 筛选 → 类型 时就是现成的
        spec.parentId.takeIf { it.isNotEmpty() }?.let { loadGenres(it) }

        // 分集列表只写"第 3 集"，不然 31 张卡片的标题全被截成一样
        gridAdapter.nameFormatter = if (spec.types == "Episode") episodeTitle else displayTitle

        if (st.items.isEmpty() && !st.done) {
            gridAdapter.clear()
            if (switched) rvGrid.scrollToPosition(0)
            // 先给一句"正在加载"：清空适配器之后屏幕上什么都没有，
            // 老人会以为按坏了，接着乱按一通
            showStatus("正在加载…")
            loadGrid(spec, reset = true)
        } else {
            gridAdapter.submit(st.items)
            if (switched) rvGrid.scrollToPosition(0)
            showGridStatus(st)
            applyFocus()
            // 缓存是进程级的，可能停在上一个 Activity 被销毁时的半页数据上：
            // onCreate 里的 resetTransient 已经把 loading 清掉了，但那一页并没有
            // 填够（MIN_FILL）。不接着要，列表就永远停在半页 —— 而且不满一屏时
            // 连"滚到底自动翻页"都不会触发，等于再也不动了。
            // 只补"没填满"的情况：正常页继续预取只会白费流量。
            if (!st.done && st.items.size < MIN_FILL) loadGrid(spec, reset = false)
        }
    }

    private fun loadMoreGrid() {
        val spec = gridSpec() ?: return
        if (gridKey != spec.key) return
        val st = PageStore.get(spec.key) ?: return
        if (st.loading || st.done || st.items.isEmpty()) return
        loadGrid(spec, reset = false)
    }

    private fun loadGrid(spec: GridSpec, reset: Boolean) {
        val st = PageStore.pageFor(spec.key, gridKey)
        loadPages(
            st = st,
            reset = reset,
            fetch = { start ->
                App.repo.browse(
                    parentId = spec.parentId,
                    includeTypes = spec.types,
                    recursive = spec.recursive,
                    sortBy = spec.sortBy,
                    sortOrder = spec.sortOrder,
                    startIndex = start,
                    limit = PAGE_SIZE,
                    filter = spec.filter,
                )
            },
            apply = { added, wasReset ->
                // 只比 key 不够：refreshAll / 换排序会造一个同 key 的新 PageState，
                // 旧协程回来时 key 又对上了，会把旧列表盖到新列表上
                if (gridKey != spec.key || PageStore.get(spec.key) !== st) return@loadPages
                if (wasReset) gridAdapter.submit(st.items) else gridAdapter.append(added)
                showGridStatus(st)
                // 第一页到了：焦点终于能落到卡片上（之前只能先按在网格容器上）
                applyFocus()
            },
            onError = { e ->
                if (gridKey == spec.key) {
                    // 第一页失败要写在屏幕中间；翻页失败别盖住已经看到的内容
                    if (reset) showStatus(friendly(e)) else toast("加载更多失败，稍后再试")
                }
            },
        )
    }

    /**
     * 把某一项滚到竖直方向的中间（到底/到顶时会被 clamp，不会滚出空档）。
     *
     * 用在"退回来时回到原来那张卡"：只保证可见的话，卡片会贴在顶边或底边，
     * 看着像是列表被跳到了头/尾。
     */
    private fun centerVertically(rv: RecyclerView, pos: Int) {
        val v = rv.findViewHolderForAdapterPosition(pos)?.itemView ?: return
        if (v.height <= 0) return
        val viewH = rv.height - rv.paddingTop - rv.paddingBottom
        if (viewH <= 0) return
        val dy = (v.top + v.height / 2) - (rv.paddingTop + viewH / 2)
        // 差几个像素不值得动，免得每次返回都轻微抖一下
        if (dy > 4 || dy < -4) rv.scrollBy(0, dy)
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
        // 点开的那一刻焦点就在这张卡上，recordFocus 已经把它记进 navFocus 了，
        // 所以这里不用再"提前记一份"。但 Drill 得自己存一份：
        // 钻进一层之后 navFocus 会被改成"网格第一张"，原来的落点就没了。
        val slot = slotOfFocusedView()
        when {
            item.type.equals("Series", true) -> pushDrill(
                Drill(
                    id = item.id,
                    title = item.name,
                    types = "Episode",
                    recursive = true,
                    sortBy = "ParentIndexNumber,IndexNumber",
                    anchorId = item.id,
                    anchorSlot = slot,
                ),
            )

            isContainer(item) -> pushDrill(
                Drill(
                    id = item.id,
                    title = item.name,
                    types = "",
                    recursive = false,
                    sortBy = "SortName",
                    anchorId = item.id,
                    anchorSlot = slot,
                ),
            )

            else -> {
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
        // 新的一层，焦点落第一张（itemId = null 就是这个意思）
        navFocus = FocusTarget(Slot.GRID)
        // 被点的海报随首页一起 hide 掉，系统会重新分配焦点 —— 先禁止标签条接，
        // 不然它会闪到"搜索"上（严重时按 OK 就真跳过去了）
        allowTabFocus(false)
        // 网格第一页还没回来时里面是空的：applyFocus 落不到卡片上，
        // 会退一步把焦点按在网格容器上（rvGrid 在 XML 里设了 focusable），
        // 等数据到了再落到第一张卡上。
        showCurrentPage(forceFocus = true)
    }

    private fun popDrill(): Boolean {
        if (drillStack.isEmpty()) return false
        val leaving = drillStack.removeAt(drillStack.size - 1)
        // 退回去之后焦点要回到当初点开它的那张卡，不是列表第一张。
        // 落在哪一排由 Drill 自己记着（anchorSlot）—— 退回首页和退回上一层网格
        // 走的是同一行代码：目标区域不可见时 resolveFocus 会自己跳过它。
        navFocus = FocusTarget(
            slot = leaving.anchorSlot ?: Slot.GRID,
            itemId = leaving.anchorId.takeIf { it.isNotEmpty() },
        )
        allowTabFocus(false)
        showCurrentPage(forceFocus = true)
        return true
    }

    // ------------------------------------------------------------ 搜索

    private fun startSearch(term: String) {
        if (currentTab.key != TAB_SEARCH) return
        searchTerm = term
        searchAdapter.clear()
        tvSearchHint.hide()
        hideSearchIdle()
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
                // 服务端一次最多给 SEARCH_CAP 条。游标到了这个数就说明"被截断了"，
                // 用 total 判断不准：total 是命中总数，永远大于上限
                if (searchState.next >= SEARCH_CAP) tvSearchHint.show() else tvSearchHint.hide()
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
            st.ids.clear()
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
                    // 游标按**服务端返回的原始条数**推进，跟去重/过滤无关
                    st.next += raw.size
                    if (raw.isEmpty() || (st.total > 0 && st.next >= st.total)) st.done = true

                    // 服务端偶尔会忽略 StartIndex，把第一页原样再给一遍。
                    // 按 id 去重，否则同一张卡会在列表里出现两三次；
                    // 整页都是重复的说明它确实翻不动了，直接收尾
                    val fresh = raw.filter { it.id.isNotEmpty() && st.ids.add(it.id) }
                    if (raw.isNotEmpty() && fresh.isEmpty()) st.done = true

                    val keep =
                        if (App.session.showAll) fresh else fresh.filter { SourcePicker.likelyPlayable(it) }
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
        if (st.items.isNotEmpty()) {
            hideStatus()
            return
        }
        // 挂了过滤还空，是"筛不出东西"，不是"这个库是空的" —— 两句话不能混用，
        // 不然用户会以为片没了
        val filtered = gridSpec()?.filter?.active == true
        showStatus(if (filtered) "没有符合条件的影片" else "这里还没有能播放的内容")
    }

    // ------------------------------------------------------------ 首页数据

    private fun loadHome(force: Boolean) {
        // 普通重复调用直接忽略；force 必须能顶掉在跑的那一次 ——
        // 否则改了"显示全部"正好撞上首页还在加载，这次刷新就被吞掉，
        // 用户看到的还是按旧设置筛出来的列表
        if (homeLoading && !force) return
        homeJob?.cancel()
        homeLoading = true
        // 中间那句话是**共享的**一块浮层（首页、网格、搜索都用它），所以只有
        // "首页正显示着"时，首页的加载才许往上写。
        //
        // 不守这一条就会漏成：重建后停在电影页 → onCreate/onResume 都会跑一次
        // loadHome → 这里写"正在加载…" → 但 renderHome 末尾的清除带 isHomeTab()
        // 守卫，在电影页上不执行 → 列表明明已经好了，那行字却一直挂在中间。
        if (!homeShown && isHomeTab()) showStatus("正在加载…")

        val token = Any()
        homeToken = token
        homeJob = scope.launch {
            try {
                val data = withContext(Dispatchers.IO) { App.repo.loadHome(force) }
                renderHome(data, keepFocus = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // 同上：不在首页就别把首页的错误码写到网格上
                if (homeToken === token && isHomeTab()) showStatus(friendly(e))
            } finally {
                // 被 force 顶掉的那次收尾时不能把新的 loading 抹掉
                if (homeToken === token) homeLoading = false
            }
        }
    }

    private fun renderHome(data: Repo.HomeData, keepFocus: Boolean) {
        val hasResume = data.resume.isNotEmpty()

        // ★「最近添加」必须无条件渲染，不能塞进 else 分支里。
        //
        // 之前只在 keepFocus=false 时 submit，理由是"重新 submit 会丢焦点"。
        // 但 onCreate 里 buildTabs() → showCurrentPage() 也会走 keepFocus=true 这条路，
        // 而那时 Activity 是新的、posterAdapter 是空的 —— 于是进程还活着时第二次
        // 打开应用（冷启动不会有缓存，所以第一次正常），「继续观看」有内容、
        // 「最近添加」整排空白。
        //
        // 现在把"丢焦点"这件事交给 PosterAdapter.submit 自己判断：
        // 数据没变就直接返回，数据变了才 notifyDataSetChanged。
        posterAdapter.submit(data.recent)

        if (keepFocus) {
            continueAdapter.syncFrom(data.resume)
            // 看完的那张卡被摘掉后焦点会落到 RecyclerView 自己身上。
            // 这里不再单独补"第一张"：末尾的 applyFocus 会按 navFocus 找回去，
            // 找不到才退到这一排第一张。以前这里补一张、别处又还原一张，
            // 谁最后执行谁赢 —— 那个 bug 就是这么来的。
        } else {
            continueAdapter.submit(data.resume)
        }

        if (hasResume) {
            tvContinueTitle.show()
            rvContinue.show()
        } else {
            tvContinueTitle.hide()
            rvContinue.hide()
        }

        // 没内容就别留一个孤零零的"最近添加"标题 —— 那看起来就是坏了。
        // 标题藏掉，让上面的"继续观看"或下面的提示语占满整屏。
        if (data.recent.isEmpty()) {
            tvRecentTitle.hide()
            rvRecent.hide()
        } else {
            tvRecentTitle.show()
            rvRecent.show()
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
        // 只在首页确实显示着的时候抢焦点，否则会把焦点从分类页拽走。
        //
        // 这里**不能**加 !keepFocus：Activity 重建后第一次渲染走的正是
        // keepFocus=true（onCreate 里 buildTabs → showCurrentPage 用的是缓存），
        // 那时焦点还在系统刚给的标签条上，不加就会停在一个没有焦点框的首页。
        // 从详情页/播放器回来时 firstPaint 已经是 false，navFocus 还在，
        // 不会把用户正在看的那张卡拉走。
        if (isHomeTab()) {
            if (firstPaint && navFocus == null) {
                // 冷启动：系统随手给的焦点在标签条上，把它落到上次看的那张卡。
                // 只给"继续观看"当起点，找不到就由 resolveFocus 退到下一档
                // （最近添加里同一个 id / 或者这一排第一张）。
                navFocus = FocusTarget(Slot.CONTINUE, App.session.lastItemId)
            }
            // 首屏那次必须越过"别抢标签条"的守卫：那时候焦点是系统随手摆的
            applyFocus(force = firstPaint)
        }
    }

    // ------------------------------------------------------------ 焦点

    /**
     * 把 [navFocus] 落到某个具体的 View 上。
     *
     * **整个 Activity 只有这一处**为了"还原 / 跟随"去调 `requestFocus()`。
     * 别的地方要么是用户按键直接导致的（按 ↑ 进标签条、进搜索框），
     * 要么根本不该碰焦点。
     *
     * 以前是 14 处各自 `requestFocus()` + 11 处 `post/postDelayed`，彼此不知道
     * 对方存在，**最后执行的赢**。实测过：目标算对了、`requestFocus()` 也返回
     * true，屏幕上却是另一张卡 —— 因为后面还有个两层嵌套的 `post` 把它盖掉了。
     *
     * @param force 没有 [navFocus] 时也把焦点按回页面上。用在"焦点被系统丢到
     *              标签条上"之后：总得把它送回内容区，哪怕不知道是哪一张。
     */
    private fun applyFocus(force: Boolean = false) {
        // 菜单开着 / 正在输入：这时候的焦点是用户的，别抢
        if (topMenuShowing()) return
        val cur = currentFocus
        if (cur != null && isInside(cur, etSearch)) return
        // 焦点在标签条上说明用户正在挑标签（或者我们刚摆上去），别抢。
        // 只有在"换页 / 还原"这种明确要动焦点的时候（force）才越过这一条。
        if (!force && cur != null && isInside(cur, rvTabs)) return
        if (!force && navFocus == null) return

        val hit = resolveFocus(focusChain(), focusData())
        if (hit == null) {
            // 页面上还没有卡片（正在加载）：把焦点按在容器上，
            // 别让它飘到标签条、或者某个已经 hide 掉的列表里
            focusPageContainer()
            return
        }

        val rv = recyclerOf(hit.slot) ?: return
        // 已经在它身上就什么都别做。
        // 这条是给"滚到底自动加载下一页"用的：数据一到就会走到这里，
        // 那时候再滚一次会把用户手上的那张卡拽到屏幕中间。
        if (isCardFocused(rv, hit.index)) return

        if (focusCardAt(rv, hit.index)) {
            if (hit.slot == Slot.GRID) centerVertically(rvGrid, hit.index)
            return
        }
        // 卡片还没布局出来（刚从别的页面切回来，这一排刚 show()）：
        // 先等这一帧画完再试。**不能**上来就 scrollToPosition —— 那一排本来
        // 就停在原处，滚一下会把整排向左推一格，看着像"返回把列表跳了"。
        rv.doOnceAfterLayout {
            if (focusCardAt(rv, hit.index)) {
                if (hit.slot == Slot.GRID) centerVertically(rvGrid, hit.index)
            } else {
                // 真的不在可见范围里（比如几十集里退回来），才滚过去
                rv.scrollToPosition(hit.index)
                rv.doOnceAfterLayout {
                    if (focusCardAt(rv, hit.index) && hit.slot == Slot.GRID) {
                        centerVertically(rvGrid, hit.index)
                    }
                }
            }
        }
    }

    private fun isCardFocused(rv: RecyclerView, index: Int): Boolean {
        val f = currentFocus ?: return false
        val vh = rv.findViewHolderForAdapterPosition(index) ?: return false
        return rv.findContainingItemView(f) === vh.itemView
    }

    /**
     * 焦点候选，按优先级。
     *
     * 后两档是"上次打开的那部片"：冷启动、或者 navFocus 已经被清掉时，
     * 用户心里还记着刚才看的是哪一部。同一个 id 在两排里各试一次 ——
     * 看完的那一集会被从「继续观看」摘掉，但它还在「最近添加」里，
     * 那时候该落到下面那排，而不是"继续观看第一张"。
     */
    private fun focusChain(): List<FocusTarget?> = listOf(
        navFocus,
        FocusTarget(Slot.CONTINUE, App.session.lastItemId),
        FocusTarget(Slot.RECENT, App.session.lastItemId),
    )

    private fun focusData(): FocusData = object : FocusData {
        override fun isVisible(slot: Slot): Boolean = slotVisible(slot)
        override fun count(slot: Slot): Int = recyclerOf(slot)?.adapter?.itemCount ?: 0
        override fun indexOf(slot: Slot, id: String): Int = adapterIndexOf(slot, id)
    }

    private fun recyclerOf(slot: Slot): RecyclerView? = when (slot) {
        Slot.CONTINUE -> rvContinue
        Slot.RECENT -> rvRecent
        Slot.GRID -> rvGrid
        Slot.SEARCH -> rvSearch
    }

    private fun adapterIndexOf(slot: Slot, id: String): Int = when (slot) {
        Slot.CONTINUE -> continueAdapter.indexOfId(id)
        Slot.RECENT -> posterAdapter.indexOfId(id)
        Slot.GRID -> gridAdapter.indexOfId(id)
        Slot.SEARCH -> searchAdapter.indexOfId(id)
    }

    private fun itemIdAt(slot: Slot, pos: Int): String? = when (slot) {
        Slot.CONTINUE -> continueAdapter.itemAt(pos)?.id
        Slot.RECENT -> posterAdapter.itemAt(pos)?.id
        Slot.GRID -> gridAdapter.itemAt(pos)?.id
        Slot.SEARCH -> searchAdapter.itemAt(pos)?.id
    }

    /**
     * 这一块现在是不是真的显示着。
     *
     * 光看 View 的 visibility 不够：首页那两排和网格是两套页面，
     * 切换的中间态里两边都可能还是 VISIBLE。所以要连"当前在哪一页"一起判。
     */
    private fun slotVisible(slot: Slot): Boolean = when (slot) {
        Slot.CONTINUE -> isHomeTab() && rvContinue.visibility == View.VISIBLE
        Slot.RECENT -> isHomeTab() && rvRecent.visibility == View.VISIBLE
        Slot.GRID -> !isHomeTab() && rvGrid.visibility == View.VISIBLE
        Slot.SEARCH -> currentTab.key == TAB_SEARCH && rvSearch.visibility == View.VISIBLE
    }

    /** 某个 View 属于哪个列表；不在任何列表的卡片上返回 null */
    private fun slotOf(v: View): Slot? = when {
        isInside(v, rvContinue) -> Slot.CONTINUE
        isInside(v, rvRecent) -> Slot.RECENT
        isInside(v, rvGrid) -> Slot.GRID
        isInside(v, rvSearch) -> Slot.SEARCH
        else -> null
    }

    private fun slotOfFocusedView(): Slot? = currentFocus?.let { slotOf(it) }

    /**
     * 焦点一变就记下来。
     *
     * 挂在全局焦点监听上（和工具条淡出同一个回调），比 onPause 现取可靠：
     * 起 Activity 的过程中 currentFocus 可能已经是 null，实测第二次就取不到，
     * 以前只好在 openItem 里再提前记一份 —— 现在不需要了。
     *
     * 只记"落在某张卡上"的情况。焦点停在 RecyclerView 自己身上（数据还没到）、
     * 或者跑到标签条/输入框上，都不算"用户在哪张卡上"，不该覆盖上一次的。
     */
    private fun recordFocus(v: View?) {
        if (v == null) return
        val slot = slotOf(v) ?: return
        val rv = recyclerOf(slot) ?: return
        val pos = itemPosition(rv, v)
        if (pos < 0) return
        val id = itemIdAt(slot, pos) ?: return
        navFocus = FocusTarget(slot, id)
    }

    /**
     * 页面上还没有卡片时，把焦点按在容器上。
     *
     * 不这么做的话，系统会自己找"第一个能聚焦的控件" —— 也就是标签条第 0 格
     * （搜索）。表现就是"焦点在搜索上闪一下"，严重时按 OK 真跳过去。
     */
    private fun focusPageContainer() {
        allowTabFocus(false)
        when {
            drillStack.isNotEmpty() || currentTab.isLibrary -> rvGrid.requestFocus()
            currentTab.key == TAB_SEARCH -> etSearch.requestFocus()
            else -> {
                val rv = if (rvContinue.visibility == View.VISIBLE) rvContinue else rvRecent
                if (!focusCardAt(rv, 0)) rv.requestFocus()
            }
        }
    }

    /** @return 真的把焦点放到第 [index] 张卡上了没有 */
    private fun focusCardAt(rv: RecyclerView, index: Int): Boolean {
        val vh = rv.findViewHolderForAdapterPosition(index) ?: return false
        return vh.itemView.requestFocus()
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
        // 缓存是进程级的，换账号/退登之后必须清掉 —— 否则重新登录会先看到
        // 上一个账号的片库列表
        PageStore.clear()
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    // ------------------------------------------------------------ 设置

    private fun openSettings() {
        val hidden = App.session.hiddenLibraryCount
        val tabLabel = if (hidden > 0) "顶部标签（已隐藏 $hidden 个）" else "顶部标签"
        val labels = arrayOf(
            "字幕：${App.session.subtitleModeLabel}",
            tabLabel,
            "标签顺序",
            "媒体库默认排序 / 筛选",
            "高级设置",
            "重新登录",
        )
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("设置")
            .setItems(labels) { dialog, which ->
                dialog.dismiss()
                when (which) {
                    0 -> {
                        // 自动 → 一直开 → 一直关 → 自动
                        App.session.subtitleMode = (App.session.subtitleMode + 1) % 3
                        toast("字幕：${App.session.subtitleModeLabel}")
                    }

                    1 -> openTabVisibility()

                    2 -> openTabOrder()

                    3 -> openLibraryDefaults()

                    4 -> openAdvancedSettings()

                    5 -> {
                        App.session.logout()
                        App.repo.invalidate()
                        goLogin()
                    }
                }
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    /** 技术类选项收进二级菜单，首页设置只留老人真正常用的几项 */
    private fun openAdvancedSettings() {
        val showAllLabel = if (App.session.showAll) "隐藏可能播不了的片" else "显示全部影片"
        val layout = App.layoutPreset
        val source = App.sourcePreset
        val poster = App.posterPreset
        val labels = arrayOf(
            showAllLabel,
            "设备 ID：${App.session.deviceId}",
            "界面密度：${layout.label}",
            "选源策略：${source.label}",
            "海报清晰度：${poster.label}",
            "运行信息",
        )
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("高级设置")
            .setItems(labels) { dialog, which ->
                dialog.dismiss()
                when (which) {
                    0 -> {
                        App.session.showAll = !App.session.showAll
                        refreshAll()
                    }
                    1 -> editDeviceId()
                    2 -> {
                        val next = LayoutPreset.next(layout)
                        App.session.layoutPreset = next.name
                        toast("界面密度：${next.label}")
                        recreate()
                    }
                    3 -> {
                        val next = SourcePreset.next(source)
                        App.session.sourcePreset = next.name
                        CodecLabel.clear()
                        refreshAll()
                        toast("选源策略：${next.label}")
                    }
                    4 -> {
                        val next = PosterPreset.next(poster)
                        App.session.posterPreset = next.name
                        toast("海报清晰度：${next.label}")
                        recreate()
                    }
                    5 -> showDiagnostics()
                }
            }
            .setNegativeButton("返回", null)
            .show()
    }

    private fun showDiagnostics() {
        val text = diagnosticsText()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("运行信息")
            .setMessage(text)
            .setNeutralButton("导出") { _, _ -> exportDiagnostics(text) }
            .setPositiveButton("关闭", null)
            .show()
    }

    /** 导出成文件：电视上没法"分享"，落本地 + 显示路径最实在 */
    private fun exportDiagnostics(text: String) {
        val file = Diagnostics.export(this, text)
        if (file == null) {
            toast("导出失败")
        } else {
            toast("已导出：${file.absolutePath}")
        }
    }

    private fun diagnosticsText(): String {
        val caps = App.capabilities
        val profile = App.runtimeProfile
        val display = displayProfile()
        val dm = resources.displayMetrics
        val link = App.linkMbps?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "未探测"
        val server = runCatching { App.repo.server.profile }.getOrNull()
        return buildString {
            append("运行时档位：").append(profile.name).append('\n')
            append("屏幕：").append(dm.widthPixels).append('x').append(dm.heightPixels)
                .append(" @").append(String.format(java.util.Locale.US, "%.2f", dm.density)).append('\n')
            append("界面密度：").append(App.layoutPreset.label)
                .append("（放大 ").append(String.format(java.util.Locale.US, "%.2f", display.scale))
                .append("×，").append(display.gridSpan).append(" 列）\n")
            append("低密度大屏：").append(display.lowDensityLarge).append('\n')
            append("选源：").append(App.sourcePreset.label).append('\n')
            append("海报：").append(App.posterPreset.label).append('\n')
            if (server != null) {
                append("服务端：").append(server.kind.name)
                    .append("（图片需要 tag=").append(server.imageTagRequired)
                    .append("，直链=").append(server.directStreamUrl.name).append("）\n")
            }
            append("Android API：").append(caps.apiLevel).append('\n')
            append("64 位：").append(caps.is64Bit).append('\n')
            append("堆内存：").append(caps.memoryClassMb).append(" MB\n")
            append("编解码器：").append(caps.videoCodecs.size + caps.audioCodecs.size).append('\n')
            append("HDR：").append(caps.supportsHdr).append('\n')
            append("链路探测：").append(link).append(" Mbps\n\n")
            append(Diagnostics.dump())
        }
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

    // ------------------------------------------------------------ 标签顺序

    /**
     * 排顶部标签的顺序，常用的挪到前面。
     *
     * 只列当前显示着的库 —— 被藏掉的库根本不在标签条上，排它没有意义。
     * 存的是库 id，服务商改名不影响；顺序表里没有的库（以后新加的）排到最后。
     */
    private fun openTabOrder() {
        val libs = App.repo.cachedLibraries().orEmpty()
            .filterNot { App.session.isLibraryHidden(it.id) }
        if (libs.isEmpty()) {
            toast("还没读到媒体库，等一下再试")
            return
        }
        TabOrderDialog(
            context = this,
            libraries = libs,
            order = App.session.tabOrder(),
            onApply = { ids ->
                App.session.setTabOrder(ids)
                // 重建标签条：buildTabs 按 key 认当前页，位置变了不会被踢回首页
                buildTabs(App.repo.cachedLibraries().orEmpty())
                toast("标签顺序已保存")
            },
        ).show()
    }

    // ------------------------------------------------------------ 媒体库默认值

    /**
     * 给每个媒体库配"默认排序 / 默认筛选"，配一次长期生效。
     *
     * 这是给"家里老人用"准备的一次性设置：把"电影"固定成"国产 + 按添加日期"，
     * 他每次进标签看到的就是能看的、新加的，不用在一堆外国片里翻。
     */
    private fun openLibraryDefaults() {
        val libs = App.repo.cachedLibraries().orEmpty()
            .filterNot { App.session.isLibraryHidden(it.id) }
        if (libs.isEmpty()) {
            toast("还没读到媒体库，等一下再试")
            return
        }
        val labels = libs.map { l ->
            val sort = sortOptions[librarySortIndex(l.id)].label
            "${l.name}：$sort · ${describeFilter(App.session.libraryFilter(l.id))}"
        }.toTypedArray()

        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("媒体库默认排序 / 筛选")
            .setItems(labels) { d, which ->
                d.dismiss()
                openLibraryDefaultEditor(libs[which])
            }
            .setNegativeButton("返回", null)
            .show()
    }

    private fun librarySortIndex(libId: String): Int =
        (App.session.librarySort(libId) ?: defaultSortIndex)
            .coerceIn(0, sortOptions.lastIndex)

    private fun describeFilter(f: LibraryFilter?): String {
        if (f == null || !f.active) return "不限"
        val parts = ArrayList<String>()
        if (f.genres.isNotEmpty()) parts.add(f.genres.sorted().joinToString("+"))
        if (f.languages.isNotEmpty()) parts.add(f.languages.sorted().joinToString("+"))
        when (f.played) {
            "IsUnplayed" -> parts.add("没看过")
            "IsPlayed" -> parts.add("看过的")
        }
        if (f.recentMonths > 0) parts.add("最近 ${f.recentMonths} 个月")
        if (f.year > 0) parts.add("${f.year} 年")
        if (f.beforeYear > 0) parts.add("${f.beforeYear} 年以前")
        return parts.joinToString(" · ")
    }

    private fun openLibraryDefaultEditor(lib: BaseItem) {
        val sortIdx = librarySortIndex(lib.id)
        val filter = App.session.libraryFilter(lib.id)
        val labels = arrayOf(
            "默认排序：${sortOptions[sortIdx].label}",
            "默认筛选：${describeFilter(filter)}",
            "清除这个库的默认值",
        )
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(lib.name)
            .setItems(labels) { d, which ->
                d.dismiss()
                when (which) {
                    0 -> pickLibrarySort(lib)
                    1 -> editLibraryFilter(lib)
                    2 -> {
                        App.session.clearLibraryPrefs(lib.id)
                        applyLibraryDefaults(lib.id)
                        toast("${lib.name}：已恢复默认")
                    }
                }
            }
            .setNegativeButton("返回", null)
            .show()
    }

    private fun pickLibrarySort(lib: BaseItem) {
        val checked = librarySortIndex(lib.id)
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("${lib.name} 默认排序")
            .setSingleChoiceItems(sortOptions.map { it.label }.toTypedArray(), checked) { d, which ->
                App.session.setLibrarySort(lib.id, which)
                d.dismiss()
                applyLibraryDefaults(lib.id)
                toast("默认排序：${sortOptions[which].label}")
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun editLibraryFilter(lib: BaseItem) {
        val cached = genreCache[lib.id]
        if (cached != null) {
            showLibraryFilterDialog(lib, cached)
            return
        }
        // 类型表没取过：先取再开面板。设置里没有网格页那套"先开再补"的兜底，
        // 索性等一下，读一次之后就一直有缓存了
        toast("正在读取类型…")
        scope.launch {
            val g = try {
                withContext(Dispatchers.IO) { App.repo.genres(lib.id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                emptyList()
            }
            genreCache[lib.id] = g
            showLibraryFilterDialog(lib, g)
        }
    }

    private fun showLibraryFilterDialog(lib: BaseItem, genres: List<String>) {
        FilterDialog(
            context = this,
            current = App.session.libraryFilter(lib.id) ?: LibraryFilter.NONE,
            genres = genres,
            onApply = { next ->
                App.session.setLibraryFilter(lib.id, next)
                applyLibraryDefaults(lib.id)
                toast("${lib.name} 默认筛选：${describeFilter(next)}")
            },
        ).show()
    }

    /**
     * 改完某个库的默认值之后，让新值立刻生效。
     *
     * 必须先清掉"本次会话里手动改过的"覆盖 —— 覆盖的优先级比默认值高，
     * 不清的话设置里改完回去一看没变，会以为设置没保存。
     * 缓存 key 里含排序和筛选，所以这个库的分页缓存也一起作废。
     */
    private fun applyLibraryDefaults(libId: String) {
        val key = "lib:$libId"
        tabSort.remove(key)
        tabFilter.remove(key)
        PageStore.dropWhere { it.startsWith("tab:$key:") }
        if (currentTab.key == key) {
            gridKey = null
            showCurrentPage()
            focusTab(currentTabIndex)
        }
    }

    /** 改了"显示全部"或设备 id：缓存全部作废，媒体库也重新拉一次 */
    private fun refreshAll() {
        PageStore.clear()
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

    private fun friendly(e: Throwable): String = when {
        e is EmbyException && e.isDeviceRejected ->
            "这台电视还没开通播放权限\n（设备 ID：${App.session.deviceId}）\n请把这个 ID 发给服务商"

        e is EmbyException -> e.message ?: "服务器返回了错误"
        e is java.net.SocketTimeoutException -> "网络有点慢，连不上服务器"
        e is java.net.UnknownHostException -> "找不到服务器，检查一下网络"
        else -> "加载失败：${e.message ?: e.javaClass.simpleName}"
    }
}
