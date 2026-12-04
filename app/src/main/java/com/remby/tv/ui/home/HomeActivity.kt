package com.remby.tv.ui.home

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.remby.tv.App
import com.remby.tv.R
import com.remby.tv.api.EmbyException
import com.remby.tv.api.model.BaseItem
import com.remby.tv.ui.common.allowOverflow
import com.remby.tv.ui.common.hide
import com.remby.tv.ui.common.show
import com.remby.tv.ui.common.toast
import com.remby.tv.ui.common.tvFocusScale
import com.remby.tv.ui.detail.DetailActivity
import com.remby.tv.ui.login.LoginActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 首页。整屏只有两块内容：继续观看、最近添加。
 * 可点元素不超过 8 个，没有搜索框、没有分类树、没有侧边栏。
 */
class HomeActivity : Activity() {

    companion object {
        const val EXTRA_CRASH_RESTART = "crash_restart"
        private const val BACK_EXIT_WINDOW = 2200L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var tvGreeting: TextView
    private lateinit var tvSettings: TextView
    private lateinit var tvContinueTitle: TextView
    private lateinit var tvRecentTitle: TextView
    private lateinit var rvContinue: RecyclerView
    private lateinit var rvRecent: RecyclerView
    private lateinit var tvStatus: TextView

    private lateinit var continueAdapter: ContinueAdapter
    private lateinit var posterAdapter: PosterAdapter

    private var loading = false
    private var firstResumeDone = true
    private var lastBackAt = 0L
    private var focusedId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!App.session.isLoggedIn) {
            goLogin()
            return
        }

        setContentView(R.layout.activity_home)

        tvGreeting = findViewById(R.id.tvGreeting)
        tvSettings = findViewById(R.id.tvSettings)
        tvContinueTitle = findViewById(R.id.tvContinueTitle)
        tvRecentTitle = findViewById(R.id.tvRecentTitle)
        rvContinue = findViewById(R.id.rvContinue)
        rvRecent = findViewById(R.id.rvRecent)
        tvStatus = findViewById(R.id.tvStatus)

        tvGreeting.text = greeting()

        tvSettings.tvFocusScale(1.05f)
        tvSettings.setOnClickListener { openSettings() }

        continueAdapter = ContinueAdapter { openDetail(it) }
        posterAdapter = PosterAdapter { openDetail(it) }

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

        if (intent?.getBooleanExtra(EXTRA_CRASH_RESTART, false) == true) {
            toast("刚才播放出了点问题，已经回到首页")
        }

        load()
    }

    override fun onResume() {
        super.onResume()
        // 从详情/播放回来时刷新一次进度；首次进页面不重复请求
        if (firstResumeDone) {
            firstResumeDone = false
            return
        }
        if (App.session.isLoggedIn) load()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            val now = System.currentTimeMillis()
            if (now - lastBackAt < BACK_EXIT_WINDOW) {
                finish()
            } else {
                lastBackAt = now
                toast("再按一次返回键退出")
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // ------------------------------------------------------------ 加载

    private fun load() {
        if (loading) return
        loading = true
        showStatus("正在加载…")

        scope.launch {
            try {
                val data = withContext(Dispatchers.IO) { App.repo.loadHome() }
                continueAdapter.submit(data.resume)
                posterAdapter.submit(data.recent)

                val hasResume = data.resume.isNotEmpty()
                if (hasResume) {
                    tvContinueTitle.show()
                    rvContinue.show()
                } else {
                    tvContinueTitle.hide()
                    rvContinue.hide()
                }

                if (data.recent.isEmpty() && !hasResume) {
                    showStatus("片库里还没有可以播放的内容")
                } else {
                    hideStatus()
                }
                restoreFocus(hasResume)
            } catch (e: Throwable) {
                showStatus(friendly(e))
            } finally {
                loading = false
            }
        }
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

    private fun openDetail(item: BaseItem) {
        focusedId = item.id
        App.session.lastItemId = item.id
        startActivity(DetailActivity.intentFor(this, item))
    }

    private fun goLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    // ------------------------------------------------------------ 设置

    private fun openSettings() {
        val showAllLabel = if (App.session.showAll) "隐藏可能播不了的片" else "显示全部影片"
        val labels = arrayOf(
            showAllLabel,
            "字幕：${App.session.subtitleModeLabel}",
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
                        load()
                    }
                    1 -> {
                        // 自动 → 一直开 → 一直关 → 自动
                        App.session.subtitleMode = (App.session.subtitleMode + 1) % 3
                        toast("字幕：${App.session.subtitleModeLabel}")
                    }
                    2 -> editDeviceId()
                    3 -> {
                        App.session.logout()
                        App.repo.invalidate()
                        goLogin()
                    }
                }
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun editDeviceId() {
        val input = EditText(this).apply {
            setText(App.session.deviceId)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(0xFFEDEDED.toInt())
            setPadding(48, 24, 48, 24)
            setSelection(text.length)
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("设备 ID（必须已在面板授权）")
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                val v = input.text.toString().trim()
                if (v.isNotEmpty()) {
                    App.session.deviceId = v
                    App.repo.invalidate()
                    toast("设备 ID 已保存")
                    load()
                }
            }
            .setNegativeButton("取消", null)
            .show()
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
        e is EmbyException -> e.message
        e is java.net.SocketTimeoutException -> "网络有点慢，连不上服务器"
        e is java.net.UnknownHostException -> "找不到服务器，检查一下网络"
        else -> "加载失败：${e.message ?: e.javaClass.simpleName}"
    }
}
