package com.remby.tv.ui.home

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.view.ViewTreeObserver
import android.view.WindowManager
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
import com.remby.tv.settings.LanguagePref
import com.remby.tv.settings.LayoutPreset
import com.remby.tv.settings.PosterPreset
import com.remby.tv.settings.SkipOutro
import com.remby.tv.settings.SourcePreset
import com.remby.tv.ui.common.allowOverflow
import com.remby.tv.ui.common.autoIme
import com.remby.tv.ui.common.displayProfile
import com.remby.tv.ui.common.doOnceAfterLayout
import com.remby.tv.ui.common.dp
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.qrBitmap
import com.remby.tv.ui.common.hideIme
import com.remby.tv.ui.common.showIme
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.toast
import com.remby.tv.ui.common.tvFocusScale
import com.remby.tv.ui.common.Version
import com.remby.tv.ui.detail.DetailActivity
import com.remby.tv.ui.detail.SeriesActivity
import com.remby.tv.ui.login.LoginActivity
import com.remby.tv.util.formatDuration
import com.remby.tv.util.resumePositionMs
import com.remby.tv.util.ticksToMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeActivity : Activity() {

    companion object {
        const val EXTRA_CRASH_RESTART = "crash_restart"
        const val EXTRA_CRASH_PLAYBACK = "crash_playback"

        private const val BACK_EXIT_WINDOW = 2200L

        private const val PAGE_SIZE = 60

        private const val MIN_FILL = 14

        private const val SEARCH_DEBOUNCE = 450L

        private const val SEARCH_CAP = 20

        private const val TAB_HOME = "home"
        private const val TAB_SEARCH = "search"

        private const val SS_NAV = "ui.nav"

        private const val TAB_DWELL_MS = 700L

        private const val TAB_MOVE_WINDOW_MS = 500L

        private const val BAR_ANIM_MS = 140L

        private const val VISIBLE_SLACK = 2

        private const val DEFER_FALLBACK_MS = 48L

        private const val TAB_SETTLE_TRIES = 2

        private const val FOCUS_RECOVER_MS = 200L
    }

    private val gridSpan: Int by lazy { displayProfile().gridSpan }

    private data class Drill(
        val id: String,
        val title: String,
        val types: String,
        val recursive: Boolean,
        val sortBy: String,
        val anchorId: String = "",
        val anchorSlot: Slot? = null,
    )

    private sealed interface TabInput {
        data object None : TabInput

        data class Picking(val at: Long) : TabInput

        data object PlacedByUs : TabInput
    }

    private data class NavSnapshot(
        val tabKey: String,
        val levels: List<Drill>,
        val focus: FocusTarget?,
        val openedId: String?,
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
            putString(K_OPENED_ID, openedId)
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
            private const val K_OPENED_ID = "opened"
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
                    openedId = b.getString(K_OPENED_ID),
                    searchTerm = b.getString(K_SEARCH_TERM).orEmpty(),
                    sort = sort,
                    filter = filter,
                )
            }
        }
    }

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
    private lateinit var miSwitchUser: TextView
    private lateinit var miLogout: TextView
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

    private val searchBridge = LanBridge()
    private var searchQrJob: Job? = null

    private lateinit var tabAdapter: TabAdapter
    private var tabs: List<TabItem> = emptyList()
    private var currentTabIndex = 0

    private val drillStack = ArrayList<Drill>()

    private var gridKey: String? = null

    private val tabSort = HashMap<String, Int>()
    private val tabFilter = HashMap<String, LibraryFilter>()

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

    private var barHidden = false
    private var lastBackAt = 0L

    private var searchTerm = ""
    private var tabSwitchJob: Job? = null

    private var searchBoxWanted = false

    private var tabInput: TabInput = TabInput.None

    private var tabFocusAllowed = true

    private var navFocus: FocusTarget? = null
    private var restoreTarget: FocusTarget? = null
    private var restoreArmed = false
    private var restoredOpenedId: String? = null
    private var focusRecoverAt = 0L
    private var gridScrollDown = true

    private var pendingTabKey: String? = null

    private var shownAccount: String? = null
    private var authExpired = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!App.session.isLoggedIn) {
            goLogin()
            return
        }

        shownAccount = App.session.current?.key

        savedInstanceState?.let {
            restoreNav(it)
            restoreArmed = true
        }
        PageStore.resetTransient()

        setContentView(R.layout.activity_home)
        bindViews()
        setupHome()
        setupGrid()
        setupSearch()
        setupTabs()
        setupToolbarDim()
        setupFocusGuard()

        buildTabs(App.repo.cachedLibraries().orEmpty())
        if (drillStack.isEmpty() && navFocus == null) focusTab(currentTabIndex)
        loadLibrariesFromServer()

        if (intent?.getBooleanExtra(EXTRA_CRASH_RESTART, false) == true) {
            val duringPlayback = intent.getBooleanExtra(EXTRA_CRASH_PLAYBACK, false)
            toast(
                if (duringPlayback) getString(R.string.home_back_home_playback)
                else getString(R.string.home_back_home)
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle(SS_NAV, snapshotNav().toBundle())
    }

    private fun snapshotNav() = NavSnapshot(
        tabKey = currentTab.key,
        levels = drillStack.toList(),
        focus = navFocus,
        openedId = currentPageKey()?.let { PageStore.get(it)?.openedId },
        searchTerm = searchTerm,
        sort = HashMap(tabSort),
        filter = HashMap(tabFilter),
    )

    private fun restoreNav(state: Bundle) {
        val snap = state.getBundle(SS_NAV)?.let { NavSnapshot.fromBundle(it) } ?: return

        tabSort.clear()
        tabSort.putAll(snap.sort)
        tabFilter.clear()
        tabFilter.putAll(snap.filter)

        drillStack.clear()
        drillStack.addAll(snap.levels)

        navFocus = snap.focus
            ?: if (snap.levels.isNotEmpty()) FocusTarget(Slot.GRID) else null
        restoredOpenedId = snap.openedId
        searchTerm = snap.searchTerm
        pendingTabKey = snap.tabKey
    }

    override fun onResume() {
        super.onResume()
        if (!App.session.isLoggedIn) return

        if (App.session.current?.key != shownAccount) {
            resetForNewUser()
            return
        }

        val cached = App.repo.cachedHome()
        if (homeShown && cached != null) {
            renderHome(cached, keepFocus = true)
        } else {
            loadHome(force = false)
        }
        if (!isHomeTab()) applyFocus()

        if (currentTab.key == TAB_SEARCH && searchIdle.visibility == View.VISIBLE) {
            ensureSearchQr()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        if (restoreTarget != null) applyFocus(force = true)
        val cur = currentFocus
        if (cur != null && isInside(cur, etSearch) && !searchBoxWanted) {
            bounceOffSearchBox()
        }
    }

    override fun onPause() {
        rememberGridScroll()
        rememberSearchScroll()

        if (topMenuShowing()) {
            menuPanel.animate().cancel()
            menuPanel.hide()
            menuPanel.alpha = 1f
            menuPanel.translationY = 0f
        }
        searchQrJob?.cancel()
        searchBridge.stop()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        restoreTarget = null
        if (focusLost()) {
            val restored = recoverLostGridFocus(allowNoFocus = true)
            if (restored && isNavKey(keyCode)) return true
        }
        if (topMenuShowing()) {
            when (keyCode) {
                KeyEvent.KEYCODE_BACK -> {
                    hideTopMenu()
                    return true
                }

                KeyEvent.KEYCODE_DPAD_UP -> {
                    moveTopMenuFocus(-1)
                    return true
                }

                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    moveTopMenuFocus(1)
                    return true
                }

                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                -> return true
            }
            return super.onKeyDown(keyCode, event)
        }

        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (popDrill()) return true

            val onTabs = currentFocus?.let { isInside(it, rvTabs) } == true
            if (!onTabs) {
                focusTab(currentTabIndex)
                return true
            }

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
                toast(getString(R.string.home_exit_hint))
            }
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            tabInput = TabInput.None
            val f = currentFocus
            if (f != null && isInside(f, rvTabs)) {
                tabInput = TabInput.Picking(SystemClock.elapsedRealtime())
            }
            if (f != null && (isInside(f, rvContinue) || isInside(f, rvRecent))) {
                val rv = if (isInside(f, rvContinue)) rvContinue else rvRecent
                val pos = itemPosition(rv, f)
                val last = (rv.adapter?.itemCount ?: 0) - 1
                val left = keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                if (pos >= 0 && ((left && pos <= 0) || (!left && pos >= last))) {
                    toast(if (left) getString(R.string.home_left_edge) else getString(R.string.home_right_edge))
                    return true
                }
            }
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            val f = currentFocus
            if (f != null && isInside(f, rvTabs)) {
                showTopMenu()
                return true
            }
            if (handleUpFromContent()) return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleUpFromContent(): Boolean {
        val f = currentFocus ?: return false
        when {
            drillStack.isNotEmpty() -> {
                if (!isInside(f, rvGrid)) return false
                val pos = itemPosition(rvGrid, f)
                if (pos >= 0 && pos !in 0 until gridSpan) return false
            }

            currentTab.key == TAB_HOME -> {
                val inTopRow = isInside(f, rvContinue) ||
                    (rvContinue.visibility != View.VISIBLE && isInside(f, rvRecent))
                if (!inTopRow) return false
            }

            currentTab.key == TAB_SEARCH -> {
                if (!isInside(f, rvSearch)) return false
                val pos = itemPosition(rvSearch, f)
                if (pos >= 0 && pos !in 0 until gridSpan) return false
                wakeSearchBox()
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

    private fun isNavKey(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER,
        -> true

        else -> false
    }

    private fun setupFocusGuard() {
        window.decorView.viewTreeObserver.addOnGlobalLayoutListener {
            recoverLostGridFocus(allowNoFocus = false)
        }
    }

    private fun contentGrid(): RecyclerView? = when {
        rvGrid.visibility == View.VISIBLE -> rvGrid
        pageSearch.visibility == View.VISIBLE && rvSearch.visibility == View.VISIBLE -> rvSearch
        else -> null
    }

    private fun isOutsideTarget(v: View): Boolean =
        isInside(v, rvTabs) || isInside(v, topBar) || isInside(v, menuPanel) || isInside(v, etSearch)

    private fun focusLost(): Boolean {
        val focused = currentFocus ?: return true
        return focused === contentGrid()
    }

    private fun recoverLostGridFocus(allowNoFocus: Boolean): Boolean {
        if (!hasWindowFocus() || topMenuShowing()) return false
        val rv = contentGrid() ?: return false
        val inner = rv.findFocus()
        if (inner != null && inner !== rv) return false

        val focused = window.decorView.findFocus()
        if (focused == null) {
            if (!allowNoFocus) return false
        } else if (isOutsideTarget(focused)) {
            return false
        }

        val now = SystemClock.elapsedRealtime()
        if (now - focusRecoverAt < FOCUS_RECOVER_MS) return false
        val slot = if (rv === rvSearch) Slot.SEARCH else Slot.GRID
        val index = recoveryIndex(rv, slot)
        if (index < 0) return false
        val id = itemIdAt(slot, index) ?: return false

        focusRecoverAt = now
        navFocus = FocusTarget(slot, id)
        applyFocus(force = true)
        return true
    }

    private fun recoveryIndex(rv: RecyclerView, slot: Slot): Int {
        val last = navFocus?.takeIf { it.slot == slot }?.itemId
        val saved = if (last != null) adapterIndexOf(slot, last) else -1
        if (saved >= 0 && fullyVisible(rv, saved)) return saved
        val anchor = if (gridScrollDown) lastFullyVisible(rv) else firstFullyVisible(rv)
        if (anchor < 0) return firstFullyVisible(rv)
        if (saved < 0) return anchor
        val span = (rv.layoutManager as? GridLayoutManager)?.spanCount ?: 1
        if (span <= 1) return anchor
        val sameColumn = anchor - anchor % span + saved % span
        val count = rv.adapter?.itemCount ?: 0
        return if (sameColumn < count && fullyVisible(rv, sameColumn)) sameColumn else anchor
    }

    private fun bindViews() {
        topBar = findViewById(R.id.topBar)
        content = findViewById(R.id.content)
        tvGreeting = findViewById(R.id.tvGreeting)
        rvTabs = findViewById(R.id.rvTabs)
        menuPanel = findViewById(R.id.menuPanel)
        miSort = findViewById(R.id.miSort)
        miFilter = findViewById(R.id.miFilter)
        miSettings = findViewById(R.id.miSettings)
        miSwitchUser = findViewById(R.id.miSwitchUser)
        miLogout = findViewById(R.id.miLogout)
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
        continueAdapter = ContinueAdapter(
            onClick = { openItem(it) },
            onLongClick = { showResumeMenu(it) },
        )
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

    @SuppressLint("InvalidSetHasFixedSize")
    private fun setupGrid() {
        gridAdapter = GridAdapter(
            onClick = { openItem(it) },
            onLoadMore = { loadMoreGrid() },
        )
        rvGrid.layoutManager = GridLayoutManager(this, gridSpan)
        rvGrid.isSaveEnabled = false
        rvGrid.adapter = gridAdapter
        rvGrid.itemAnimator = null
        rvGrid.setHasFixedSize(true)
        allowScaledOverflow(rvGrid)
        setupAutoHideBar(rvGrid)
        rvGrid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy != 0) {
                    gridScrollDown = dy > 0
                    rememberGridScroll()
                }
            }

            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    recoverLostGridFocus(allowNoFocus = false)
                }
            }
        })
    }

    @SuppressLint("InvalidSetHasFixedSize")
    private fun setupSearch() {
        searchAdapter = GridAdapter(
            onClick = { openItem(it) },
            onLoadMore = { if (currentTab.key == TAB_SEARCH) loadSearchPage(reset = false) },
        )
        rvSearch.layoutManager = GridLayoutManager(this, gridSpan)
        rvSearch.isSaveEnabled = false
        rvSearch.adapter = searchAdapter
        rvSearch.itemAnimator = null
        rvSearch.setHasFixedSize(true)
        allowScaledOverflow(rvSearch)
        setupAutoHideBar(rvSearch)
        rvSearch.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy != 0) {
                    gridScrollDown = dy > 0
                    rememberSearchScroll()
                }
            }

            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    recoverLostGridFocus(allowNoFocus = false)
                }
            }
        })

        if (searchTerm.isNotEmpty()) etSearch.setText(searchTerm)
        syncSearchBoxFocusable()

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val term = s?.toString()?.trim().orEmpty()
                if (etSearch.isFocused) searchBoxWanted = true
                etSearch.removeCallbacks(searchTick)
                if (term.isEmpty()) {
                    resetSearch()
                    searchAdapter.clear()
                    syncSearchBoxFocusable()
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

        etSearch.autoIme()
        etSearch.setOnClickListener { wakeSearchBox() }
        etSearch.setOnKeyListener { _, keyCode, event ->
            val ok = keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                keyCode == KeyEvent.KEYCODE_ENTER ||
                keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
            if (!ok) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_UP) etSearch.showIme(0L)
            true
        }

        searchBridge.onSubmit = { form ->
            runOnUiThread {
                val q = form["q"].orEmpty().trim()
                if (q.isNotEmpty() && currentTab.key == TAB_SEARCH) {
                    etSearch.setText(q)
                    etSearch.setSelection(q.length)
                    etSearch.removeCallbacks(searchTick)
                    hideSearchIdle()
                    startSearch(q)
                    toast(getString(R.string.home_phone_query, q))
                }
            }
        }
    }

    private val searchTick = Runnable {
        val term = etSearch.text.toString().trim()
        if (term.isNotEmpty()) startSearch(term)
    }

    private fun showSearchIdle() {
        if (currentTab.key != TAB_SEARCH || drillStack.isNotEmpty()) {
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

    private fun syncSearchBoxFocusable() {
        val want = searchBoxWanted || (searchTerm.isEmpty() && searchAdapter.isEmpty())
        if (etSearch.isFocusable == want) return
        if (!want && etSearch.isFocused) return
        etSearch.isFocusable = want
    }

    private fun wakeSearchBox() {
        searchBoxWanted = true
        syncSearchBoxFocusable()
        if (etSearch.requestFocus()) return
        searchBoxWanted = false
        syncSearchBoxFocusable()
    }

    private fun bounceOffSearchBox() {
        etSearch.hideIme()
        val idx = firstFullyVisible(rvSearch)
        if (idx >= 0 && focusCardAt(rvSearch, idx)) return
        applyFocus(force = true)
    }

    private fun ensureSearchQr() {
        if (searchQrJob?.isActive == true) return
        if (searchBridge.active && searchBridge.mode == LanBridge.Mode.SEARCH &&
            searchQrBlock.visibility == View.VISIBLE
        ) return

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
                searchBridge.stop()
                throw e
            }

            if (url == null) {
                searchQrBlock.hide()
                return@launch
            }
            val bmp = withContext(Dispatchers.Default) { qrBitmap(url, size) }
            if (bmp == null) {
                searchQrBlock.hide()
                return@launch
            }
            if (currentTab.key != TAB_SEARCH) {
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
        miSwitchUser.tvFocusScale(1.02f)
        miSwitchUser.setOnClickListener {
            hideTopMenu()
            openUserSwitch()
        }
        miLogout.tvFocusScale(1.02f)
        miLogout.setOnClickListener {
            hideTopMenu()
            App.session.logout()
            App.repo.invalidate()
            goLogin()
        }
    }

    private fun showTopMenu() {
        if (menuPanel.visibility == View.VISIBLE) return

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

        val first = if (forLibrary) miSort else miSettings
        if (!first.requestFocus()) {
            first.doOnceAfterLayout { first.requestFocus() }
        }
    }

    private fun hideTopMenu() {
        if (menuPanel.visibility != View.VISIBLE) return
        menuPanel.animate().cancel()
        menuPanel.alpha = 1f
        menuPanel.translationY = 0f
        focusTab(currentTabIndex)
        menuPanel.hide()
    }

    private fun topMenuShowing(): Boolean = menuPanel.visibility == View.VISIBLE

    private fun menuItems(): List<View> = listOfNotNull(
        miSort.takeIf { it.visibility == View.VISIBLE },
        miFilter.takeIf { it.visibility == View.VISIBLE },
        miSettings,
        miSwitchUser,
        miLogout,
    )

    private fun moveTopMenuFocus(delta: Int) {
        val items = menuItems()
        val from = items.indexOf(currentFocus)
        val to = from + delta
        if (from < 0 || to !in items.indices) {
            hideTopMenu()
            return
        }
        items[to].requestFocus()
    }

    private data class SortOption(val by: String, val order: String, val label: String)

    private val sortOptions by lazy { listOf(
        SortOption("SortName", "Ascending", getString(R.string.home_name)),
        SortOption("DateCreated", "Descending", getString(R.string.home_recent)),
        SortOption("ProductionYear", "Descending", getString(R.string.home_year)),
        SortOption("CommunityRating", "Descending", getString(R.string.home_rating)),
    ) }

    private val defaultSortIndex = 1

    private fun libIdOf(tabKey: String): String? =
        tabKey.removePrefix("lib:").takeIf { it != tabKey && it.isNotEmpty() }

    private fun sortOf(tabKey: String): SortOption {
        val idx = tabSort[tabKey]
            ?: libIdOf(tabKey)?.let { App.session.librarySort(it) }
            ?: defaultSortIndex
        return sortOptions[idx.coerceIn(0, sortOptions.lastIndex)]
    }

    private fun sortIndexOf(tabKey: String): Int {
        val idx = tabSort[tabKey]
            ?: libIdOf(tabKey)?.let { App.session.librarySort(it) }
            ?: defaultSortIndex
        return idx.coerceIn(0, sortOptions.lastIndex)
    }

    private fun openSortPicker() {
        val tab = currentTab
        if (!tab.isLibrary) return
        val checked = sortIndexOf(tab.key)

        var picked = -1
        val dlg = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(R.string.home_sort))
            .setSingleChoiceItems(sortOptions.map { it.label }.toTypedArray(), checked) { d, which ->
                picked = which
                d.dismiss()
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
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
            loadGenres(pid)
        }

        FilterDialog(
            context = this,
            current = currentFilter(),
            genres = genres.orEmpty(),
            onApply = { next ->
                if (next != currentFilter()) {
                    tabFilter[tab.key] = next
                    reloadGridForSortFilter()
                } else {
                    focusTab(currentTabIndex)
                }
            },
        ).show()
    }

    private fun loadGenres(pid: String) {
        if (genreCache.containsKey(pid) || !genreLoading.add(pid)) return
        scope.launch {
            try {
                genreCache[pid] = withContext(Dispatchers.IO) { App.repo.genres(pid) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
            } finally {
                genreLoading.remove(pid)
            }
        }
    }

    private fun reloadGridForSortFilter() {
        val prefix = "tab:${currentTab.key}:"
        PageStore.dropWhere { it.startsWith(prefix) }
        gridKey = null
        showCurrentPage()
        focusTab(currentTabIndex)
    }

    private fun hasCachedGrid(tab: TabItem): Boolean {
        if (tab.parentId == null) return false
        return PageStore.get(tabGridKey(tab))?.items?.isNotEmpty() == true
    }

    private fun searchKey(term: String): String = "search:$term"

    private fun searchPageKey(): String? = searchTerm.takeIf { it.isNotEmpty() }?.let(::searchKey)

    private fun tabGridKey(tab: TabItem): String {
        val sort = sortOf(tab.key)
        val filter = filterOf(tab.key)
        return "tab:${tab.key}:${sort.by}:${sort.order}:${filter.key()}"
    }

    private fun scheduleTabSync() {
        rvTabs.post {
            val input = tabInput
            tabInput = TabInput.None
            val fromKey = input is TabInput.Picking &&
                SystemClock.elapsedRealtime() - input.at <= TAB_MOVE_WINDOW_MS

            if (!fromKey) {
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
            tabSwitchJob?.cancel()
            val tab = tabs.getOrNull(idx)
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
        val keepTabFocus = currentFocus?.let { isInside(it, rvTabs) } == true
        currentTabIndex = index
        drillStack.clear()
        restoreTarget = null
        restoredOpenedId = null
        navFocus = if (keepTabFocus) null else initialFocusFor(currentTab)
        tabAdapter.setSelected(index)
        showCurrentPage(forceFocus = !keepTabFocus)
        if (keepTabFocus) focusTab(index) else allowTabFocus(false)
    }

    private fun initialFocusFor(tab: TabItem): FocusTarget {
        if (tab.key != TAB_SEARCH) return FocusTarget(Slot.GRID)
        val pos = firstFullyVisible(rvSearch)
        return FocusTarget(Slot.SEARCH, if (pos >= 0) searchAdapter.itemAt(pos)?.id else null)
    }

    private fun firstFullyVisible(rv: RecyclerView): Int {
        val lm = rv.layoutManager as? LinearLayoutManager ?: return -1
        val first = lm.findFirstVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION) return -1
        val last = lm.findLastVisibleItemPosition()
        for (i in first..last) if (fullyVisible(rv, i)) return i
        return -1
    }

    private fun lastFullyVisible(rv: RecyclerView): Int {
        val lm = rv.layoutManager as? LinearLayoutManager ?: return -1
        val first = lm.findFirstVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION) return -1
        val last = lm.findLastVisibleItemPosition()
        for (i in last downTo first) if (fullyVisible(rv, i)) return i
        return -1
    }

    private fun afterLayoutOnce(v: View, action: () -> Unit) {
        var done = false
        val run = Runnable {
            if (done) return@Runnable
            done = true
            action()
        }
        v.doOnceAfterLayout { run.run() }
        v.postDelayed(run, DEFER_FALLBACK_MS)
    }

    private fun focusTab(index: Int) {
        if (index !in tabs.indices) return
        tabInput = TabInput.PlacedByUs
        allowTabFocus(true)
        if (focusTabAt(index)) return
        afterLayoutOnce(rvTabs) { settleTab(index, TAB_SETTLE_TRIES) }
    }

    private fun settleTab(index: Int, tries: Int) {
        if (focusTabAt(index)) return
        if (rvTabs.childCount == 0) {
            if (tries > 0) afterLayoutOnce(rvTabs) { settleTab(index, tries - 1) }
            return
        }
        rvTabs.scrollToPosition(index)
        afterLayoutOnce(rvTabs) { focusTabAt(index) }
    }

    private fun allowTabFocus(allow: Boolean) {
        if (tabFocusAllowed == allow) return
        tabFocusAllowed = allow
        rvTabs.descendantFocusability = if (allow) {
            ViewGroup.FOCUS_AFTER_DESCENDANTS
        } else {
            ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
    }

    private fun focusTabAt(index: Int): Boolean {
        val vh = rvTabs.findViewHolderForAdapterPosition(index) ?: return false
        return vh.itemView.requestFocus()
    }

    private fun setupToolbarDim() {
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
            recordFocus(newFocus)

            if (searchBoxWanted && (newFocus == null || !isInside(newFocus, etSearch))) {
                searchBoxWanted = false
                syncSearchBoxFocusable()
            }

            val inBar = newFocus != null &&
                (isInside(newFocus, topBar) || isInside(newFocus, menuPanel))
            setBarDim(!inBar)

            if (barHidden && newFocus != null &&
                !isInside(newFocus, rvGrid) && !isInside(newFocus, rvSearch)
            ) {
                setBarHidden(false)
            }

            if (newFocus == null || !isInside(newFocus, rvTabs)) tabSwitchJob?.cancel()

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

    private fun itemPosition(rv: RecyclerView, f: View): Int {
        val item = rv.findContainingItemView(f) ?: return -1
        return rv.getChildAdapterPosition(item)
    }

    private fun setBarDim(dim: Boolean) {
        if (barDimmed == dim) return
        barDimmed = dim
        updateBarAlpha()
    }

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

    private fun setBarHidden(hidden: Boolean) {
        if (barHidden == hidden) return
        barHidden = hidden

        val h = topBar.height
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

    private fun setupAutoHideBar(rv: RecyclerView) {
        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(r: RecyclerView, dx: Int, dy: Int) {
                if (dy == 0) return
                if (drillStack.isNotEmpty()) {
                    setBarHidden(false)
                    return
                }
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

    private val currentTab: TabItem
        get() = tabs.getOrNull(currentTabIndex) ?: TabItem(TAB_HOME, getString(R.string.home_home), null, "")

    private fun buildTabs(libs: List<BaseItem>) {
        val list = ArrayList<TabItem>()
        list.add(TabItem(TAB_SEARCH, getString(R.string.home_search), null, ""))
        list.add(TabItem(TAB_HOME, getString(R.string.home_home), null, ""))

        val shown = libs.filterNot { App.session.isLibraryHidden(it.id) }
        val ordered = TabOrder.apply(shown.map { it.id }, App.session.tabOrder())
        val byId = shown.associateBy { it.id }
        for (id in ordered) {
            val l = byId[id] ?: continue
            list.add(TabItem("lib:${l.id}", l.name, l.id, typesFor(l.collectionType)))
        }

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
            idx = homeTabIndex()
            drillStack.clear()
        }
        currentTabIndex = idx
        tabAdapter.submit(list, idx)
        armRestore()
        showCurrentPage()
    }

    private fun armRestore() {
        if (!restoreArmed) return
        restoreArmed = false
        val target = openedTarget() ?: navFocus ?: return
        restoreTarget = target
        val rv = if (currentTab.key == TAB_SEARCH) rvSearch else rvGrid
        afterFirstDraw(rv) { if (restoreTarget === target) applyFocus(force = true) }
    }

    private fun afterFirstDraw(v: View, action: () -> Unit) {
        val observer = v.viewTreeObserver
        observer.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                if (observer.isAlive) observer.removeOnDrawListener(this)
                v.post { if (v.isAttachedToWindow) action() }
            }
        })
    }

    private fun homeTabIndex(): Int = tabs.indexOfFirst { it.key == TAB_HOME }.coerceAtLeast(0)

    private fun typesFor(collectionType: String?): String = when (collectionType?.lowercase()) {
        "movies" -> "Movie"
        "tvshows" -> "Series"
        "boxsets" -> ""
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
                return@launch
            }
            if (libs.isNotEmpty()) buildTabs(libs)
        }
    }

    private fun isHomeTab(): Boolean = drillStack.isEmpty() && currentTab.key == TAB_HOME

    private fun barShouldHide(): Boolean {
        if (drillStack.isNotEmpty()) return false
        val search = currentTab.key == TAB_SEARCH
        val st = if (search) {
            searchPageKey()?.let { PageStore.get(it) }
        } else {
            gridSpec()?.let { PageStore.get(it.key) }
        } ?: return false
        val first = st.scrollFirst
        if (first == PageState.NO_POSITION || first < gridSpan) return false
        val slot = if (search) Slot.SEARCH else Slot.GRID
        return isReturningTo(slot) { id -> st.items.any { it.id == id } }
    }

    private fun showCurrentPage(forceFocus: Boolean = false) {
        renderCurrentPage()
        applyFocus(forceFocus)
    }

    private fun renderCurrentPage() {
        setBarHidden(barShouldHide())

        val drill = drillStack.lastOrNull()
        if (drill != null) {
            tvGreeting.text = "‹ ${drill.title}"
            tvGreeting.show()
        } else {
            tvGreeting.hide()
        }

        if (drill != null || currentTab.key != TAB_SEARCH) {
            searchQrJob?.cancel()
            searchBridge.stop()
            hideSearchIdle()
            searchBoxWanted = false
            syncSearchBoxFocusable()
        }

        if (drill == null) {
            when (currentTab.key) {
                TAB_HOME -> {
                    pageHome.show()
                    pageSearch.hide()
                    rvGrid.hide()
                    hideStatus()
                    if (searchIdle.visibility == View.VISIBLE) hideSearchIdle()
                    App.repo.cachedHome()?.let { renderHome(it, keepFocus = true) }
                        ?: loadHome(force = false)
                    return
                }

                TAB_SEARCH -> {
                    pageHome.hide()
                    rvGrid.hide()
                    pageSearch.show()
                    renderSearchPage()
                    syncSearchBoxFocusable()
                    return
                }
            }
        }

        pageHome.hide()
        pageSearch.hide()
        rvGrid.show()
        showGridPage()
    }

    private fun renderSearchPage() {
        val key = searchPageKey()
        if (key == null) {
            if (searchAdapter.isEmpty()) showSearchIdle() else hideSearchIdle()
            return
        }
        val st = PageStore.get(key)
        if (st == null) {
            hideSearchIdle()
            loadSearchPage(reset = true)
            return
        }
        if (st.items.isNotEmpty()) {
            if (searchAdapter.itemCount == 0) {
                searchAdapter.submit(st.items)
                restoreSearchScroll(mayRestore = false)
            }
            hideStatus()
            hideSearchIdle()
            if (st.next >= SEARCH_CAP) tvSearchHint.show() else tvSearchHint.hide()
            return
        }
        hideSearchIdle()
        if (st.done) {
            showStatus(getString(R.string.home_not_found, searchTerm))
        } else {
            showStatus(getString(R.string.home_searching))
            loadSearchPage(reset = false)
        }
    }

    private fun gridSpec(): GridSpec? {
        drillStack.lastOrNull()?.let {
            return GridSpec("drill:${it.id}", it.id, it.types, it.recursive, it.sortBy)
        }
        val tab = tabs.getOrNull(currentTabIndex) ?: return null
        val pid = tab.parentId ?: return null
        val sort = sortOf(tab.key)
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
        val st = PageStore.pageFor(spec.key, spec.key)
        val switched = gridKey != spec.key
        gridKey = spec.key

        spec.parentId.takeIf { it.isNotEmpty() }?.let { loadGenres(it) }

        gridAdapter.nameFormatter = if (spec.types == "Episode") episodeTitle else displayTitle

        if (st.items.isEmpty() && !st.done) {
            gridAdapter.clear()
            if (switched) rvGrid.scrollToPosition(0)
            showStatus(getString(R.string.common_loading))
            loadGrid(spec, reset = true)
        } else {
            gridAdapter.submit(st.items)
            if (switched && !restoreGridScroll()) rvGrid.scrollToPosition(0)
            showGridStatus(st)
            applyFocus()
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
                if (gridKey != spec.key || PageStore.get(spec.key) !== st) return@loadPages
                if (wasReset) gridAdapter.submit(st.items) else gridAdapter.append(added)
                showGridStatus(st)
                if (wasReset) applyFocus()
            },
            onError = { e ->
                if (gridKey == spec.key) {
                    if (reset) showStatus(friendly(e)) else toast(getString(R.string.common_load_more_failed))
                }
            },
        )
    }

    private fun centerVertically(rv: RecyclerView, pos: Int) {
        val v = rv.findViewHolderForAdapterPosition(pos)?.itemView ?: return
        if (v.height <= 0) return
        val viewH = rv.height - rv.paddingTop - rv.paddingBottom
        if (viewH <= 0) return
        val dy = (v.top + v.height / 2) - (rv.paddingTop + viewH / 2)
        if (dy > 4 || dy < -4) rv.scrollBy(0, dy)
    }

    private fun rememberScroll(rv: RecyclerView, key: String?) {
        if (key == null) return
        if (rv.childCount == 0) return
        val lm = rv.layoutManager as? LinearLayoutManager ?: return
        val first = lm.findFirstVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION) return
        val v = lm.findViewByPosition(first) ?: return
        val st = PageStore.get(key) ?: return
        val off = v.top - rv.paddingTop
        if (st.scrollFirst == first && st.scrollOffset == off) return
        st.scrollFirst = first
        st.scrollOffset = off
    }

    private fun restoreScroll(
        rv: RecyclerView,
        key: String?,
        slot: Slot,
        adapter: GridAdapter,
        mayRestore: Boolean = true,
    ): Boolean {
        if (key == null) return false
        if (mayRestore && !isReturningTo(slot, adapter)) return false
        val st = PageStore.get(key) ?: return false
        if (st.scrollFirst == PageState.NO_POSITION) return false
        val lm = rv.layoutManager as? LinearLayoutManager ?: return false
        lm.scrollToPositionWithOffset(st.scrollFirst, st.scrollOffset)
        return true
    }

    private fun rememberGridScroll() = rememberScroll(rvGrid, gridKey)

    private fun restoreGridScroll(): Boolean =
        restoreScroll(rvGrid, gridKey, Slot.GRID, gridAdapter)

    private fun rememberSearchScroll() = rememberScroll(rvSearch, searchPageKey())

    private fun restoreSearchScroll(mayRestore: Boolean = true): Boolean =
        restoreScroll(rvSearch, searchPageKey(), Slot.SEARCH, searchAdapter, mayRestore)

    private fun restoreScrollFor(slot: Slot): Boolean = when (slot) {
        Slot.GRID -> restoreGridScroll()
        Slot.SEARCH -> restoreSearchScroll()
        else -> false
    }

    private fun isReturningTo(slot: Slot, contains: (String) -> Boolean): Boolean {
        val f = navFocus ?: return false
        if (f.slot != slot) return false
        val id = f.itemId ?: return false
        return contains(id)
    }

    private fun isReturningTo(slot: Slot, adapter: GridAdapter): Boolean =
        isReturningTo(slot) { adapter.indexOfId(it) >= 0 }

    private val displayTitle: (BaseItem) -> String = { it.displayName }

    private val episodeTitle: (BaseItem) -> String = { item ->
        val season = item.parentIndexNumber ?: 0
        val episode = item.indexNumber ?: 0
        when {
            season > 1 && episode > 0 -> getString(R.string.episode_season, season, episode)
            episode > 0 -> getString(R.string.episode_single, episode)
            else -> item.name
        }
    }

    private fun openItem(item: BaseItem) {
        val slot = slotOfFocusedView()
        currentPageKey()?.let { PageStore.get(it)?.openedId = item.id }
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

    private fun showResumeMenu(item: BaseItem) {
        val view = layoutInflater.inflate(R.layout.dialog_resume_action, null)
        view.findViewById<TextView>(R.id.tvMenuTitle).text = item.displayName
        view.findViewById<TextView>(R.id.tvMenuMeta).text = resumeMeta(item)

        val dialog = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        dialog.setContentView(view)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.65f)
            setLayout(dp(520), ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val remove = view.findViewById<TextView>(R.id.btnRemoveResume)
        val detail = view.findViewById<TextView>(R.id.btnResumeDetail)
        remove.tvFocusScale(1.03f)
        detail.tvFocusScale(1.03f)
        remove.setOnClickListener {
            dialog.dismiss()
            removeResume(item)
        }
        detail.setOnClickListener {
            dialog.dismiss()
            openResumeDetail(item)
        }

        dialog.show()
        remove.requestFocus()
    }

    private fun resumeMeta(item: BaseItem): String {
        val pos = resumePositionMs(
            serverTicks = item.userData?.playbackPositionTicks ?: 0L,
            localTicks = App.repo.localPosition(item.id),
            totalTicks = item.runTimeTicks ?: 0L,
        )
        val total = item.runTimeTicks?.ticksToMs() ?: 0L
        return when {
            pos <= 0L -> item.seriesName.orEmpty()
            total > 0L -> getString(R.string.detail_watched_progress, formatDuration(pos), formatDuration(total))
            else -> getString(R.string.detail_watched, formatDuration(pos))
        }
    }

    private fun removeResume(item: BaseItem) {
        val index = continueAdapter.indexOfId(item.id)
        val home = App.repo.hideResume(item.id) ?: return
        val next = home.resume.getOrNull(
            if (index < 0) 0 else index.coerceAtMost(home.resume.lastIndex),
        )
        navFocus = when {
            next != null -> FocusTarget(Slot.CONTINUE, next.id)
            home.recent.isNotEmpty() -> FocusTarget(Slot.RECENT, home.recent.first().id)
            else -> null
        }
        renderHome(home, keepFocus = false)
        applyFocus(force = true)
        toast(getString(R.string.home_resume_removed))
    }

    private fun openResumeDetail(item: BaseItem) {
        val seriesId = item.seriesId
        if (seriesId.isNullOrEmpty()) {
            App.session.lastItemId = item.id
            startActivity(DetailActivity.intentFor(this, item))
            return
        }
        startActivity(
            SeriesActivity.intentFor(
                context = this,
                seriesId = seriesId,
                name = item.seriesName,
                tag = item.seriesPrimaryImageTag,
                episodeId = item.id,
            ),
        )
    }

    private fun pushDrill(drill: Drill) {
        drillStack.add(drill)
        restoreTarget = null
        restoredOpenedId = null
        navFocus = FocusTarget(Slot.GRID)
        allowTabFocus(false)
        showCurrentPage(forceFocus = true)
    }

    private fun popDrill(): Boolean {
        if (drillStack.isEmpty()) return false
        val leaving = drillStack.removeAt(drillStack.size - 1)
        restoreTarget = null
        navFocus = FocusTarget(
            slot = leaving.anchorSlot ?: Slot.GRID,
            itemId = leaving.anchorId.takeIf { it.isNotEmpty() },
        )
        allowTabFocus(false)
        showCurrentPage(forceFocus = true)
        return true
    }

    private fun startSearch(term: String) {
        if (currentTab.key != TAB_SEARCH) return
        if (term != searchTerm) PageStore.dropWhere { it.startsWith("search:") && it != searchKey(term) }
        searchTerm = term
        searchAdapter.clear()
        tvSearchHint.hide()
        hideSearchIdle()
        loadSearchPage(reset = true)
    }

    private fun resetSearch() {
        searchTerm.takeIf { it.isNotEmpty() }?.let { term ->
            PageStore.dropWhere { it == searchKey(term) }
        }
        searchTerm = ""
        tvSearchHint.hide()
    }

    private fun loadSearchPage(reset: Boolean) {
        if (currentTab.key != TAB_SEARCH || searchTerm.isEmpty()) return
        val key = searchKey(searchTerm)
        val st = PageStore.pageFor(key, key)
        loadPages(
            st = st,
            reset = reset,
            loadingText = getString(R.string.home_searching),
            fetch = { start -> App.repo.search(searchTerm, start, PAGE_SIZE) },
            apply = { added, wasReset ->
                if (currentTab.key != TAB_SEARCH) return@loadPages
                if (searchPageKey() != key || PageStore.get(key) !== st) return@loadPages
                if (wasReset) searchAdapter.submit(st.items) else searchAdapter.append(added)
                syncSearchBoxFocusable()
                if (st.next >= SEARCH_CAP) tvSearchHint.show() else tvSearchHint.hide()
                if (st.items.isEmpty()) {
                    showStatus(getString(R.string.home_not_found, searchTerm))
                } else {
                    hideStatus()
                    hideSearchIdle()
                    if (wasReset) {
                        restoreSearchScroll(mayRestore = false)
                        applyFocus()
                    }
                }
            },
            onError = { e ->
                if (searchPageKey() == key) {
                    if (reset) showStatus(friendly(e)) else toast(getString(R.string.common_load_more_failed))
                }
            },
        )
    }

    private fun loadPages(
        st: PageState,
        reset: Boolean,
        loadingText: String = getString(R.string.common_loading),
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
        val authToken = App.session.token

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
                if (!handleAuth(e, authToken)) onError(e)
            } finally {
                if (st.token === token) st.loading = false
            }
        }
        st.job = job
        return job
    }

    private fun showGridStatus(st: PageState) {
        if (st.items.isNotEmpty()) {
            hideStatus()
            return
        }
        val filtered = gridSpec()?.filter?.active == true
        showStatus(if (filtered) getString(R.string.home_nothing_matches) else getString(R.string.home_nothing_playable))
    }

    private fun loadHome(force: Boolean) {
        if (homeLoading && !force) return
        homeJob?.cancel()
        homeLoading = true
        if (!homeShown && isHomeTab()) showStatus(getString(R.string.common_loading))

        val token = Any()
        homeToken = token
        val authToken = App.session.token
        homeJob = scope.launch {
            try {
                val data = withContext(Dispatchers.IO) { App.repo.loadHome(force) }
                renderHome(data, keepFocus = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (handleAuth(e, authToken)) return@launch
                if (homeToken === token && isHomeTab()) showStatus(friendly(e))
            } finally {
                if (homeToken === token) homeLoading = false
            }
        }
    }

    private fun renderHome(data: Repo.HomeData, keepFocus: Boolean) {
        val hasResume = data.resume.isNotEmpty()

        posterAdapter.submit(data.recent)

        if (keepFocus) {
            continueAdapter.syncFrom(data.resume)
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

        if (data.recent.isEmpty()) {
            tvRecentTitle.hide()
            rvRecent.hide()
        } else {
            tvRecentTitle.show()
            rvRecent.show()
        }

        if (isHomeTab()) {
            if (data.recent.isEmpty() && !hasResume) {
                showStatus(getString(R.string.home_library_empty))
            } else {
                hideStatus()
            }
        }

        val firstPaint = !homeShown
        homeShown = true
        if (isHomeTab()) {
            if (firstPaint && navFocus == null) {
                navFocus = FocusTarget(Slot.CONTINUE, App.session.lastItemId)
            }
            applyFocus(force = firstPaint)
        }
    }

    private fun applyFocus(force: Boolean = false) {
        if (topMenuShowing()) return
        val cur = currentFocus
        if (cur != null && isInside(cur, etSearch) && searchBoxWanted) return
        if (!force && cur != null && isInside(cur, rvTabs)) return
        if (!force && navFocus == null && restoreTarget == null) return

        val hit = resolveFocus(focusChain(), focusData())
        if (hit == null) {
            focusPageContainer()
            return
        }

        val rv = recyclerOf(hit.slot) ?: return
        if (isCardFocused(rv, hit.index) && fullyVisible(rv, hit.index)) return
        if (fullyVisible(rv, hit.index) && focusCardAt(rv, hit.index)) return
        afterLayoutOnce(rv) { settleFocus(rv, hit, mayRestore = true) }
    }

    private fun settleFocus(rv: RecyclerView, hit: Hit, mayRestore: Boolean) {
        rv.stopScroll()
        if (fullyVisible(rv, hit.index) && focusCardAt(rv, hit.index)) return
        if (mayRestore && restoreScrollFor(hit.slot)) {
            afterLayoutOnce(rv) { settleFocus(rv, hit, mayRestore = false) }
            return
        }
        if (revealJustEnough(rv, hit.index) && focusCardAt(rv, hit.index)) return
        rv.scrollToPosition(hit.index)
        afterLayoutOnce(rv) {
            if (focusCardAt(rv, hit.index) &&
                (hit.slot == Slot.GRID || hit.slot == Slot.SEARCH)
            ) {
                centerVertically(rv, hit.index)
            }
        }
    }

    private fun revealJustEnough(rv: RecyclerView, index: Int): Boolean {
        val vh = rv.findViewHolderForAdapterPosition(index) ?: return false
        val v = vh.itemView
        val lm = rv.layoutManager as? LinearLayoutManager ?: return false
        val delta = if (lm.orientation == RecyclerView.HORIZONTAL) {
            when {
                v.left < rv.paddingLeft -> v.left - rv.paddingLeft
                v.right > rv.width - rv.paddingRight -> v.right - (rv.width - rv.paddingRight)
                else -> 0
            }
        } else {
            when {
                v.top < rv.paddingTop -> v.top - rv.paddingTop
                v.bottom > rv.height - rv.paddingBottom -> v.bottom - (rv.height - rv.paddingBottom)
                else -> 0
            }
        }
        if (delta == 0) return false
        if (lm.orientation == RecyclerView.HORIZONTAL) rv.scrollBy(delta, 0) else rv.scrollBy(0, delta)
        return true
    }

    private fun fullyVisible(rv: RecyclerView, index: Int): Boolean {
        val vh = rv.findViewHolderForAdapterPosition(index) ?: return false
        val v = vh.itemView
        val lm = rv.layoutManager as? LinearLayoutManager
        return if (lm?.orientation == RecyclerView.HORIZONTAL) {
            v.left >= rv.paddingLeft - VISIBLE_SLACK &&
                v.right <= rv.width - rv.paddingRight + VISIBLE_SLACK
        } else {
            v.top >= rv.paddingTop - VISIBLE_SLACK &&
                v.bottom <= rv.height - rv.paddingBottom + VISIBLE_SLACK
        }
    }

    private fun isCardFocused(rv: RecyclerView, index: Int): Boolean {
        val f = currentFocus ?: return false
        val vh = rv.findViewHolderForAdapterPosition(index) ?: return false
        return rv.findContainingItemView(f) === vh.itemView
    }

    private fun currentPageKey(): String? =
        if (drillStack.isEmpty() && currentTab.key == TAB_SEARCH) searchPageKey() else gridKey

    private fun openedTarget(): FocusTarget? {
        val search = drillStack.isEmpty() && currentTab.key == TAB_SEARCH
        val slot = if (search) Slot.SEARCH else Slot.GRID
        val key = currentPageKey() ?: return null
        val id = PageStore.get(key)?.openedId ?: restoredOpenedId ?: return null
        return FocusTarget(slot, id)
    }

    private fun focusChain(): List<FocusTarget?> = listOf(
        restoreTarget,
        navFocus,
        openedTarget(),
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

    private fun slotVisible(slot: Slot): Boolean = when (slot) {
        Slot.CONTINUE -> isHomeTab() && rvContinue.visibility == View.VISIBLE
        Slot.RECENT -> isHomeTab() && rvRecent.visibility == View.VISIBLE
        Slot.GRID -> !isHomeTab() && rvGrid.visibility == View.VISIBLE
        Slot.SEARCH ->
            currentTab.key == TAB_SEARCH &&
                pageSearch.visibility == View.VISIBLE &&
                rvSearch.visibility == View.VISIBLE
    }

    private fun slotOf(v: View): Slot? = when {
        isInside(v, rvContinue) -> Slot.CONTINUE
        isInside(v, rvRecent) -> Slot.RECENT
        isInside(v, rvGrid) -> Slot.GRID
        isInside(v, rvSearch) -> Slot.SEARCH
        else -> null
    }

    private fun slotOfFocusedView(): Slot? = currentFocus?.let { slotOf(it) }

    private fun recordFocus(v: View?) {
        if (v == null) return
        val slot = slotOf(v) ?: return
        val rv = recyclerOf(slot) ?: return
        val pos = itemPosition(rv, v)
        if (pos < 0) return
        val id = itemIdAt(slot, pos) ?: return
        navFocus = FocusTarget(slot, id)
    }

    private fun focusPageContainer() {
        allowTabFocus(false)
        when {
            drillStack.isNotEmpty() || currentTab.isLibrary -> rvGrid.requestFocus()
            currentTab.key == TAB_SEARCH -> when {
                searchAdapter.itemCount > 0 -> {
                    val idx = firstFullyVisible(rvSearch)
                    if (idx < 0 || !focusCardAt(rvSearch, idx)) rvSearch.requestFocus()
                }
                searchTerm.isNotEmpty() -> rvSearch.requestFocus()
                else -> wakeSearchBox()
            }
            else -> {
                val rv = if (rvContinue.visibility == View.VISIBLE) rvContinue else rvRecent
                if (!focusCardAt(rv, 0)) rv.requestFocus()
            }
        }
    }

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

    private fun goLogin(adding: Boolean = false, expired: Boolean = false) {
        if (!adding) PageStore.clear()
        val intent = Intent(this, LoginActivity::class.java)
        if (adding) intent.putExtra(LoginActivity.EXTRA_ADD, true)
        if (expired) intent.putExtra(LoginActivity.EXTRA_EXPIRED, true)
        startActivity(intent)
        if (!adding) finish()
    }

    private fun handleAuth(e: Throwable, token: String?): Boolean {
        if (e !is EmbyException || e.status != 401) return false
        if (token == null || token != App.session.token) return false
        if (authExpired) return true
        authExpired = true
        App.session.logout()
        App.repo.invalidate()
        toast(getString(R.string.home_auth_expired))
        goLogin(expired = true)
        return true
    }

    private fun openUserSwitch() {
        val accounts = App.session.accounts
        val currentKey = App.session.current?.key
        val labels = accounts.map { a ->
            if (a.key == currentKey) {
                getString(R.string.home_user_current, a.displayName)
            } else {
                a.displayName
            }
        } + getString(R.string.home_user_add)

        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(R.string.home_user_title))
            .setItems(labels.toTypedArray()) { dialog, which ->
                dialog.dismiss()
                val target = accounts.getOrNull(which)
                if (target == null) {
                    goLogin(adding = true)
                    return@setItems
                }
                if (target.key == currentKey) return@setItems
                App.session.switchTo(target)
                App.repo.invalidate()
                toast(getString(R.string.home_user_switched, target.displayName))
                resetForNewUser()
            }
            .setNegativeButton(getString(R.string.common_close), null)
            .show()
    }

    private var settingsFocus = 0

    private fun openSettings() {
        val dlg = SettingsDialog(
            context = this,
            startIndex = settingsFocus,
            onSkipOutro = { pickSkipOutro() },
            onSubtitles = { openSubtitleSettings() },
            onAudioLang = { pickLanguage(isAudio = true) },
            onTabs = { openTabSettings() },
            onLibraryDefaults = { openLibraryDefaults() },
            onAdvanced = { openAdvancedSettings() },
        )
        dlg.setOnDismissListener { settingsFocus = dlg.focusIndex }
        dlg.show()
    }

    private fun pickSkipOutro() {
        val values = SkipOutro.steps
        val current = values.indexOf(App.session.skipOutroSec).coerceAtLeast(0)
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(R.string.home_skip_title))
            .setSingleChoiceItems(
                values.map { SkipOutro.label(it) }.toTypedArray(),
                current,
            ) { dialog, which ->
                App.session.skipOutroSec = values[which]
                dialog.dismiss()
                toast(getString(R.string.home_skip_item, App.skipOutroLabel))
                reopenSettings()
            }
            .backToSettings()
            .show()
    }

    private fun reopenSettings() {
        window.decorView.post {
            if (!isFinishing && !isDestroyed) openSettings()
        }
    }

    private fun AlertDialog.Builder.backToSettings(): AlertDialog.Builder =
        setNegativeButton(getString(R.string.common_back)) { _, _ -> reopenSettings() }
            .setOnCancelListener { reopenSettings() }

    private var subtitleDialog: SubtitleSettingsDialog? = null

    private fun openSubtitleSettings() {
        val dlg = SubtitleSettingsDialog(this) {
            pickLanguage(isAudio = false) { subtitleDialog?.refresh() }
        }
        dlg.setOnDismissListener { subtitleDialog = null }
        dlg.setOnCancelListener { reopenSettings() }
        subtitleDialog = dlg
        dlg.show()
    }

    private fun pickLanguage(isAudio: Boolean, after: (() -> Unit)? = { reopenSettings() }) {
        val values = LanguagePref.entries
        val saved = if (isAudio) App.session.audioLang else App.session.subtitleLang
        val current = values.indexOf(LanguagePref.from(saved))
        val names = values.map { pref ->
            if (pref == LanguagePref.SYSTEM) {
                "${pref.label}（${LanguagePref.labelOf(App.systemLang)}）"
            } else {
                pref.label
            }
        }
        val title = if (isAudio) R.string.home_default_audio_lang else R.string.home_default_sub_lang
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(title)
            .setSingleChoiceItems(names.toTypedArray(), current) { picked, which ->
                val code = values[which].code
                val stored = code.ifEmpty { null }
                if (isAudio) App.session.audioLang = stored else App.session.subtitleLang = stored
                picked.dismiss()
                toast(
                    if (isAudio) getString(R.string.home_audio_item, App.audioLangLabel)
                    else getString(R.string.home_sub_item, App.subtitleLangLabel),
                )
                after?.invoke()
            }
            .setNegativeButton(getString(R.string.common_back)) { _, _ -> after?.invoke() }
            .create()
        dialog.setOnCancelListener { after?.invoke() }
        dialog.show()
    }

    private var advancedDialog: AdvancedSettingsDialog? = null

    private fun openAdvancedSettings() {
        val dlg = AdvancedSettingsDialog(
            context = this,
            onDeviceId = {
                advancedDialog?.dismiss()
                editDeviceId()
            },
            onRuntime = {
                advancedDialog?.dismiss()
                showRuntime()
            },
            onPlaybackLog = {
                advancedDialog?.dismiss()
                showPlaybackLog()
            },
            onRecreate = { recreate() },
            onSourceChanged = {
                CodecLabel.clear()
                refreshAll()
            },
            onShowAllChanged = { refreshAll() },
        )
        dlg.setOnCancelListener { reopenSettings() }
        advancedDialog = dlg
        dlg.show()
    }

    private fun reopenAdvanced() {
        window.decorView.post {
            if (!isFinishing && !isDestroyed) openAdvancedSettings()
        }
    }

    private fun showRuntime() {
        val dlg = RuntimeInfoDialog(this, runtimeSections()) {
            exportDiagnostics(runtimeExportText())
        }
        dlg.setOnDismissListener { reopenAdvanced() }
        dlg.show()
    }

    private fun showPlaybackLog() {
        val text = Diagnostics.dump()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(R.string.adv_row_log))
            .setMessage(text)
            .setNeutralButton(getString(R.string.home_export)) { _, _ -> exportDiagnostics(text) }
            .setPositiveButton(getString(R.string.common_close), null)
            .show()
            .apply { setOnDismissListener { reopenAdvanced() } }
    }

    private fun exportDiagnostics(text: String) {
        val file = Diagnostics.export(this, text)
        if (file == null) {
            toast(getString(R.string.home_export_failed))
        } else {
            toast(getString(R.string.home_exported, file.absolutePath))
        }
    }

    private fun runtimeSections(): List<RuntimeInfoDialog.Section> {
        val caps = App.capabilities
        val profile = App.runtimeProfile
        val display = displayProfile()
        val dm = resources.displayMetrics
        val link = App.linkMbps?.let { String.format(java.util.Locale.US, "%.1f", it) }
            ?: getString(R.string.home_not_measured)
        val server = runCatching { App.repo.server.profile }.getOrNull()

        val heap = if (caps.heapLimitMb > caps.memoryClassMb) {
            getString(R.string.adv_heap_value, caps.heapLimitMb, caps.memoryClassMb)
        } else {
            caps.heapLimitMb.toString() + " MB"
        }

        val device = listOf(
            label(R.string.home_diag_version) to Version.detail,
            label(R.string.home_diag_profile) to profile.name,
            label(R.string.home_diag_screen) to
                dm.widthPixels.toString() + "×" + dm.heightPixels + " @" +
                String.format(java.util.Locale.US, "%.2f", dm.density),
            label(R.string.home_diag_density) to App.layoutPreset.label + getString(
                R.string.home_diag_density_value,
                String.format(java.util.Locale.US, "%.2f", display.scale),
                display.gridSpan,
            ),
            label(R.string.home_diag_low_density) to display.lowDensityLarge.toString(),
            label(R.string.diag_label_api) to caps.apiLevel.toString(),
            label(R.string.home_diag_64) to caps.is64Bit.toString(),
            label(R.string.home_diag_heap) to heap,
            label(R.string.home_diag_codecs) to (caps.videoCodecs.size + caps.audioCodecs.size).toString(),
            label(R.string.diag_label_hdr) to caps.supportsHdr.toString(),
        )

        val settings = ArrayList<Pair<String, String>>()
        settings.add(label(R.string.home_diag_source) to App.sourcePreset.label)
        settings.add(label(R.string.home_diag_poster) to App.posterPreset.label)
        settings.add(
            label(R.string.home_diag_subtitle) to
                App.subtitleModeLabel + "（" + App.subtitleSize.label + " / " +
                App.subtitleFont.label + " / " + App.subtitleColor.label + "）",
        )
        settings.add(label(R.string.home_diag_autoplay) to App.autoPlayNextLabel)
        settings.add(label(R.string.diag_label_skip) to App.skipOutroLabel)
        settings.add(label(R.string.diag_label_audio) to App.audioLangLabel)
        settings.add(label(R.string.diag_label_subtitle) to App.subtitleLangLabel)
        if (server != null) {
            settings.add(
                label(R.string.home_diag_server) to server.kind.name + getString(
                    R.string.home_diag_server_value,
                    server.imageTagRequired,
                    server.directStreamUrl.name,
                ),
            )
        }
        settings.add(label(R.string.home_diag_link) to link + " Mbps")

        return listOf(
            RuntimeInfoDialog.Section(getString(R.string.adv_diag_local), device),
            RuntimeInfoDialog.Section(getString(R.string.adv_diag_settings), settings),
        )
    }

    private fun label(res: Int): String = getString(res).trimEnd('：', ':', ' ')

    private fun runtimeExportText(): String = buildString {
        for (section in runtimeSections()) {
            append(section.title).append('\n')
            for ((key, value) in section.rows) {
                append(key).append(": ").append(value).append('\n')
            }
            append('\n')
        }
        append(Diagnostics.dump())
    }

    private fun openTabSettings() {
        val libs = App.repo.cachedLibraries().orEmpty()
        if (libs.isEmpty()) {
            toast(getString(R.string.home_tabs_not_ready))
            return
        }
        TabSettingsDialog(
            context = this,
            libraries = libs,
            order = App.session.tabOrder(),
            hidden = { App.session.isLibraryHidden(it) },
            onApply = { ids, visible ->
                App.session.setTabOrder(ids)
                for (id in ids) App.session.setLibraryHidden(id, id !in visible)
                buildTabs(libs)
                toast(getString(R.string.home_tabs_updated))
                reopenSettings()
            },
        ).apply { setOnCancelListener { reopenSettings() } }.show()
    }

    private fun openLibraryDefaults() {
        val libs = App.repo.cachedLibraries().orEmpty()
            .filterNot { App.session.isLibraryHidden(it.id) }
        if (libs.isEmpty()) {
            toast(getString(R.string.home_tabs_not_ready))
            return
        }
        val labels = libs.map { l ->
            val sort = sortOptions[librarySortIndex(l.id)].label
            "${l.name}：$sort · ${describeFilter(App.session.libraryFilter(l.id))}"
        }.toTypedArray()

        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(R.string.home_library_defaults))
            .setItems(labels) { d, which ->
                d.dismiss()
                openLibraryDefaultEditor(libs[which])
            }
            .backToSettings()
            .show()
    }

    private fun librarySortIndex(libId: String): Int =
        (App.session.librarySort(libId) ?: defaultSortIndex)
            .coerceIn(0, sortOptions.lastIndex)

    private fun describeFilter(f: LibraryFilter?): String {
        if (f == null || !f.active) return getString(R.string.common_any)
        val parts = ArrayList<String>()
        if (f.genres.isNotEmpty()) parts.add(f.genres.sorted().joinToString("+"))
        if (f.languages.isNotEmpty()) parts.add(f.languages.sorted().joinToString("+"))
        when (f.played) {
            "IsUnplayed" -> parts.add(getString(R.string.home_filter_unwatched))
            "IsPlayed" -> parts.add(getString(R.string.home_filter_watched))
        }
        if (f.recentMonths > 0) parts.add(getString(R.string.home_filter_recent, f.recentMonths))
        if (f.year > 0) parts.add(getString(R.string.home_filter_year, f.year))
        if (f.beforeYear > 0) parts.add(getString(R.string.home_filter_before_year, f.beforeYear))
        return parts.joinToString(" · ")
    }

    private fun openLibraryDefaultEditor(lib: BaseItem) {
        val sortIdx = librarySortIndex(lib.id)
        val filter = App.session.libraryFilter(lib.id)
        val labels = arrayOf(
            getString(R.string.home_default_sort, sortOptions[sortIdx].label),
            getString(R.string.home_default_filter, describeFilter(filter)),
            getString(R.string.home_clear_defaults),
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
                        toast(getString(R.string.home_defaults_reset, lib.name))
                    }
                }
            }
            .backToSettings()
            .show()
    }

    private fun pickLibrarySort(lib: BaseItem) {
        val checked = librarySortIndex(lib.id)
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(R.string.home_library_sort, lib.name))
            .setSingleChoiceItems(sortOptions.map { it.label }.toTypedArray(), checked) { d, which ->
                App.session.setLibrarySort(lib.id, which)
                d.dismiss()
                applyLibraryDefaults(lib.id)
                toast(getString(R.string.home_default_sort, sortOptions[which].label))
                reopenSettings()
            }
            .backToSettings()
            .show()
    }

    private fun editLibraryFilter(lib: BaseItem) {
        val cached = genreCache[lib.id]
        if (cached != null) {
            showLibraryFilterDialog(lib, cached)
            return
        }
        toast(getString(R.string.home_types_loading))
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
                toast(getString(R.string.home_library_filter, lib.name, describeFilter(next)))
                reopenSettings()
            },
        ).apply { setOnCancelListener { reopenSettings() } }.show()
    }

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

    private fun resetForNewUser() {
        shownAccount = App.session.current?.key
        drillStack.clear()
        navFocus = null
        restoreTarget = null
        restoreArmed = false
        tabSort.clear()
        tabFilter.clear()
        refreshAll()
        focusTab(currentTabIndex)
    }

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
            .setTitle(getString(R.string.home_device_id))
            .setView(input)
            .setPositiveButton(getString(R.string.common_save)) { _, _ ->
                val v = input.text.toString().trim()
                if (v.isNotEmpty()) {
                    App.session.deviceId = v
                    App.repo.invalidate()
                    toast(getString(R.string.home_device_id_saved))
                    refreshAll()
                }
                reopenAdvanced()
            }
            .setNegativeButton(getString(R.string.common_cancel)) { _, _ -> reopenAdvanced() }
            .create()

        dialog.setOnShowListener {
            input.requestFocus()
            input.showIme(280L)
        }
        dialog.setOnCancelListener { reopenAdvanced() }
        dialog.show()
    }

    private fun friendly(e: Throwable): String = when {
        e is EmbyException && e.isDeviceRejected ->
            getString(R.string.home_dev_denied, App.session.deviceId)

        e is EmbyException -> e.message ?: getString(R.string.home_server_error)
        e is java.net.SocketTimeoutException -> getString(R.string.home_network_slow)
        e is java.net.UnknownHostException -> getString(R.string.home_host_not_found)
        else -> getString(R.string.home_load_failed, e.message ?: e.javaClass.simpleName)
    }
}
